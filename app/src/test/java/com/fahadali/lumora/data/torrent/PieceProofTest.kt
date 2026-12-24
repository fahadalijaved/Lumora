package com.fahadali.lumora.data.torrent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.security.MessageDigest

/** A piece is sent only when the disk really has it. */
class PieceProofTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun zerosWhereThePieceWillBeAreNoPiece() {
        val length = 700_000
        val piece = ByteArray(length) { (it * 31 + it / 7).toByte() }
        val sha1 = MessageDigest.getInstance("SHA-1").digest(piece)
        RandomAccessFile(folder.newFile(), "rw").use { f ->
            assertFalse("no file yet", PieceProof.holds(f, 1000, length, sha1))
            f.setLength(5_000_000)
            assertFalse("room, but nothing in it", PieceProof.holds(f, 1000, length, sha1))
            f.seek(1000); f.write(piece, 0, length - 16_384)
            assertFalse("its last block is still coming", PieceProof.holds(f, 1000, length, sha1))
            f.seek(1000); f.write(piece)
            assertTrue(PieceProof.holds(f, 1000, length, sha1))
            assertFalse("another place", PieceProof.holds(f, 1001, length, sha1))
        }
    }
}
