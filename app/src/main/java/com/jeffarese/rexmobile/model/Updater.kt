package com.jeffarese.rexmobile.model

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.core.content.pm.PackageInfoCompat
import androidx.profileinstaller.DeviceProfileWriter
import androidx.profileinstaller.ProfileInstaller
import com.jeffarese.rexmobile.BuildConfig
import com.jeffarese.rexmobile.UpdateJob
import com.jeffarese.rexmobile.UpdateReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Where the app's own update is. */
sealed interface UpdateState {
    /** Not checked yet, or this build doesn't update itself. */
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** The last check the user asked for failed. Checks of the app's own stay quiet. */
    data class Failed(val message: String) : UpdateState

    /** A newer version, not downloaded yet: the phone is on a metered network, or the download failed. */
    data class Available(override val release: Release, val error: String? = null) : WithRelease
    data class Downloading(override val release: Release, val progress: Float) : WithRelease
    /** Downloaded and checked, waiting for the user. [error] is why the last try to install it failed. */
    data class Ready(override val release: Release, val apk: File, val error: String? = null) : WithRelease
    /** Handed to Android, which may ask the user to confirm. */
    data class Installing(override val release: Release, val apk: File) : WithRelease

    sealed interface WithRelease : UpdateState { val release: Release }
}

/**
 * Keeps the app up to date from its releases on GitHub: checks now and then, while the app is open and,
 * through [UpdateJob], while it is closed, downloads a new version by itself on Wi-Fi, and installs it
 * when the user says so or, once they have been away a while, by itself.
 *
 * Android asks the user once to let xer install apps. From then on, on Android 12 and later, it
 * installs xer's updates without asking, as xer declares UPDATE_PACKAGES_WITHOUT_USER_ACTION;
 * before 12 it asks each time, so updates wait for the user there.
 */
