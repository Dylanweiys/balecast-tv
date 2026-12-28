package com.balecast.tv.server

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LanHttpServer(
    private val router: HttpRouter,
    private val portRange: IntRange = 8080..8090
) {
    private val running = AtomicBoolean(false)
    private val pool = Executors.newFixedThreadPool(4)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile var boundPort: Int = -1
        private set

    fun start(): Int {
        if (running.get()) return boundPort
        var lastError: Exception? = null
        for (port in portRange) {
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress("0.0.0.0", port))
                serverSocket = socket
                boundPort = port
                running.set(true)
                pool.execute { acceptLoop(socket) }
                return port
            } catch (e: Exception) {
                lastError = e
                try {
                    socket.close()
                } catch (_: Exception) {
                }
            }
        }
        throw IllegalStateException("无法绑定 8080-8090 端口", lastError)
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        boundPort = -1
        pool.shutdownNow()
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            try {
                val client = socket.accept()
                pool.execute { handleClient(client) }
            } catch (_: SocketException) {
                break
            } catch (_: Exception) {
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.soTimeout = 25_000
        try {
            client.use { sock ->
                val input = BufferedInputStream(sock.getInputStream())
                val request = readRequest(input) ?: return
                val response = try {
                    router.route(request)
                } catch (e: Exception) {
                    HttpResponse.json(500, """{"ok":false,"error":"${HttpParser.jsonEscape(e.message ?: "error")}"}""")
                }
                writeResponse(sock, response)
            }
        } catch (_: Exception) {
        }
    }

    private fun readRequest(input: BufferedInputStream): HttpRequest? {
        val headerBytes = ByteArrayOutputStream()
        var last = 0
        var match = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (true) {
            val b = input.read()
            if (b < 0) return null
            headerBytes.write(b)
            if (b.toByte() == end[match]) {
                match++
                if (match == 4) break
            } else {
                match = if (b.toByte() == end[0]) 1 else 0
            }
            last++
            if (last > 64 * 1024) return null
        }
        val headerText = headerBytes.toString(StandardCharsets.ISO_8859_1.name())
        val lines = headerText.split("\r\n")
        if (lines.isEmpty()) return null
        val requestLine = lines[0].split(' ')
        if (requestLine.size < 2) return null
        val method = requestLine[0]
        val target = requestLine[1]
        val (path, query) = HttpParser.splitPathAndQuery(target)
        val headers = HttpParser.parseHeaders(lines.drop(1).filter { it.isNotBlank() })
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (length > 0) {
            val buf = ByteArray(length.coerceAtMost(1024 * 1024))
            var read = 0
            while (read < buf.size) {
                val n = input.read(buf, read, buf.size - read)
                if (n < 0) break
                read += n
            }
            String(buf, 0, read, StandardCharsets.UTF_8)
        } else {
            ""
        }
        return HttpRequest(method, path, query, headers, body)
    }

    private fun writeResponse(socket: Socket, response: HttpResponse) {
        val bodyBytes = response.body.toByteArray(StandardCharsets.UTF_8)
        val extra = buildString {
            HttpRouter.corsHeaders().forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
            response.headers.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
        }
        val header = buildString {
            append("HTTP/1.1 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n")
            append("Content-Type: ").append(response.contentType).append("\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n")
            append(extra)
            append("\r\n")
        }
        val out = socket.getOutputStream()
        out.write(header.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(bodyBytes)
        out.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        404 -> "Not Found"
        409 -> "Conflict"
        500 -> "Internal Server Error"
        else -> "OK"
    }
}
