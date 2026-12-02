package com.torrentpro.app

import com.torrentpro.app.data.engine.FolderPaths
import com.torrentpro.app.data.engine.HttpRange
import com.torrentpro.app.data.engine.LocalStreamServer
import com.torrentpro.app.data.engine.PieceMath
import com.torrentpro.app.data.engine.StreamSource
import com.torrentpro.app.data.engine.UrlSigner
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class EngineLogicTest {

    private var server: LocalStreamServer? = null
    private val signer = UrlSigner(ByteArray(32) { it.toByte() })

    @After
    fun stopServer() {
        server?.stop()
    }

    private fun startServer(source: (File) -> StreamSource? = { null }) =
        LocalStreamServer(0, signer, source).also {
            it.start()
            server = it
        }

    private fun videoFile(size: Int = 200_000): File =
        File.createTempFile("video", ".mp4").apply {
            deleteOnExit()
            writeBytes(ByteArray(size) { (it % 251).toByte() })
        }

    private fun get(url: String, range: String? = null): Pair<Int, ByteArray> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 3000
        connection.readTimeout = 10000
        if (range != null) connection.setRequestProperty("Range", range)
        val code = connection.responseCode
        val body = (if (code < 400) connection.inputStream else connection.errorStream)?.readBytes() ?: ByteArray(0)
        return code to body
    }

    @Test
    fun serverSendsTheRequestedRange() {
        val file = videoFile()
        val url = startServer().getStreamUrl(file.absolutePath)

        val (code, body) = get(url, "bytes=1000-1999")

        assertEquals(206, code)
        assertArrayEquals(file.readBytes().copyOfRange(1000, 2000), body)
    }

    @Test
    fun serverRefusesAnEditedLink() {
        val allowed = videoFile()
        val secret = File.createTempFile("secret", ".xml").apply { deleteOnExit(); writeText("secret") }
        val url = startServer().getStreamUrl(allowed.absolutePath)
        val signature = url.substringAfter("&sig=")
        val forged = url.substringBefore("?") + "?file=" +
            java.net.URLEncoder.encode(secret.absolutePath, "UTF-8") + "&sig=" + signature

        assertEquals(403, get(forged).first)
        assertEquals(403, get(forged.substringBefore("&sig=")).first)
    }

    @Test
    fun serverCannotBeReachedFromTheNetwork() {
        val port = startServer().activePort
        val outside = Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp && !it.isLoopback }
            .flatMap { Collections.list(it.inetAddresses) }
            .filterIsInstance<Inet4Address>()

        for (address in outside) {
            val connected = try {
                Socket().use { it.connect(InetSocketAddress(address, port), 500) }
                true
            } catch (e: Exception) {
                false
            }
            assertFalse("reachable on ${address.hostAddress}", connected)
        }
    }

    @Test
    fun serverWaitsForDataThatIsStillDownloading() {
        val file = videoFile()
        val downloaded = AtomicLong(50_000)
        val asked = AtomicLong(-1)
        val source = object : StreamSource {
            override val totalBytes = file.length()
            override fun availableBytes(position: Long, max: Long) =
                (downloaded.get() - position).coerceIn(0, max)
            override fun prioritize(position: Long) = asked.set(position)
        }
        val url = startServer { source }.getStreamUrl(file.absolutePath)
        thread {
            Thread.sleep(800)
            downloaded.set(file.length())
        }

        val started = System.currentTimeMillis()
        val (code, body) = get(url)

        assertEquals(200, code)
        assertArrayEquals(file.readBytes(), body)
        assertTrue(System.currentTimeMillis() - started >= 700)
        assertEquals(50_000, asked.get())
    }

    @Test
    fun rangesAreParsed() {
        assertEquals(HttpRange(0, 99, false), HttpRange.parse(null, 100))
        assertEquals(HttpRange(10, 19, true), HttpRange.parse("bytes=10-19", 100))
        assertEquals(HttpRange(10, 99, true), HttpRange.parse("bytes=10-", 100))
        assertEquals(HttpRange(90, 99, true), HttpRange.parse("bytes=-10", 100))
        assertEquals(HttpRange(10, 99, true), HttpRange.parse("bytes=10-5000", 100))
        assertNull(HttpRange.parse("bytes=100-", 100))
    }

    @Test
    fun onlyDownloadedPiecesCountAsAvailable() {
        // The file starts 150 bytes into the torrent, with 100-byte pieces; pieces 1 and 2 are here
        val have = { piece: Int -> piece == 1 || piece == 2 }
        assertEquals(150, PieceMath.availableBytes(150, 1000, 100, 0, 4096, have))
        assertEquals(40, PieceMath.availableBytes(150, 1000, 100, 0, 40, have))
        assertEquals(0, PieceMath.availableBytes(150, 1000, 100, 150, 4096, have))
        assertEquals(30, PieceMath.availableBytes(150, 30, 100, 0, 4096, have))
    }

    @Test
    fun chosenFoldersBecomeRealPaths() {
        val root = "/storage/emulated/0"
        val downloads = "$root/Download"
        fun path(authority: String, id: String) = FolderPaths.fromTree(authority, id, root, downloads)
        val external = "com.android.externalstorage.documents"

        assertEquals("$root/Movies/New", path(external, "primary:Movies/New"))
        assertEquals(root, path(external, "primary:"))
        assertEquals("$root/Documents/x", path(external, "home:x"))
        assertEquals("/storage/1A2B-3C4D/Films", path(external, "1A2B-3C4D:Films"))
        assertEquals(downloads, path("com.android.providers.downloads.documents", "downloads"))
        assertNull(path(external, "primary:../../data"))
        assertNull(path("com.google.android.apps.docs.storage", "doc=1"))
    }
}
