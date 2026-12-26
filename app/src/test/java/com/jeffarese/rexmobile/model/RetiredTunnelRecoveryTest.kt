package com.jeffarese.rexmobile.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.rex.RexJson
import com.jeffarese.rexmobile.rex.TunnelRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RetiredTunnelRecoveryTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("retired-tunnel-test", Context.MODE_PRIVATE)
    private val retired = "https://old.example"
    private val old = TunnelRecord("s1", "xer chat previous", "c1", "b1")

    @Test fun failedAttemptsStopForTheStartAndExpireAcrossRestarts() = runBlocking {
        val rex = FakeRex()
        val contacts = CopyOnWriteArrayList<String>()
        rex.refuses = { contacts += it.host; true }
        val key = "host:$retired"
        assertTrue(prefs.edit().putString(key, RexJson.encodeToString(old)).commit())
        fun start() = RetiredTunnelRecovery(prefs, rex, { emptyList() }, retryDelayMs = 0)

        repeat(3) { index ->
            val recovery = start()
            awaitAll(async { recovery.recover() }, async { recovery.recover("host") })
            recovery.recover()
            assertEquals(2 * (index + 1), contacts.size)
            if (index < 2) {
                val saved = RexJson.decodeFromString<TunnelRecord>(requireNotNull(prefs.getString(key, null)))
                assertEquals(2 * (index + 1), saved.retirementAttempts)
            }
        }
        assertNull(prefs.getString(key, null))
        start().recover()
        assertEquals(List(6) { "old.example" }, contacts)
    }

    @Test fun aChangedAddressRetiresOnlyTheOldEndpointAndKeepsAliases() = runBlocking {
        val rex = FakeRex()
        val contacts = CopyOnWriteArrayList<String>()
        rex.refuses = { contacts += it.host; true }
        val saved = listOf(
            HostConfig(id = "host", label = "Current", url = "https://new.example:7297"),
            HostConfig(id = "other", label = "Other", url = "https://other.example"),
        )
        val currentKey = "host:https://new.example:7297"
        val bareAliasKey = "host:https://new.example"
        val portAliasKey = "other:https://other.example:7297"
        val oldKey = "host:$retired"
        val record = RexJson.encodeToString(old)
        assertTrue(prefs.edit().putString(oldKey, record).putString(currentKey, record)
            .putString(bareAliasKey, record).putString(portAliasKey, record).commit())

        val recovery = RetiredTunnelRecovery(prefs, rex, { saved }, retryDelayMs = 0)
        recovery.recover("host")
        recovery.recover()

        assertEquals(listOf("old.example", "old.example"), contacts)
        assertEquals(record, prefs.getString(currentKey, null))
        assertEquals(record, prefs.getString(bareAliasKey, null))
        assertEquals(record, prefs.getString(portAliasKey, null))
        val stale = RexJson.decodeFromString<TunnelRecord>(requireNotNull(prefs.getString(oldKey, null)))
        assertEquals(2, stale.retirementAttempts)
    }

    @Test fun anExhaustedRecordFromAnInterruptedStartIsForgottenWithoutAConnection() = runBlocking {
        val rex = FakeRex()
        val contacts = CopyOnWriteArrayList<String>()
        rex.refuses = { contacts += it.host; true }
        val key = "host:$retired"
        assertTrue(prefs.edit().putString(key, RexJson.encodeToString(old.copy(retirementAttempts = 6))).commit())

        RetiredTunnelRecovery(prefs, rex, { emptyList() }, retryDelayMs = 0).recover()

        assertTrue(contacts.isEmpty())
        assertNull(prefs.getString(key, null))
    }
}
