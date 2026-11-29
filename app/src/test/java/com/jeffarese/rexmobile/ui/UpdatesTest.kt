package com.jeffarese.rexmobile.ui

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.model.ReleaseFeed
import com.jeffarese.rexmobile.model.UpdateState
import com.jeffarese.rexmobile.model.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The update sheet draws, with its image, for a version on its way and for the one just installed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class UpdatesTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dir = File(context.cacheDir, "updates-ui-test")
    private val apk = ByteArray(50_000) { it.toByte() }
    private var downloadGate: CountDownLatch? = null

    private val github = Interceptor { chain ->
        val request = chain.request()
        val body = if (request.url.encodedPath.endsWith("/releases/latest"))
            """{"tag_name":"v0.3.2","body":"- New in 0.3.2","assets":[{"name":"rex-mobile-0.3.2.apk","url":"https://api.github.com/a/0.3.2","size":${apk.size}}]}"""
                .toByteArray()
        else {
            check(downloadGate?.await(10, TimeUnit.SECONDS) != false)
            apk
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("")
            .body(body.toResponseBody("application/octet-stream".toMediaType())).build()
    }

    private fun updater(current: String, metered: Boolean) = Updater(
        context, scope, ReleaseFeed("o/r", OkHttpClient.Builder().addInterceptor(github).build()),
        currentVersion = current, dir = dir, verify = { null }, metered = { metered },
    )

    private fun <T> Updater.await(test: (UpdateState) -> T?): T = runBlocking {
        withTimeout(5_000) { state.first { test(it) != null } }.let { test(it)!! }
    }

    @Before
    fun setUp() {
        dir.deleteRecursively()
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        downloadGate?.countDown()
        scope.cancel()
    }

    @Test
    fun aVersionOnItsWayShowsItsSheet() {
        // On mobile data it waits to be downloaded.
        val u = updater(current = "0.3.1", metered = true).apply { check(manual = false) }
        u.await { it as? UpdateState.Available }
        rule.setContent { RexTheme { UpdateSheet(u, onDismiss = {}) } }
        rule.onNodeWithText("xer 0.3.2").assertExists()
        rule.onNodeWithText("New in 0.3.2").assertExists()
    }

    @Test
    fun cardCrossFadesIntoDownloading() {
        val u = updater(current = "0.3.1", metered = true).apply { check(manual = false) }
        val available = u.await { it as? UpdateState.Available }
        downloadGate = CountDownLatch(1)
        rule.setContent { RexTheme { UpdateCard(u, onOpen = {}) } }
        val old = rule.onNodeWithText("xer 0.3.2", useUnmergedTree = true)
        val next = rule.onNodeWithText("Downloading xer 0.3.2", useUnmergedTree = true)
        old.assertExists()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { u.download(available.release) }
        advance(80)
        old.assertExists()
        next.assertExists()
        advance(Motion.SIZE_MS.toLong())
        old.assertDoesNotExist()
        next.assertExists()
    }

    @Test
    fun sheetCrossFadesItsActionsAndLaterHidesBeforeDismissal() {
        val u = updater(current = "0.3.1", metered = true).apply { check(manual = false) }
        val available = u.await { it as? UpdateState.Available }
        downloadGate = CountDownLatch(1)
        val open = mutableStateOf(true)
        rule.setContent { RexTheme { if (open.value) UpdateSheet(u, onDismiss = { open.value = false }) } }
        val old = rule.onNodeWithText("Download ·", substring = true, useUnmergedTree = true)
        val next = rule.onNodeWithText("Downloading…", substring = true, useUnmergedTree = true)
        old.assertExists()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { u.download(available.release) }
        advance(80)
        old.assertExists()
        next.assertExists()
        advance(Motion.SIZE_MS.toLong())
        old.assertDoesNotExist()
        next.assertExists()

        rule.onNodeWithText("Later").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(available.release.version, u.snoozed.value)
        advance(80)
        assertTrue(open.value)
        rule.onNodeWithText("New in 0.3.2").assertExists()
        rule.mainClock.autoAdvance = true
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            !open.value
        }
        rule.onNodeWithText("New in 0.3.2").assertDoesNotExist()
    }

    private fun advance(ms: Long) {
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(ms)
    }

    @Test
    fun theVersionJustInstalledShowsItsSheet() {
        updater(current = "0.3.1", metered = false).apply { check() }.await { it as? UpdateState.Ready }
        val after = updater(current = "0.3.2", metered = false)
        rule.setContent { RexTheme { UpdateSheet(after, onDismiss = {}) } }
        rule.onNodeWithText("Updated to 0.3.2").assertExists()
    }
}
