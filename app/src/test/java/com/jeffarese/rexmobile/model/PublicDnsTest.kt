package com.jeffarese.rexmobile.model

import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import org.junit.Assert.*
import org.junit.Test

class PublicDnsTest {
    private val address = InetAddress.getByName("203.0.113.7")
    private val failing = dns { throw UnknownHostException("Unable to resolve host \"$it\": No address associated with hostname") }

    @Test fun aPublicNameThePhoneCantFindIsAskedOfTheNextResolverThatAnswers() {
        val asked = mutableListOf<String>()
        val dns = PublicDns(failing) {
            listOf(dns { asked += "first:$it"; throw IOException("blocked") }, dns { asked += "second:$it"; listOf(address) })
        }
        assertEquals(listOf(address), dns.lookup("api.github.com"))
        assertEquals(listOf("first:api.github.com", "second:api.github.com"), asked)
    }

    @Test fun tailnetLocalAndAddressNamesNeverLeaveThePhone() {
        var asked = false
        val dns = PublicDns(failing) { asked = true; listOf(dns { listOf(address) }) }
        for (name in listOf("omarchy-rex.tail8ef198.ts.net", "omarchy", "printer.local", "100.95.14.54", "fd7a::1")) {
            assertThrows(UnknownHostException::class.java) { dns.lookup(name) }
        }
        assertFalse(asked)
    }

    @Test fun thePhonesAnswerWinsAndTheOriginalFailureIsKeptWhenEveryoneFails() {
        var built = false
        assertEquals(listOf(address), PublicDns(dns { listOf(address) }) { built = true; emptyList() }.lookup("huggingface.co"))
        assertFalse(built)
        val error = assertThrows(UnknownHostException::class.java) {
            PublicDns(failing) { listOf(dns { throw IOException("down") }, dns { emptyList() }) }.lookup("huggingface.co")
        }
        assertTrue(error.message!!.contains("huggingface.co"))
        assertEquals(1, error.suppressed.size)
    }
}

internal fun dns(lookup: (String) -> List<java.net.InetAddress>): okhttp3.Dns = object : okhttp3.Dns {
    override fun lookup(hostname: String) = lookup(hostname)
}
