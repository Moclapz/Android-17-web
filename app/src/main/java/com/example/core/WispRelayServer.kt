package com.example.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Standalone Private Wisp v1 Relay Server bound strictly to 127.0.0.1:<port> (default 6001).
 * Port of relay/main.go + relay/wisp.go so Android devices can run the private relay
 * natively on-device without a PC, Termux, or Python.
 */
class WispRelayServer(
    private val port: Int,
    private val allowedOrigins: Set<String>,
    private val configProvider: () -> WispProtocol.Config,
    private val listener: WispProtocol.Listener
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null

    val isRunning: Boolean
        get() = serverSocket != null && !(serverSocket?.isClosed ?: true)

    @Throws(IOException::class)
    fun start() {
        if (isRunning) return
        val bindAddr = InetAddress.getByName("127.0.0.1")
        val ss = ServerSocket(port, 32, bindAddr)
        ss.reuseAddress = true
        serverSocket = ss

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(6))
        scope = newScope
        listener.onLog("Private Wisp relay listening on ws://127.0.0.1:$port/")

        acceptJob = newScope.launch {
            while (isActive && !ss.isClosed) {
                val client = try {
                    ss.accept()
                } catch (_: IOException) {
                    break
                }
                launch {
                    handleClient(client)
                }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        scope?.cancel()
        scope = null
        listener.onLog("Private Wisp relay stopped")
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream(), 8192)
            val output = socket.getOutputStream()

            val requestLine = readHttpLine(input) ?: run {
                socket.close()
                return
            }
            val parts = requestLine.split(" ")
            if (parts.size < 3) {
                writeHttpError(output, 400, "Bad Request", "malformed request\n")
                socket.close()
                return
            }
            val method = parts[0]
            val path = parts[1]

            val headers = linkedMapOf<String, MutableList<String>>()
            while (true) {
                val line = readHttpLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase()
                    val value = line.substring(colon + 1).trim()
                    headers.getOrPut(key) { mutableListOf() }.add(value)
                }
            }

            val upgrade = headers["upgrade"]?.firstOrNull()?.lowercase()
            if (upgrade != "websocket") {
                writeHttpError(
                    output,
                    426,
                    "Upgrade Required",
                    "wasmdroid's relay: a Wisp server for one page.\n"
                )
                socket.close()
                return
            }

            val origins = headers["origin"].orEmpty()
            if (origins.size != 1 || origins[0] !in allowedOrigins) {
                listener.onConnectionRefused()
                listener.onLog("REFUSED WS origin=${origins.firstOrNull() ?: "none"}", isRefused = true)
                writeHttpError(output, 403, "Forbidden", "Forbidden\n")
                socket.close()
                return
            }

            if (!path.endsWith("/")) {
                writeHttpError(output, 404, "Not Found", "Not Found\n")
                socket.close()
                return
            }

            val wsKey = headers["sec-websocket-key"]?.firstOrNull()
            val wsVer = headers["sec-websocket-version"]?.firstOrNull()
            if (method != "GET" || wsKey.isNullOrBlank() || wsVer != "13") {
                writeHttpError(output, 400, "Bad Request", "invalid websocket handshake\n")
                socket.close()
                return
            }

            // Unlimited read timeout once upgraded to WebSocket
            socket.soTimeout = 0
            WispProtocol.serveWebSocketSession(
                clientSocket = socket,
                inputStream = input,
                outputStream = output,
                secWebSocketKey = wsKey,
                config = configProvider(),
                listener = listener
            )
        } catch (_: IOException) {
            try { socket.close() } catch (_: IOException) {}
        }
    }

    private fun readHttpLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 4096) {
            val ch = input.read()
            if (ch < 0) return if (sb.isEmpty()) null else sb.toString()
            if (ch == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.setLength(sb.length - 1)
                }
                return sb.toString()
            }
            sb.append(ch.toChar())
        }
        return sb.toString()
    }

    private fun writeHttpError(output: java.io.OutputStream, status: Int, reason: String, body: String) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val resp = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        try {
            output.write(resp.toByteArray(Charsets.US_ASCII))
            output.write(bodyBytes)
            output.flush()
        } catch (_: IOException) {
        }
    }
}