class Updater(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Null where the build doesn't update itself, such as a debug build, whose key differs. */
    private val feed: ReleaseFeed?,
    val currentVersion: String = BuildConfig.VERSION_NAME,
    private val dir: File = File(context.cacheDir, "updates"),
    private val verify: (File) -> String? = { checkApk(context, it) },
    private val metered: () -> Boolean = { isMetered(context) },
    private val clock: () -> Long = System::currentTimeMillis,
    /** The dex metadata file to install beside an APK, or null to install it alone. */
    private val makeProfile: (File) -> ByteArray? = { dexMetadata(context, it, dir) },
    /**
     * How long until installing an update, which closes the app, costs the user nothing: null while the
     * app is on screen, else what is left of the time it keeps their place after they leave, or 0. Always
     * null leaves every update to the user.
     */
    private val untilAway: () -> Long? = { null },
    /** Come back in so many milliseconds to install the update by itself, even if the app is closed by then. */
    private val installLater: (Long) -> Unit = { UpdateJob.scheduleInstall(context, it) },
    /** How long a check waits for GitHub before giving up, so a lookup that never answers can't leave it checking. */
    private val checkTimeoutMs: Long = CHECK_TIMEOUT_MS,
) {
    private val prefs = prefs(context)

    val enabled: Boolean get() = feed != null

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    /** The release this version came from, while its notes are still to be seen. */
    private val _justUpdated = MutableStateFlow<Release?>(null)
    val justUpdated: StateFlow<Release?> = _justUpdated

    /** The version whose card the user put off, for [SNOOZE_MS]. Settings still offers it. */
    private val _snoozed = MutableStateFlow<String?>(null)
    val snoozed: StateFlow<String?> = _snoozed

    /** When a check last reached GitHub, in milliseconds since the epoch, or 0. */
    val lastChecked: Long get() = prefs.getLong(CHECKED_AT, 0)

    /** Install once Android lets xer, after sending the user to allow it. */
    @Volatile private var installWhenAllowed = false
    @Volatile private var session: Int? = null
    /** Android's confirmation for [session], to show again if the user left the app while it was up. */
    @Volatile private var confirm: Intent? = null
    /** Whether [session] carries the APK's profile. */
    @Volatile private var profiled = false
    /** Whether [session] is an update xer started by itself, which waits for the user if Android asks them after all. */
    @Volatile private var quietly = false

    /** Whether Android installs an update without asking the user: from Android 12, once xer may install apps. */
    val installsByItself: Boolean get() = enabled && Build.VERSION.SDK_INT >= 31 && canInstall()

    init {
        val saved = prefs.getString(RELEASE, null)?.let(Release::fromJson)
        val last = prefs.getString(LAST_RUN, null)
        when {
            saved == null -> Unit
            compareVersions(saved.version, currentVersion) > 0 ->
                // Downloaded before the app last closed: ready again without the network.
                fileFor(saved).takeIf { it.exists() }?.let { _state.value = UpdateState.Ready(saved, it) }
            compareVersions(saved.version, currentVersion) == 0 && last != null && compareVersions(last, currentVersion) < 0 ->
                _justUpdated.value = saved
            else -> prefs.edit().remove(RELEASE).apply()
        }
        if (_justUpdated.value == null) prefs.edit().putString(LAST_RUN, currentVersion).apply()
        if (_state.value !is UpdateState.Ready) dir.listFiles()?.forEach { it.delete() }
        prefs.getString(SNOOZED, null)?.takeIf { clock() - prefs.getLong(SNOOZED_AT, 0) < SNOOZE_MS }?.let { _snoozed.value = it }
    }

    /** Main thread, each time the app's screen comes back. */
    fun onResume() {
        context.getSystemService(android.app.NotificationManager::class.java)?.cancel(Notifier.UPDATED_ID)
        if (installWhenAllowed && canInstall()) {
            installWhenAllowed = false
            install()
        }
        (_state.value as? UpdateState.Installing)?.let { s ->
            // No session yet while install() is still making it, as just above.
            val id = session ?: return@let
            if (context.packageManager.packageInstaller.getSessionInfo(id) == null) {
                _state.value = UpdateState.Ready(s.release, s.apk)
            } else confirm?.let { showConfirm(it) }
        }
        // Once per launch, then every few hours.
        if (enabled && (_state.value is UpdateState.Idle || clock() - lastChecked > CHECK_EVERY_MS)) check(manual = false)
    }

    /** Ask GitHub for a newer version. A check the user asked for downloads on any network, and says when it fails. */
    fun check(manual: Boolean = true) {
        val feed = feed ?: return
        val before = _state.value
        if (before is UpdateState.Checking || before is UpdateState.Downloading || before is UpdateState.Installing) return
        _state.value = UpdateState.Checking
        scope.launch {
            val result = try {
                // A blocked DNS lookup ignores OkHttp's timeouts and cancellation, so stop waiting for it here
                // instead: the blocked thread finishes on its own and its answer is dropped.
                val lookup = scope.async(Dispatchers.IO) { feed.latest() }
                try {
                    Result.success(withTimeout(checkTimeoutMs) { lookup.await() })
                } catch (e: TimeoutCancellationException) {
                    lookup.cancel()
                    Result.failure(java.io.IOException("GitHub didn't answer in ${checkTimeoutMs / 1000} seconds"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.onFailure { e ->
                _state.value = if (manual) UpdateState.Failed(e.message ?: "No connection") else before
                return@launch
            }
            prefs.edit().putLong(CHECKED_AT, clock()).apply()
            val release = result.getOrNull()
            if (release == null || compareVersions(release.version, currentVersion) <= 0) {
                _state.value = UpdateState.UpToDate
                return@launch
            }
            val have = (before as? UpdateState.Ready)?.takeIf { it.release.version == release.version && it.apk.exists() }
            when {
                have != null -> if (quietNow(have)) install(have, quietly = true) else _state.value = have
                manual || !metered() -> download(release)
                else -> _state.value = UpdateState.Available(release)
            }
        }
    }

    /** Download [release] and check it is xer, newer, and signed with xer's key. */
    fun download(release: Release) {
        val feed = feed ?: return
        val now = _state.value
        if (now is UpdateState.Downloading || now is UpdateState.Installing) return
        _state.value = UpdateState.Downloading(release, 0f)
        scope.launch {
            val done = try {
                withContext(Dispatchers.IO) {
                    dir.mkdirs()
                    dir.listFiles()?.forEach { it.delete() }
                    val apk = fileFor(release)
                    feed.download(release, apk) { read, total ->
                        _state.value = UpdateState.Downloading(release, if (total > 0) (read.toFloat() / total).coerceIn(0f, 1f) else 0f)
                    }
                    verify(apk)?.let { problem ->
                        apk.delete()
                        throw java.io.IOException(problem)
                    }
                    prefs.edit().putString(RELEASE, release.toJson()).apply()
                    UpdateState.Ready(release, apk)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Available(release, e.message ?: "The download failed")
            }
            if (done is UpdateState.Ready && quietNow(done)) install(done, quietly = true) else _state.value = done
        }
    }

    /** The user left the app: install the update downloaded once they have been away long enough. */
    fun onAway() = installQuietly()

    private fun installQuietly() {
        (_state.value as? UpdateState.Ready)?.let { if (quietNow(it)) install(it, quietly = true) }
    }

    /**
     * Whether to install [ready] now without the user: Android lets xer, and the app has been left
     * long enough that its closing costs them nothing. Left only just now, [installLater] comes back for
     * it. A version the user put off, or whose last install failed, waits for them. Decided before the
     * update shows as ready, so [updateQuietly] never sees it ready on its way to installing.
     */
    private fun quietNow(ready: UpdateState.Ready): Boolean {
        val version = ready.release.version
        if (ready.error != null || version == _snoozed.value || version == prefs.getString(ASKED, null) || !installsByItself) return false
        val wait = untilAway() ?: return false
        if (wait > 0) installLater(wait)
        return wait <= 0
    }

    /**
     * For [UpdateJob], while the app may be closed: install the update downloaded, or look for a new one
     * and download it, which installs it. Returns once none of that is under way, or after [timeoutMs];
     * an install that goes through closes the app before then.
     */
    suspend fun updateQuietly(timeoutMs: Long = JOB_MS) {
        if (!enabled) return
        if (_state.value is UpdateState.Ready) installQuietly() else check(manual = false)
        withTimeoutOrNull(timeoutMs) {
            _state.first { it !is UpdateState.Checking && it !is UpdateState.Downloading && it !is UpdateState.Installing }
        }
    }

    /** Whether Android lets xer install apps. Without it, [permissionIntent] asks. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Android's page for letting xer install apps. [install] runs on coming back once it is allowed. */
    fun permissionIntent(): Intent {
        installWhenAllowed = true
        return Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
    }

    /** Hand the downloaded version to Android. xer closes when it is installed. */
    fun install() {
        (_state.value as? UpdateState.Ready)?.let { install(it, quietly = false) }
    }

    /** [quietly]: by itself, while the user is away. */
    private fun install(ready: UpdateState.Ready, quietly: Boolean) {
        session = null
        confirm = null
        this.quietly = quietly
        _state.value = UpdateState.Installing(ready.release, ready.apk)
        prefs.edit().putString(INSTALLING, ready.release.version).putBoolean(QUIETLY, quietly).apply()
        scope.launch(Dispatchers.IO) { startSession(ready.release, ready.apk, withProfile = true) }
    }

    /**
     * Write [apk] into an install session and commit it. [withProfile] adds the APK's baseline profile
     * beside it, as a dex metadata file: ART then compiles the code it names while installing, so the
     * new version starts as fast as the old one did instead of running interpreted until the phone's
     * overnight dexopt. The profile is a bonus: if it can't be made or written, the update goes
     * without it.
     */
    private fun startSession(release: Release, apk: File, withProfile: Boolean) {
        val profile = if (withProfile) runCatching { makeProfile(apk) }.getOrNull() else null
        try {
            commit(apk, profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (profile != null) startSession(release, apk, withProfile = false)
            else _state.value = UpdateState.Ready(release, apk, e.message ?: "Couldn't start the update")
        }
    }

    private fun commit(apk: File, profile: ByteArray?) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length() + (profile?.size ?: 0))
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        session = id
        profiled = profile != null
        try {
            installer.openSession(id).use { s ->
                s.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    s.fsync(out)
                }
                // Android pairs a dex metadata file with the APK of the same name.
                if (profile != null) s.openWrite("base.dm", 0, profile.size.toLong()).use { out ->
                    out.write(profile)
                    s.fsync(out)
                }
                val status = Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION_STATUS).setPackage(context.packageName)
                // Mutable: Android adds the outcome to it.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                s.commit(PendingIntent.getBroadcast(context, id, status, flags).intentSender)
            }
        } catch (e: Exception) {
            // So a half-written session doesn't keep its copy of the APK until Android clears it.
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** What Android said about the install, from [UpdateReceiver]. */
    fun onInstallStatus(status: Int, message: String?, confirmIntent: Intent?) {
        val installing = _state.value as? UpdateState.Installing ?: return
        when (status) {
            // Android wants the user after all, such as where another app owns xer's updates. Not while
            // they are away: the update waits for them, and doesn't go by itself again.
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (quietly) {
                session?.let { runCatching { context.packageManager.packageInstaller.abandonSession(it) } }
                session = null
                prefs.edit().putString(ASKED, installing.release.version).remove(INSTALLING).apply()
                _state.value = UpdateState.Ready(installing.release, installing.apk)
            } else confirmIntent?.let {
                confirm = it
                showConfirm(it)
            }
            // xer is replaced and this process ends; the new version tells the user it is there.
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                session = null
                confirm = null
                // Android turned down an update that carried a profile: once more without it, unless the
                // user said no.
                if (profiled && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                    profiled = false
                    scope.launch(Dispatchers.IO) { startSession(installing.release, installing.apk, withProfile = false) }
                    return
                }
                prefs.edit().remove(INSTALLING).apply()
                val error = if (status == PackageInstaller.STATUS_FAILURE_ABORTED) null else installError(status, message)
                _state.value = UpdateState.Ready(installing.release, installing.apk, error)
            }
        }
    }

    /** Keep Home's card away for a day. Settings still offers the update. */
    fun snooze(release: Release) {
        prefs.edit().putString(SNOOZED, release.version).putLong(SNOOZED_AT, clock()).apply()
        _snoozed.value = release.version
    }

    /** The user has seen what the new version brought. */
    fun dismissWhatsNew() {
        prefs.edit().putString(LAST_RUN, currentVersion).remove(RELEASE).apply()
        _justUpdated.value = null
    }

    private fun showConfirm(intent: Intent) {
        runCatching { context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun fileFor(release: Release) = File(dir, "rex-${release.version}.apk")

    companion object {
        /** How long between the checks made while the app is open, and by [UpdateJob] while it is closed. */
        const val CHECK_EVERY_MS = 4 * 60 * 60 * 1000L
        const val SNOOZE_MS = 24 * 60 * 60 * 1000L
        /** The longest a check waits for GitHub's answer. */
        const val CHECK_TIMEOUT_MS = 20_000L
        /** The least time the user is away before an update installs by itself, however briefly the app keeps their place. */
        const val AWAY_BEFORE_INSTALL_MS = 60 * 1000L
        /** How long [UpdateJob] waits for an update, inside the ten minutes Android gives a job. */
        const val JOB_MS = 9 * 60 * 1000L

        private const val PREFS = "updates"
        private const val CHECKED_AT = "checked_at"
        /** The release last downloaded, kept until the version after it has shown its notes. */
        private const val RELEASE = "release"
        /** The version that last ran, to tell an update from a first launch. */
        private const val LAST_RUN = "last_run"
        /** The version handed to Android, so the new one knows it was installed from here. */
        private const val INSTALLING = "installing"
        /** Whether [INSTALLING] went by itself, while the user was away. */
        private const val QUIETLY = "quietly"
        /** The version Android asked the user about when it went by itself: it waits for them. */
        private const val ASKED = "asked"
        private const val SNOOZED = "snoozed"
        private const val SNOOZED_AT = "snoozed_at"

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /**
         * xer has just been replaced. If it replaced itself, say so: the old one closed under the user,
         * or updated while they were away.
         */
        fun onReplaced(context: Context) {
            val prefs = prefs(context)
            if (prefs.getString(INSTALLING, null) != BuildConfig.VERSION_NAME) return
            val quietly = prefs.getBoolean(QUIETLY, false)
            prefs.edit().remove(INSTALLING).remove(QUIETLY).apply()
            Notifier(context).updated(BuildConfig.VERSION_NAME, quietly)
        }

        private fun installError(status: Int, message: String?) = when (status) {
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough space on the phone"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "It conflicts with the installed app"
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "It doesn't work on this phone"
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "The phone blocked it"
            else -> message?.takeIf { it.isNotBlank() } ?: "The update failed"
        }

        private fun isMetered(context: Context) =
            context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

        /** Why [apk] can't update this app, or null if it can: it must be xer, newer, and signed with the same key. */
        fun checkApk(context: Context, apk: File): String? {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val archive = pm.getPackageArchiveInfo(apk.path, flags) ?: return "The download isn't an app"
            if (archive.packageName != context.packageName) return "The download is a different app"
            val installed = pm.getPackageInfo(context.packageName, flags)
            if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
                return "The download isn't newer than this version"
            }
            val theirs = signers(archive)
            val ours = signers(installed)
            if (theirs != null && ours != null && theirs != ours) return "The download isn't signed with xer's key"
            return null
        }

        /**
         * [apk]'s baseline profile as a dex metadata file for this phone, or null where there is none or
         * it can't be made. It comes from the APK's own assets/dexopt, so it always matches that APK's
         * code. Those hold it in the one format AGP writes for every Android version; profileinstaller's
         * writer turns it into the format this phone's ART reads, as it does when an app installs its
         * profile on first launch, and the result goes in a zip as primary.prof, which is what a dex
         * metadata file is. [scratch] is a directory to transcode in.
         */
        @SuppressLint("RestrictedApi") // Only profileinstaller's writer knows each Android version's format.
        fun dexMetadata(context: Context, apk: File, scratch: File): ByteArray? {
            // Android installs dex metadata from version 9.
            if (Build.VERSION.SDK_INT < 28) return null
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(apk.path, 0)?.applicationInfo ?: return null
            info.sourceDir = apk.path
            info.publicSourceDir = apk.path
            val assets = pm.getResourcesForApplication(info).assets
            val prof = File(scratch, "primary.prof")
            try {
                prof.delete()
                val writer = DeviceProfileWriter(
                    assets, Runnable::run, QuietDiagnostics, "base.apk",
                    "dexopt/baseline.prof", "dexopt/baseline.profm", prof,
                )
                if (!writer.deviceAllowsProfileInstallerAotWrites()) return null
                if (!writer.read().transcodeIfNeeded().write()) return null
                val bytes = ByteArrayOutputStream()
                ZipOutputStream(bytes).use { zip ->
                    zip.putNextEntry(ZipEntry("primary.prof"))
                    prof.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                return bytes.toByteArray()
            } finally {
                prof.delete()
            }
        }

        private object QuietDiagnostics : ProfileInstaller.DiagnosticsCallback {
            override fun onDiagnosticReceived(code: Int, data: Any?) = Unit
            override fun onResultReceived(code: Int, data: Any?) = Unit
        }

        @Suppress("DEPRECATION")
        private fun signers(p: PackageInfo): Set<String>? =
            if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
            else p.signatures?.map { it.toCharsString() }?.toSet()
    }
}
