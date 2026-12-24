package com.fahadali.lumora.data.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PeerAddressTest {
    @Test fun asTheLibraryWritesThem() {
        assertEquals("1.2.3.4" to 6881, PeerAddress.of("tcp://1.2.3.4:6881"))
        assertEquals("2001:db8::1" to 51413, PeerAddress.of("tcp://[2001:db8::1]:51413"))
        assertEquals("1.2.3.4" to 6881, PeerAddress.of("1.2.3.4:6881"))
    }

    @Test fun whatIsNoAddressIsLeftOut() {
        for (t in listOf("", "tcp://", "tcp://:6881", "tcp://1.2.3.4", "tcp://1.2.3.4:0", "tcp://1.2.3.4:99999")) assertNull(t, PeerAddress.of(t))
    }
}
