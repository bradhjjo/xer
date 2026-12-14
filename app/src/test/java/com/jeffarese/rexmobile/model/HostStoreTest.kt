package com.jeffarese.rexmobile.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun clear() {
        context.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }

    @Test fun suggestedLabelsKeepIpLiteralsAndExplicitPorts() {
        assertEquals("192.168.1.4", HostStore.hostLabelFrom("http://192.168.1.4"))
        assertEquals("192.168.1.4:8080", HostStore.hostLabelFrom("http://192.168.1.4:8080"))
        assertEquals("[fd7a::1]:7297", HostStore.hostLabelFrom("https://[fd7a::1]:7297"))
        assertEquals("studio:7297", HostStore.hostLabelFrom("https://studio.tail1234.ts.net:7297"))
        assertEquals("studio", HostStore.hostLabelFrom("https://studio.tail1234.ts.net"))
        assertEquals("My Studio", HostStore(context).add("My Studio", "http://192.168.1.4:8080").label)
    }

    @Test fun addressAndValidatedFeedAreSavedTogetherAndDuplicateIsNotSilent() {
        val store = HostStore(context)
        val host = store.add("Studio", "studio.ts.net", chatFeedUrl = " studio.ts.net:8790/ ")
        assertEquals("https://studio.ts.net:8790", host.chatFeedUrl)
        assertThrows(IllegalArgumentException::class.java) {
            store.add("Other", "studio.ts.net:7297", chatFeedUrl = "other.ts.net:8790")
        }
        assertThrows(IllegalArgumentException::class.java) {
            store.add("Broken", "home.ts.net", chatFeedUrl = "https://user:secret@home.ts.net")
        }
        assertEquals(listOf(host), HostStore(context).hosts.value)
    }
}
