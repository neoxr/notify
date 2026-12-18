package com.neoxr.notify.server

import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class WebhookServerTest {
    private val port = ServerSocket(0).use { it.localPort }
    private val received = CopyOnWriteArrayList<String>()
    private val server = WebhookServer(port, "/events", "test-token") {
        received.add(it.body)
        WebhookResult(200, "{}")
    }

    @Before fun start() = server.start()
    @After fun stop() = server.stop()

    private fun post(length: String, token: String = "test-token"): Int =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3000
            val request = "POST /events HTTP/1.1\r\nX-Webhook-Token: $token\r\n" +
                "Content-Length: $length\r\n\r\n{}"
            socket.getOutputStream().write(request.toByteArray())
            socket.shutdownOutput()
            socket.getInputStream().bufferedReader().readLine().split(" ")[1].toInt()
        }

    @Test fun rejectsInvalidAndTruncatedBodiesBeforeDelivery() {
        for (length in listOf("-1", "invalid", "5")) assertEquals(400, post(length))
        assertEquals(413, post("1048577"))
        assertEquals(0, received.size)
    }

    @Test fun deliversOnlyAuthorizedRequests() {
        assertEquals(401, post("2", "wrong"))
        assertEquals(200, post("2"))
        assertEquals(listOf("{}"), received)
    }
}
