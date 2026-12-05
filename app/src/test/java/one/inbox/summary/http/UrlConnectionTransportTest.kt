package one.inbox.summary.http

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class UrlConnectionTransportTest {
    private lateinit var server: ServerSocket
    private val paths = mutableListOf<String>()

    /** Answers every request with a 302 to /elsewhere, recording the paths it was asked for. */
    @Before
    fun setUp() {
        server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    val requestLine = reader.readLine() ?: return@use
                    synchronized(paths) { paths += requestLine.split(" ")[1] }
                    while (reader.readLine()?.isNotEmpty() == true) Unit
                    s.getOutputStream().write(
                        "HTTP/1.1 302 Found\r\nLocation: /elsewhere\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(),
                    )
                }
            }
        }
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun redirectsAreNotFollowedSoKeysStayOnTheConfiguredHost() = runBlocking {
        val url = "http://127.0.0.1:${server.localPort}/models"
        val response = UrlConnectionTransport().execute("GET", url, mapOf("x-api-key" to "sk-ant-secret"), null)
        assertEquals(302, response.code)
        assertEquals(listOf("/models"), synchronized(paths) { paths.toList() })
    }
}
