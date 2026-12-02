package com.jeffarese.rexmobile.tts

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.StatFs
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import com.jeffarese.rexmobile.model.PublicDns

internal enum class InstallPhase { CHECKING, MISSING, PAUSED, DOWNLOADING, VERIFYING, READY, DELETING }
internal data class InstallState(val phase: InstallPhase, val bytes: Long = 0, val error: String? = null)

/** Main-thread commands; filesystem and network work run on IO. */
internal class SupertonicStore(
    private val context: Context,
    private val scope: CoroutineScope,
    private val accepted: () -> Boolean,
) {
    private val files by lazy { ModelFiles(context.noBackupFilesDir.resolve("tts/supertonic3/$MODEL_REVISION")) }
    private val lock = Mutex()
    private val _state = MutableStateFlow(InstallState(InstallPhase.CHECKING))
    val state = _state.asStateFlow()
    private var operation: Job? = null
    private var transfer: NetworkTransfer? = null

    init { scope.launch(Dispatchers.IO) { lock.withLock { recover() } } }

    fun download() {
        if (!accepted() || operation?.isCompleted == false || state.value.phase !in setOf(InstallPhase.MISSING, InstallPhase.PAUSED)) return
        val network = NetworkTransfer(context.getSystemService(ConnectivityManager::class.java))
        transfer = network
        _state.value = state.value.copy(phase = InstallPhase.DOWNLOADING, error = null)
        operation = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    lock.withLock {
                        val ctx = currentCoroutineContext()
                        network.use {
                            it.start()
                            val check = { ctx.ensureActive(); it.check() }
                            var lastUpdate = 0L
                            files.install(it, { dir -> StatFs(dir.path).availableBytes }, check) { bytes, verifying ->
                                val now = System.nanoTime()
                                if (verifying || now - lastUpdate >= 100_000_000L) {
                                    lastUpdate = now
                                    publish(InstallState(if (verifying) InstallPhase.VERIFYING else InstallPhase.DOWNLOADING, bytes))
                                }
                            }
                        }
                        publish(InstallState(InstallPhase.READY, modelBytes))
                    }
                }
            } catch (error: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    lock.withLock {
                        recover(when {
                            error is CancellationException -> null
                            network.networkLost -> "Download paused because the network changed. Resume to continue."
                            error is DownloadProblem -> error.message
                            error is java.net.UnknownHostException -> "Couldn't find the download server (${error.message}). Check your connection, then resume."
                            else -> "Download interrupted (${error.message ?: error.javaClass.simpleName}). Check your connection and available storage, then resume."
                        })
                    }
                }
                if (error is CancellationException) throw error
            } finally {
                transfer = null
            }
        }
    }

    fun pause() {
        val current = transfer ?: return
        operation?.cancel()
        current.cancel()
    }

    fun delete(stop: () -> Unit) {
        if (state.value.phase in setOf(InstallPhase.CHECKING, InstallPhase.DELETING)) return
        val previous = operation
        pause()
        stop()
        _state.value = InstallState(InstallPhase.DELETING)
        operation = scope.launch {
            previous?.join()
            withContext(Dispatchers.IO) {
                lock.withLock {
                    val error = try { files.delete(); null } catch (e: IOException) { e.message ?: "Could not delete the model" }
                    recover(error, deleting = true)
                }
            }
        }
    }

    // Holding the lease prevents deletion while native sessions still hold the paths.
    suspend fun <T> useInstalled(block: suspend (File) -> T): T = lock.withLock {
        check(accepted()) { "Accept the model license in Settings" }
        if (state.value.phase != InstallPhase.READY) throw SpeechProblem("Supertonic is not installed")
        if (!isInstalled()) {
            publish(InstallState(InstallPhase.MISSING, error = "Model files are damaged. Download the model again."))
            throw SpeechProblem("Supertonic model files are damaged")
        }
        block(files.ready)
    }

    private fun isInstalled() = try { files.installed() } catch (_: IOException) { false }

    private fun recover(error: String? = null, deleting: Boolean = false) {
        if (_state.value.phase == InstallPhase.DELETING && !deleting) return
        val ready = isInstalled()
        val bytes = if (ready) modelBytes else files.progress()
        publish(InstallState(when {
            ready -> InstallPhase.READY
            files.hasStaging() -> InstallPhase.PAUSED
            else -> InstallPhase.MISSING
        }, bytes, error), deleting)
    }

    private fun publish(value: InstallState, deleting: Boolean = false) {
        _state.update { if (it.phase == InstallPhase.DELETING && !deleting) it else value }
    }
}

/** Any validated network, Wi-Fi or mobile data: the user starts the download, and Settings says it may use mobile data. */
private fun NetworkCapabilities?.allowsDownload() = this != null &&
    hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

/** Socket and DNS are bound to the selected default network, even across CDN redirects. */
private class NetworkTransfer(private val manager: ConnectivityManager) : ModelTransport, AutoCloseable {
    private val monitor = Any()
    private lateinit var selected: Network
    private lateinit var client: OkHttpClient
    private var registered = false
    private var canceled = false
    private var call: Call? = null
    @Volatile var networkLost = false
        private set

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { if (network != selected) lost() }
        override fun onLost(network: Network) { if (network == selected) lost() }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (network == selected && !capabilities.allowsDownload()) lost()
        }
    }

    fun start() {
        selected = manager.activeNetwork ?: throw DownloadProblem("Connect to the internet to download.")
        verifyNetwork()
        manager.registerDefaultNetworkCallback(callback)
        registered = true
        val base = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .socketFactory(selected.socketFactory)
            .proxy(java.net.Proxy.NO_PROXY)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .build()
        client = base.newBuilder().dns(PublicDns.over(base, object : Dns {
            override fun lookup(hostname: String) = selected.getAllByName(hostname).toList()
        })).build()
        verifyNetwork()
    }

    private fun verifyNetwork() {
        if (manager.activeNetwork != selected || !manager.getNetworkCapabilities(selected).allowsDownload()) {
            lost()
            throw DownloadProblem("Connect to the internet to download.")
        }
        check()
    }

    private fun lost() { networkLost = true; cancel() }
    fun cancel() = synchronized(monitor) { canceled = true; call?.cancel(); Unit }
    fun check() = synchronized(monitor) {
        if (canceled) throw DownloadProblem("Download paused")
    }

    override fun open(path: String, offset: Long): ModelResponse {
        verifyNetwork()
        val request = Request.Builder().url(MODEL_URL + path).header("Accept-Encoding", "identity").apply {
            if (offset > 0) header("Range", "bytes=$offset-")
        }.build()
        val pending = synchronized(monitor) { check(); client.newCall(request).also { call = it } }
        val response = pending.execute()
        val responseBody = response.body ?: run { response.close(); throw DownloadProblem("Empty download response") }
        return object : ModelResponse {
            override val status = response.code
            override val body = responseBody.byteStream()
            override val length = responseBody.contentLength()
            override fun headers(name: String) = response.headers(name)
            override fun close() { response.close() }
        }
    }

    override fun close() {
        if (registered) manager.unregisterNetworkCallback(callback)
        if (::client.isInitialized) client.connectionPool.evictAll()
    }
}
