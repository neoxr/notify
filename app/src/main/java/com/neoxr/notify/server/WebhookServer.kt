package com.neoxr.notify.server

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

data class WebhookRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
    val payload: String,
    val source: String,
    val receivedAt: Long
)

data class WebhookResult(val status: Int, val body: String) {
    companion object {
        fun json(status: Int, block: JSONObject.() -> Unit): WebhookResult =
            WebhookResult(status, JSONObject().apply(block).toString())
    }
}

/**
 * Small single-purpose HTTP server that accepts webhook payloads on the local network.
 * It only implements what is needed for webhooks: request parsing, CORS preflight,
 * a health endpoint and POST delivery to the configured path.
 */
class WebhookServer(
    private val port: Int,
    private val path: String,
    private val token: String,
    private val handler: (WebhookRequest) -> WebhookResult
) {
    @Volatile
    private var running = false
    var rejected: (String, Int) -> Unit = { _, _ -> }
    internal var room: LanRoom? = null
    internal val boundPort get() = serverSocket?.localPort ?: 0
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    private var workers: ThreadPoolExecutor? = null
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    fun start() {
        if (running) return
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(room?.let { InetSocketAddress(it.ip,port) } ?: InetSocketAddress(port))
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
        val capacity = if (room==null) 4 else ROOM_MEMBER_LIMIT + 16
        val queueSize = if (room==null) 12 else 64
        val pool = ThreadPoolExecutor(capacity, capacity, 15, TimeUnit.SECONDS, ArrayBlockingQueue(queueSize),
            java.util.concurrent.ThreadFactory { task -> Thread(task, "webhook-client").apply { isDaemon = true } }
        ).apply { allowCoreThreadTimeOut(true) }
        workers = pool
        serverSocket = socket
        running = true
        acceptThread = Thread({
            while (running && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    clients.add(client)
                    try {
                        pool.execute {
                            try { handle(client) } finally { clients.remove(client) }
                        }
                    } catch (_: java.util.concurrent.RejectedExecutionException) {
                        clients.remove(client)
                        client.use { if (running) respond(it.getOutputStream(),503,"{}") }
                    }
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }, "webhook-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        // A blocked accept can retain the listening socket briefly after close.
        // Wait for it to return before a replacement server binds the same port.
        val listener = acceptThread
        acceptThread = null
        if (listener != null && listener !== Thread.currentThread()) {
            try { listener.join(500) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        workers?.shutdownNow()
        workers = null
        clients.forEach { runCatching { it.close() } }
        clients.clear()
    }

    private fun handle(client: Socket) {
        client.use { socket ->
            try {
                socket.soTimeout = 15_000
                val input = BufferedInputStream(socket.getInputStream())
                val output = socket.getOutputStream()
                val headerBytes = readHeaders(input) ?: return
                val headerText = String(headerBytes, Charsets.ISO_8859_1)
                val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
                val requestLine = lines.firstOrNull()?.split(" ") ?: return
                if (requestLine.size < 2) {
                    respond(output, 400, errorJson("Bad request"))
                    return
                }
                val method = requestLine[0].uppercase()
                val target = requestLine[1]
                val pathPart = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))
                val headers = buildMap {
                    lines.drop(1).forEach { line ->
                        val idx = line.indexOf(':')
                        if (idx > 0) {
                            put(line.substring(0, idx).trim().lowercase(), line.substring(idx + 1).trim())
                        }
                    }
                }

                room?.let {
                    it.serve(socket,method,pathPart,headers,input,output)
                    return
                }
                if (method == "OPTIONS") {
                    respond(output, 204, "")
                    return
                }

                val length = headers["content-length"] ?: "0"
                val declaredLength = length.toIntOrNull()
                if (declaredLength == null || declaredLength < 0) {
                    respond(output, 400, errorJson("Invalid Content-Length"))
                    return
                }
                if (declaredLength > MAX_BODY_BYTES) {
                    respond(output, 413, errorJson("Payload too large (max 1 MB)"))
                    return
                }
                if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
                    respond(output, 411, errorJson("Content-Length header is required"))
                    return
                }
                val bodyBytes = readExactly(input, declaredLength)
                if (bodyBytes.size != declaredLength) {
                    respond(output, 400, errorJson("Incomplete request body"))
                    return
                }
                val body = String(bodyBytes, Charsets.UTF_8)
                val contentType = headers["content-type"] ?: ""
                val source = socket.inetAddress?.hostAddress ?: "unknown"
                val expectedPath = normalizePath(path)

                val httpStatus: Int
                val responseBody: String
                when {
                    method == "GET" && (pathPart == "/health" || pathPart == "/healthz") -> {
                        httpStatus = 200
                        responseBody = JSONObject()
                            .put("ok", true)
                            .put("app", "Notify")
                            .put("port", port)
                            .put("endpoint", expectedPath)
                            .toString()
                    }

                    method == "GET" -> {
                        httpStatus = 200
                        responseBody = JSONObject()
                            .put("ok", true)
                            .put("app", "Notify")
                            .put("message", "POST your JSON payload to $expectedPath")
                            .put("endpoint", expectedPath)
                            .put("health", "/health")
                            .toString()
                    }

                    method == "POST" && (pathPart == expectedPath || pathPart == "/") -> {
                        if (token.isNotBlank() && !isAuthorized(headers, query)) {
                            httpStatus = 401
                            responseBody = errorJson("Invalid or missing token")
                        } else {
                            val normalized = normalizePayload(body, contentType)
                            val request = WebhookRequest(
                                method = method,
                                path = pathPart,
                                query = query,
                                headers = headers,
                                body = body,
                                payload = normalized,
                                source = source,
                                receivedAt = System.currentTimeMillis()
                            )
                            val result = runCatching { handler(request) }.getOrElse { e ->
                                WebhookResult.json(500) {
                                    put("ok", false)
                                    put("error", e.message ?: "Internal error")
                                }
                            }
                            httpStatus = result.status
                            responseBody = result.body
                        }
                    }

                    else -> {
                        httpStatus = 404
                        responseBody = JSONObject()
                            .put("ok", false)
                            .put("error", "Not found")
                            .put("hint", "POST to $expectedPath")
                            .toString()
                    }
                }
                if (httpStatus >= 400 && method == "POST") rejected(source, httpStatus)
                respond(output, httpStatus, responseBody)
            } catch (_: Exception) {
                // Connection dropped or malformed request; nothing to do.
            }
        }
    }

    private fun isAuthorized(headers: Map<String, String>, query: Map<String, String>): Boolean {
        val headerToken = headers["x-webhook-token"]
        val authHeader = headers["authorization"]
        val bearer = if (authHeader != null && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            authHeader.substring(7).trim()
        } else null
        return token == headerToken || token == bearer || token == query["token"]
    }

    private fun normalizePayload(body: String, contentType: String): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return "{}"
        if (contentType.contains("application/x-www-form-urlencoded", ignoreCase = true)) {
            val obj = JSONObject()
            parseQuery(trimmed).forEach { (k, v) -> obj.put(k, v) }
            return obj.toString()
        }
        val looksJson = (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
            (trimmed.startsWith("[") && trimmed.endsWith("]"))
        if (looksJson) {
            val valid = runCatching {
                if (trimmed.startsWith("{")) JSONObject(trimmed) else JSONArray(trimmed)
            }.isSuccess
            if (valid) return trimmed
        }
        return JSONObject().put("message", body).toString()
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split('&').filter { it.isNotBlank() }.mapNotNull { pair ->
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            runCatching {
                URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
            }.getOrNull()
        }.toMap()
    }

    private fun readHeaders(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val pattern = byteArrayOf(13, 10, 13, 10)
        var matched = 0
        while (out.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            if (b.toByte() == pattern[matched]) {
                matched++
                if (matched == pattern.size) return out.toByteArray()
            } else {
                matched = if (b == 13) 1 else 0
            }
        }
        return null
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == length) out else out.copyOf(offset)
    }

    private fun respond(output: java.io.OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val contentType = if (body.isEmpty()) "text/plain; charset=utf-8" else "application/json; charset=utf-8"
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type, Authorization, X-Webhook-Token, X-Requested-With\r\n")
            append("Access-Control-Max-Age: 86400\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        429 -> "Too Many Requests"
        411 -> "Length Required"
        413 -> "Payload Too Large"
        500 -> "Internal Server Error"
        503 -> "Service Unavailable"
        else -> "OK"
    }

    private fun errorJson(message: String): String =
        JSONObject().put("ok", false).put("error", message).toString()

    private fun normalizePath(value: String): String {
        val trimmed = value.trim().ifBlank { "/webhook" }
        return if (trimmed.startsWith("/")) trimmed else "/$trimmed"
    }

    companion object {
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val MAX_BODY_BYTES = 1024 * 1024
    }
}
