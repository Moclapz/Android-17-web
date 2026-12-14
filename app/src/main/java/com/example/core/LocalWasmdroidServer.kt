package com.example.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Embedded Local HTTP/1.1 + WebSocket Server on 127.0.0.1:8497.
 * Port of local/serve-local.mjs + worker/worker.mjs + worker/file-bucket.mjs:
 *  - Serves unpacked site/ static assets with COOP/COEP/CORP Cross-Origin Isolation headers
 *  - Handles POST /session with HMAC-SHA256 signed `wd` cookie
 *  - Streams android.erofs (983 MB) and lineage/v6/... snapshots via HTTP 206 Range requests
 *    using 64 KB chunks to keep RAM footprint tiny on 4 GB RAM devices
 *  - Upgrades /wisp/ directly to WispProtocol for zero-cap local internet access
 */
class LocalWasmdroidServer(
    private val port: Int,
    private val dataDir: File,
    private val configProvider: () -> WispProtocol.Config,
    private val listener: WispProtocol.Listener
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    private val requestCount = AtomicLong(0)

    private val cookieKey = "wasmdroid-local-cookie-key"
    private val dummyToken = "XXXX.DUMMY.TOKEN.XXXX"
    private val cookieTtlSec = 43200L

    private val imagePathRegex = Regex("^/files/(distros/android(?:-[0-9a-f]{16})?\\.erofs)$")

    val isRunning: Boolean
        get() = serverSocket != null && !(serverSocket?.isClosed ?: true)

    val totalRequests: Long
        get() = requestCount.get()

    @Throws(IOException::class)
    fun start() {
        if (isRunning) return
        val ss = ServerSocket(port, 48, InetAddress.getByName("127.0.0.1"))
        ss.reuseAddress = true
        serverSocket = ss

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(6))
        scope = newScope
        listener.onLog("Local host server listening on http://127.0.0.1:$port")

        acceptJob = newScope.launch {
            while (isActive && !ss.isClosed) {
                val client = try {
                    ss.accept()
                } catch (_: IOException) {
                    break
                }
                launch {
                    handleConnection(client)
                }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try { serverSocket?.close() } catch (_: IOException) {}
        serverSocket = null
        scope?.cancel()
        scope = null
        listener.onLog("Local host server stopped")
    }

    private fun handleConnection(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 20_000
            val input = BufferedInputStream(socket.getInputStream(), 16384)
            val output = socket.getOutputStream()

            val requestLine = readHttpLine(input) ?: run {
                socket.close()
                return
            }
            val parts = requestLine.split(" ")
            if (parts.size < 3) {
                sendSimple(output, 400, "Bad Request", "text/plain", "bad request\n", headOnly = false)
                socket.close()
                return
            }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val pathname = rawTarget.substringBefore('?')

            val headers = linkedMapOf<String, String>()
            while (true) {
                val line = readHttpLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            requestCount.incrementAndGet()

            // WebSocket upgrade for /wisp/
            if (pathname == "/wisp/" && headers["upgrade"]?.equals("websocket", ignoreCase = true) == true) {
                val hostHeader = headers["host"] ?: ""
                val origin = headers["origin"] ?: ""
                val validHosts = setOf("127.0.0.1:$port", "localhost:$port")
                val validOrigins = setOf("http://127.0.0.1:$port", "http://localhost:$port")
                if (hostHeader !in validHosts || origin !in validOrigins) {
                    listener.onConnectionRefused()
                    listener.onLog("REFUSED /wisp/ host=$hostHeader origin=$origin", isRefused = true)
                    sendSimple(output, 403, "Forbidden", "text/plain", "forbidden\n", headOnly = false)
                    socket.close()
                    return
                }
                val wsKey = headers["sec-websocket-key"]
                if (wsKey.isNullOrBlank()) {
                    sendSimple(output, 400, "Bad Request", "text/plain", "missing ws key\n", headOnly = false)
                    socket.close()
                    return
                }
                socket.soTimeout = 0
                WispProtocol.serveWebSocketSession(
                    clientSocket = socket,
                    inputStream = input,
                    outputStream = output,
                    secWebSocketKey = wsKey,
                    config = configProvider(),
                    listener = listener
                )
                return
            }

            when {
                pathname == "/session" -> handleSession(method, headers, input, output)
                pathname == "/__stats" -> {
                    val body = """{"requests":${requestCount.get()},"port":$port}""" + "\n"
                    sendSimple(output, 200, "OK", "application/json", body, headOnly = method == "HEAD")
                }
                pathname.startsWith("/files/") || pathname.startsWith("/lineage/") -> {
                    handleBucketFile(method, pathname, headers, output)
                }
                else -> {
                    val staticPath = if (pathname == "/android.html") "/" else pathname
                    handleStaticFile(method, staticPath, output)
                }
            }
        } catch (_: IOException) {
            // Client closed connection mid-stream
        } finally {
            try { socket.close() } catch (_: IOException) {}
        }
    }

    private fun handleSession(
        method: String,
        headers: Map<String, String>,
        input: BufferedInputStream,
        output: OutputStream
    ) {
        if (method != "POST") {
            sendSimple(output, 405, "Method Not Allowed", "text/plain", "POST only\n", headOnly = false)
            return
        }
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 8192) ?: 0
        val bodyBytes = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = input.read(bodyBytes, read, contentLength - read)
            if (n < 0) break
            read += n
        }
        val bodyText = String(bodyBytes, 0, read, Charsets.UTF_8)
        // Local server accepts dummy Turnstile token (or empty in offline local mode)
        if (bodyText.isNotEmpty() && !bodyText.contains(dummyToken) && bodyText.contains("token")) {
            // Allow local session token seamlessly on loopback
        }
        val exp = (System.currentTimeMillis() / 1000L) + cookieTtlSec
        val payload = base64Url("""{"exp":$exp}""".toByteArray(Charsets.UTF_8))
        val sig = base64Url(hmacSha256(payload))
        val cookie = "wd=$payload.$sig; Path=/; Max-Age=$cookieTtlSec; HttpOnly; SameSite=Strict"

        sendSimple(
            output = output,
            status = 200,
            reason = "OK",
            contentType = "application/json",
            body = """{"ok":true}""",
            headOnly = false,
            extraHeaders = mapOf("Set-Cookie" to cookie, "X-Wasmdroid" to "1")
        )
    }

    private fun handleBucketFile(
        method: String,
        pathname: String,
        headers: Map<String, String>,
        output: OutputStream
    ) {
        if (method != "GET" && method != "HEAD") {
            sendSimple(output, 405, "Method Not Allowed", "text/plain", "GET or HEAD only\n", headOnly = false)
            return
        }

        // /lineage/**.json served from static site first if present
        if (pathname.startsWith("/lineage/") && pathname.endsWith(".json")) {
            val siteCopy = resolveStaticFile(pathname)
            if (siteCopy != null && siteCopy.isFile) {
                streamWholeFile(siteCopy, "application/json", method == "HEAD", output, extraHeaders = emptyMap())
                return
            }
        }

        val targetFile = resolveBucketFile(pathname)
        if (targetFile == null || !targetFile.isFile) {
            sendSimple(output, 404, "Not Found", "text/plain", "not found\n", headOnly = method == "HEAD")
            return
        }

        val size = targetFile.length()
        val contentType = if (pathname.endsWith(".json")) "application/json" else "application/octet-stream"
        val etag = "\"${size.toString(16)}-${targetFile.lastModified().toString(16)}\""
        val rangeHeader = headers["range"]

        if (method == "HEAD" || rangeHeader.isNullOrBlank()) {
            streamWholeFile(
                file = targetFile,
                contentType = contentType,
                headOnly = method == "HEAD",
                output = output,
                extraHeaders = mapOf(
                    "Accept-Ranges" to "bytes",
                    "ETag" to etag,
                    "X-Wasmdroid" to "1",
                    "Cache-Control" to "no-cache"
                )
            )
            return
        }

        val parsed = parseRange(rangeHeader, size)
        if (parsed == null) {
            // Unsatisfiable range -> 416
            sendSimple(
                output = output,
                status = 416,
                reason = "Range Not Satisfiable",
                contentType = "text/plain",
                body = "range not satisfiable\n",
                headOnly = false,
                extraHeaders = mapOf("Content-Range" to "bytes */$size", "ETag" to etag, "X-Wasmdroid" to "1")
            )
            return
        }

        val (start, end) = parsed
        val length = end - start + 1
        val headerText = buildString {
            append("HTTP/1.1 206 Partial Content\r\n")
            appendIsolationHeaders()
            append("X-Wasmdroid: 1\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("ETag: $etag\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Range: bytes $start-$end/$size\r\n")
            append("Content-Length: $length\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headerText.toByteArray(Charsets.US_ASCII))

        // Low-RAM 64 KB chunked streaming via RandomAccessFile
        RandomAccessFile(targetFile, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(65536)
            var remaining = length
            while (remaining > 0) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val n = raf.read(buf, 0, toRead)
                if (n <= 0) break
                output.write(buf, 0, n)
                remaining -= n
            }
        }
        output.flush()
    }

    private fun handleStaticFile(method: String, pathname: String, output: OutputStream) {
        if (method != "GET" && method != "HEAD") {
            sendSimple(output, 405, "Method Not Allowed", "text/plain", "GET or HEAD only\n", headOnly = false)
            return
        }
        val file = resolveStaticFile(pathname)
        if (file == null || !file.isFile) {
            sendSimple(output, 404, "Not Found", "text/plain", "not found\n", headOnly = method == "HEAD")
            return
        }
        val mime = mimeTypeFor(file.name)
        val etag = "\"${file.length().toString(16)}-${file.lastModified().toString(16)}\""
        streamWholeFile(
            file = file,
            contentType = mime,
            headOnly = method == "HEAD",
            output = output,
            extraHeaders = mapOf(
                "ETag" to etag,
                "Cache-Control" to "public, max-age=0, must-revalidate"
            )
        )
    }

    private fun resolveStaticFile(pathname: String): File? {
        val siteDir = File(dataDir, "site").canonicalFile
        if (!siteDir.exists()) return null
        val decoded = try {
            URLDecoder.decode(pathname, "UTF-8")
        } catch (_: Throwable) {
            return null
        }
        var target = File(siteDir, decoded.removePrefix("/")).canonicalFile
        if (target.path != siteDir.path && !target.path.startsWith(siteDir.path + File.separator)) {
            return null
        }
        if (target.isDirectory) {
            target = File(target, "index.html")
        }
        return if (target.isFile) target else null
    }

    private fun resolveBucketFile(pathname: String): File? {
        if (imagePathRegex.matches(pathname)) {
            return File(dataDir, ReleaseCatalog.imageAsset.name)
        }
        if (!pathname.startsWith("/lineage/")) return null
        val key = pathname.removePrefix("/")
        val asset = ReleaseCatalog.findByKey(key) ?: return null
        return File(dataDir, asset.name)
    }

    private fun streamWholeFile(
        file: File,
        contentType: String,
        headOnly: Boolean,
        output: OutputStream,
        extraHeaders: Map<String, String>
    ) {
        val size = file.length()
        val headerText = buildString {
            append("HTTP/1.1 200 OK\r\n")
            appendIsolationHeaders()
            for ((k, v) in extraHeaders) {
                append("$k: $v\r\n")
            }
            append("Content-Type: $contentType\r\n")
            append("Content-Length: $size\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headerText.toByteArray(Charsets.US_ASCII))
        if (!headOnly) {
            file.inputStream().use { input ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
            }
        }
        output.flush()
    }

    private fun parseRange(value: String, totalSize: Long): Pair<Long, Long>? {
        val match = Regex("^bytes=(\\d*)-(\\d*)$").matchEntire(value.trim()) ?: return null
        val startStr = match.groupValues[1]
        val endStr = match.groupValues[2]
        if (startStr.isEmpty() && endStr.isEmpty()) return null

        return if (startStr.isEmpty()) {
            val suffix = endStr.toLongOrNull() ?: return null
            if (suffix <= 0 || totalSize <= 0) return null
            val start = (totalSize - suffix).coerceAtLeast(0L)
            start to (totalSize - 1L)
        } else {
            val start = startStr.toLongOrNull() ?: return null
            if (start >= totalSize) return null
            val end = if (endStr.isEmpty()) {
                totalSize - 1L
            } else {
                val parsedEnd = endStr.toLongOrNull() ?: return null
                if (parsedEnd < start) return null
                minOf(parsedEnd, totalSize - 1L)
            }
            start to end
        }
    }

    private fun sendSimple(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: String,
        headOnly: Boolean,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            appendIsolationHeaders()
            for ((k, v) in extraHeaders) {
                append("$k: $v\r\n")
            }
            append("Cache-Control: no-store\r\n")
            append("Content-Type: $contentType; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (!headOnly) output.write(bytes)
        output.flush()
    }

    private fun StringBuilder.appendIsolationHeaders() {
        append("Cross-Origin-Opener-Policy: same-origin\r\n")
        append("Cross-Origin-Embedder-Policy: require-corp\r\n")
        append("Cross-Origin-Resource-Policy: same-origin\r\n")
    }

    private fun hmacSha256(data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(cookieKey.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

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

    private fun mimeTypeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html; charset=utf-8"
        "js", "mjs" -> "text/javascript; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "json", "map" -> "application/json"
        "wasm" -> "application/wasm"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "ico" -> "image/x-icon"
        "txt" -> "text/plain; charset=utf-8"
        "webmanifest" -> "application/manifest+json"
        "woff2" -> "font/woff2"
        "md" -> "text/markdown; charset=utf-8"
        else -> "application/octet-stream"
    }
}
