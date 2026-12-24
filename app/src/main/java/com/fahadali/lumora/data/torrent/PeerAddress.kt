package com.fahadali.lumora.data.torrent

/** A peer as libtorrent4j writes it ("tcp://1.2.3.4:6881", "tcp://[2001:db8::1]:6881"), as address and port. Pure (PeerAddressTest). */
internal object PeerAddress {
    fun of(text: String): Pair<String, Int>? {
        val plain = text.substringAfter("://")
        val port = plain.substringAfterLast(':', "").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val ip = plain.substringBeforeLast(':').removePrefix("[").removeSuffix("]")
        return if (ip.isEmpty()) null else ip to port
    }
}
