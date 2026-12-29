package com.jeffarese.rexmobile

import android.os.Handler
import androidx.compose.ui.platform.AndroidUiDispatcher
import java.lang.reflect.Method
import kotlin.coroutines.ContinuationInterceptor
import org.robolectric.TestLifecycleApplication

/**
 * The app under Robolectric, which finds it by its name. It keeps one test's leftovers from hanging the rest.
 *
 * In a Compose test, code after IO goes on in the IO thread. If it writes Compose state just as the
 * test ends, Compose posts to the main looper to apply it, and Robolectric's reset drops the post.
 * Compose still counts it as on its way, so never posts again, and every later test in the process
 * waits a minute and fails with AppNotIdleException. Posting it once more gets it going.
 */
class TestRexMobileApp : RexMobileApp(), TestLifecycleApplication {
    override fun beforeTest(method: Method) {
        val dispatcher = checkNotNull(AndroidUiDispatcher.Main[ContinuationInterceptor])
        fun field(name: String) = dispatcher.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(dispatcher)
        if (field("scheduledTrampolineDispatch") == true) (field("handler") as Handler).post(field("dispatchCallback") as Runnable)
    }

    override fun prepareTest(test: Any) = Unit

    override fun afterTest(method: Method) = Unit
}
