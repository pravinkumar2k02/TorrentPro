package com.torrentpro.app.data.engine

import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Serves a downloading video to the built-in player (or an external one) on this device.
 *
 * It listens on the loopback address only, so other devices on the network cannot reach it,
 * and it only serves paths carrying a signature made by this app.
 */
class LocalStreamServer(
    preferredPort: Int,
    private val signer: UrlSigner,
    private val sourceFor: (File) -> StreamSource? = { null }
) {

    @Volatile
    var activePort: Int = preferredPort
        private set

    @Volatile
    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    private val clients: MutableSet<Socket> = ConcurrentHashMap.newKeySet()

    @Synchronized
    fun start() {
        if (executor != null) return
        val pool = Executors.newCachedThreadPool()
        executor = pool
        val bound = CountDownLatch(1)
        pool.execute {
            val server = try {
                bind(activePort)
            } catch (e: IOException) {
                Log.w(TAG, "Port $activePort is busy, picking another: ${e.message}")
                try {
                    bind(0)
                } catch (e2: IOException) {
                    Log.e(TAG, "Could not start the stream server", e2)
                    bound.countDown()
                    return@execute
                }
            }
            serverSocket = server
            activePort = server.localPort
            bound.countDown()
            try {
                while (!server.isClosed) {
                    val client = server.accept()
                    clients.add(client)
                    pool.execute { handleClient(client) }
                }
            } catch (e: Exception) {
                if (!server.isClosed) Log.e(TAG, "Stream server stopped: ${e.message}")
            }
        }
        // Wait for the port, so a link built straight after this has the right one
        bound.await(2, TimeUnit.SECONDS)
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        clients.forEach { runCatching { it.close() } }
        clients.clear()
        executor?.shutdownNow()
        executor = null
    }

    fun getStreamUrl(filePath: String): String {
        val encoded = URLEncoder.encode(filePath, "UTF-8")
        return "http://127.0.0.1:$activePort/stream?file=$encoded&sig=${signer.sign(filePath)}"
    }

    private fun bind(port: Int) =
        ServerSocket(port, 16, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))

    private fun handleClient(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                val parts = (reader.readLine() ?: return).split(" ")
                val out = s.getOutputStream()
                val method = parts[0]
                if (parts.size < 2 || (method != "GET" && method != "HEAD")) {
                    return sendError(out, 400, "Bad Request")
                }

                var rangeHeader: String? = null
                for (i in 0 until MAX_HEADER_LINES) {
                    val line = reader.readLine()
                    if (line.isNullOrBlank()) break
                    if (line.startsWith("range:", ignoreCase = true)) {
                        rangeHeader = line.substring(6).trim()
                    }
                }

                val uri = parts[1]
                if (!uri.startsWith("/stream?")) return sendError(out, 404, "Not Found")
                val query = uri.substringAfter('?').split('&')
                    .associate { it.substringBefore('=') to it.substringAfter('=', "") }
                val path = URLDecoder.decode(query["file"].orEmpty(), "UTF-8")
                if (path.isEmpty() || !signer.verify(path, query["sig"].orEmpty())) {
                    return sendError(out, 403, "Forbidden")
                }

                serveFile(out, File(path), rangeHeader, headOnly = method == "HEAD")
            }
        } catch (_: SocketException) {
            // The player closes connections while seeking
        } catch (e: Throwable) {
            // Also errors such as running out of memory: they end this one request, not the app
            Log.w(TAG, "Stream request ended: ${e.message}")
        } finally {
            clients.remove(socket)
        }
    }

    private fun serveFile(out: OutputStream, file: File, rangeHeader: String?, headOnly: Boolean) {
        val source = sourceFor(file)
        if (source == null && (!file.canRead() || file.length() == 0L)) {
            return sendError(out, 503, "File Not Ready")
        }
        val total = source?.totalBytes ?: file.length()

        val range = HttpRange.parse(rangeHeader, total)
        if (range == null) {
            out.write(
                "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    .toByteArray()
            )
            return
        }

        val header = buildString {
            if (range.isPartial) {
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Range: bytes ${range.start}-${range.end}/$total\r\n")
            } else {
                append("HTTP/1.1 200 OK\r\n")
            }
            append("Content-Type: ${mimeType(file.name)}\r\n")
            append("Content-Length: ${range.length}\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.flush()
        if (headOnly) return

        val buffer = ByteArray(64 * 1024)
        var position = range.start
        var remaining = range.length
        var waitedMs = 0L
        var raf: RandomAccessFile? = null
        try {
            while (remaining > 0 && !Thread.currentThread().isInterrupted) {
                var chunk = minOf(buffer.size.toLong(), remaining)
                if (source != null) chunk = source.availableBytes(position, chunk)

                var read = -1
                if (chunk > 0 && (raf != null || file.exists())) {
                    val reader = raf ?: RandomAccessFile(file, "r").also { raf = it }
                    reader.seek(position)
                    read = reader.read(buffer, 0, chunk.toInt())
                }

                if (read > 0) {
                    out.write(buffer, 0, read)
                    position += read
                    remaining -= read
                    waitedMs = 0
                } else {
                    // Not downloaded yet: ask for it, then wait so the player just keeps buffering
                    if (source == null || waitedMs >= MAX_WAIT_MS) break
                    if (waitedMs == 0L) source.prioritize(position)
                    out.flush()
                    Thread.sleep(WAIT_STEP_MS)
                    waitedMs += WAIT_STEP_MS
                }
            }
            out.flush()
        } finally {
            raf?.close()
        }
    }

    private fun sendError(out: OutputStream, code: Int, status: String) {
        out.write(
            "HTTP/1.1 $code $status\r\nContent-Type: text/plain\r\nContent-Length: ${status.length}\r\nConnection: close\r\n\r\n$status"
                .toByteArray(StandardCharsets.UTF_8)
        )
        out.flush()
    }

    private fun mimeType(fileName: String): String =
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "ts" -> "video/mp2t"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "ogg" -> "audio/ogg"
            else -> "application/octet-stream"
        }

    companion object {
        private const val TAG = "LocalStreamServer"
        private const val MAX_HEADER_LINES = 100
        private const val WAIT_STEP_MS = 250L

        /** The player is given a longer read timeout than this. */
        const val MAX_WAIT_MS = 90_000L
    }
}
