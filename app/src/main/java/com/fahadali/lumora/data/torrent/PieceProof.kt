package com.fahadali.lumora.data.torrent

import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * libtorrent says it has a piece when its hash was right in memory; its last bytes can still be on their way to the disk,
 * and the file read there gives zeros (2 of 639 pieces of a test film, 2026-12-24: a glitch in the picture). So a piece is
 * read whole and held against its own hash before any of it is sent. Pure but for the file (PieceProofTest).
 */
internal object PieceProof {
    /** The bytes [from] (a place in the file) .. + [length] are the piece with [sha1]. */
    fun holds(file: RandomAccessFile, from: Long, length: Int, sha1: ByteArray): Boolean {
        if (file.length() < from + length) return false
        val digest = MessageDigest.getInstance("SHA-1")
        val buf = ByteArray(256 * 1024)
        file.seek(from)
        var left = length
        while (left > 0) {
            val n = file.read(buf, 0, minOf(buf.size, left))
            if (n <= 0) return false
            digest.update(buf, 0, n)
            left -= n
        }
        return digest.digest().contentEquals(sha1)
    }
}
