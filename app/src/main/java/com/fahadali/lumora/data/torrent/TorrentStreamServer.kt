package com.fahadali.lumora.data.torrent

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.concurrent.thread

/**
 * Minimal local HTTP server (127.0.0.1 only) that streams the active torrent's file with Range
 * support. Reads wait for each piece to arrive, and every new request position (a seek) moves the
 * download's focus there, so seeking anywhere in a film works while it's still downloading.
 */
class TorrentStreamServer(private val engine: TorrentEngine) {
    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort

    fun start() {
        thread(name = "torrent-http", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                thread(name = "torrent-http-conn", isDaemon = true) { runCatching { serve(client) }.onFailure { log(it) } }
            }
        }
    }

    private fun log(t: Throwable) {
        if (t !is SocketException) Log.w("Lumora-Torrent", "stream error", t)
    }

    private fun serve(client: Socket): Unit = client.use { s ->
        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
        val requestLine = reader.readLine() ?: return
        var range: String? = null
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
        }
        val out = s.getOutputStream()
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val hash = parts.getOrNull(1)?.trim('/')?.substringBefore('/')
        val a = engine.active
        if (a == null || a.hash != hash) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val size = a.fileSize
        var start = 0L
        var end = size - 1
        range?.removePrefix("bytes=")?.split('-')?.let { r ->
            r.getOrNull(0)?.toLongOrNull()?.let { start = it }
            r.getOrNull(1)?.toLongOrNull()?.let { end = minOf(it, size - 1) }
        }
        if (start >= size) {
            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val length = end - start + 1
        val header = buildString {
            append(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: ").append(mime(a.file.name)).append("\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: ").append(length).append("\r\n")
            if (range != null) append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray())
        if (method == "HEAD") return
        // This is now the newest request for this torrent; any older one stops. A seek opens a new
        // connection while the old one is still waiting for a piece, and the old one kept dragging
        // the download's focus back to where it was, so the seek never arrived.
        val me = ++a.reader
        engine.advance(a, start)
        engine.focus(a, start)
        send(a, out, start, length, me)
    }

    private fun send(a: TorrentEngine.Active, out: OutputStream, from: Long, length: Long, me: Int) {
        val buf = ByteArray(64 * 1024)
        var pos = from
        val until = from + length
        var raf: RandomAccessFile? = null
        var round = a.round
        // The last piece held against its hash: one check a piece.
        var proved = -1
        var checked = 0
        var late = 0
        var unchecked = 0
        try {
            while (pos < until) {
                if (engine.active !== a || a.reader != me) return
                val piece = a.pieceAt(pos)
                engine.advance(a, pos)
                // Wait for the piece; keep the download focused here while we wait.
                var waited = 0
                while (!a.has(piece)) {
                    if (engine.active !== a || a.reader != me) return
                    if (waited % 40 == 0) engine.focus(a, pos)
                    Thread.sleep(50)
                    waited++
                }
                // Bytes of this piece that belong to the file range we're sending.
                val pieceEndInFile = (piece + 1L) * a.pieceLength - a.fileOffset
                val chunkEnd = minOf(until, pieceEndInFile)
                // A window started again: the file is a new one, the open one only the old one's ghost.
                if (round != a.round) {
                    round = a.round
                    runCatching { raf?.close() }
                    raf = null
                    continue
                }
                if (raf == null) {
                    if (!a.file.exists()) { Thread.sleep(100); continue }
                    raf = RandomAccessFile(a.file, "r")
                }
                if (piece != proved) {
                    val sha1 = a.proof(piece)
                    if (sha1 != null) {
                        val from = piece.toLong() * a.pieceLength - a.fileOffset
                        var tries = 0
                        while (!PieceProof.holds(raf, from, a.info.pieceSize(piece), sha1)) {
                            if (engine.active !== a || a.reader != me || a.round != round) break
                            // Not on the disk yet. After ten seconds it is sent as it is: a glitch beats a film that stops.
                            if (++tries > 200) { android.util.Log.w("Lumora-Torrent", "piece $piece never matched its hash"); break }
                            Thread.sleep(50)
                        }
                        checked++
                        if (tries > 0) late++
                        if (tries > 0) android.util.Log.i("Lumora-Torrent", "piece $piece was ${tries * 50} ms late on the disk")
                        if (a.round != round) continue
                    } else unchecked++
                    proved = piece
                }
                raf.seek(pos)
                while (pos < chunkEnd) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), chunkEnd - pos).toInt())
                    if (n <= 0) { Thread.sleep(50); break }
                    out.write(buf, 0, n)
                    pos += n
                }
            }
            out.flush()
        } finally {
            runCatching { raf?.close() }
            if (checked + unchecked > 0) android.util.Log.i("Lumora-Torrent", "sent from ${from shr 20} MB: $checked pieces checked, $late late, $unchecked without a check")
        }
    }

    private fun mime(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "ts", "m2ts" -> "video/mp2t"
        else -> "application/octet-stream"
    }
}
