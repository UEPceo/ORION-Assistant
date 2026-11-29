package com.orion.voicelab.connectors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream

class SocialBrokerApiClientTest {
    @Test
    fun boundedResponseReaderAcceptsPayloadAtLimit() {
        val input = ByteArrayInputStream("12345678".toByteArray(Charsets.UTF_8))
        assertEquals("12345678", readBoundedUtf8(input, 8))
    }

    @Test
    fun boundedResponseReaderRejectsPayloadOverLimit() {
        val input = ByteArrayInputStream("123456789".toByteArray(Charsets.UTF_8))
        assertThrows(IllegalStateException::class.java) {
            readBoundedUtf8(input, 8)
        }
    }

    @Test
    fun boundedResponseReaderRejectsNonPositiveLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            readBoundedUtf8(ByteArrayInputStream(byteArrayOf()), 0)
        }
    }

    @Test
    fun boundedResponseReaderPreservesUtf8() {
        val input = ByteArrayInputStream("ORIÓN".toByteArray(Charsets.UTF_8))
        assertEquals("ORIÓN", readBoundedUtf8(input, 32))
    }
}
