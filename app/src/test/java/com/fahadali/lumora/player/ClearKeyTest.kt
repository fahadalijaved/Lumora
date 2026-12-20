package com.fahadali.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClearKeyTest {

    @Test
    fun kidKeyPairBecomesJwkLicense() {
        val json = StreamSourceFactory.clearKeyJson(
            "00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100"
        )
        assertEquals(
            """{"keys":[{"kty":"oct","kid":"ABEiM0RVZneImaq7zN3u_w","k":"_-7dzLuqmYh3ZlVEMyIRAA"}],"type":"temporary"}""",
            json,
        )
    }

    @Test
    fun jsonMapFormIsAccepted() {
        val json = StreamSourceFactory.clearKeyJson(
            """{"00112233445566778899aabbccddeeff":"ffeeddccbbaa99887766554433221100"}"""
        )!!
        assert(json.contains("\"kid\":\"ABEiM0RVZneImaq7zN3u_w\""))
    }

    @Test
    fun readyLicensePassesThroughAndGarbageIsRejected() {
        val ready = """{"keys":[{"kty":"oct","kid":"a","k":"b"}]}"""
        assertEquals(ready, StreamSourceFactory.clearKeyJson(ready))
        assertNull(StreamSourceFactory.clearKeyJson("not a key"))
    }
}
