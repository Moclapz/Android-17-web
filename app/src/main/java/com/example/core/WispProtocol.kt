package com.example.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Complete RFC 6455 WebSocket + Wisp v1 Multiplexed TCP/UDP Session Handler.
 * Ported faithfully from relay/wisp.go and local/wisp.mjs, with low-RAM buffer
 * sizing optimized for 4 GB Android devices (MediaTek Helio G81 / Mali-G52 MC2).
 */
object WispProtocol {

    private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private const val MAX_MESSAGE = 1 shl 20 // 1 MiB

    // Wisp v1 Packet Types
    const val PKT_CONNECT: Byte = 0x01
    const val PKT_DATA: Byte = 0x02
    const val PKT_CONTINUE: Byte = 0x03
    const val PKT_CLOSE: Byte = 0x04

    // Stream Types
    const val STREAM_TCP: Byte = 0x01
    const val STREAM_UDP: Byte = 0x02

    // Close Reasons
    const val CLOSE_NORMAL: Byte = 0x02
    const val CLOSE_NETWORK: Byte = 0x03
    const val CLOSE_INVALID: Byte = 0x41
    const val CLOSE_UNREACHABLE: Byte = 0x42
    const val CLOSE_TIMEOUT: Byte = 0x43
    const val CLOSE_REFUSED: Byte = 0x44
    const val CLOSE_BLOCKED: Byte = 0x48

    data class Config(
        val allowUdp: Boolean = true,
        val creditWindow: Int = 64,        // 64 in Low-RAM Eco Mode, 128 in Standard
        val readBufferBytes: Int = 32768,  // 32 KB in Low-RAM Eco Mode, 64 KB in Standard
        val dialTimeoutMs: Int = 20_000,
        val maxConcurrentIo: Int = 4       // Capped for Helio G81 2xA75+6xA55 big.LITTLE
    )

    interface Listener {
        fun onLog(message: String, isRefused: Boolean = false)
        fun onStreamDelta(tcpDelta: Int, udpDelta: Int)
        fun onBytesTransferred(rxBytes: Long, txBytes: Long)
        fun onConnectionOpened()
        fun onConnectionRefused()
    }

    fun computeWebSocketAccept(secWebSocketKey: String): String {
        val sha1 = MessageDigest.getInstance("SHA-1")
        val digest = sha1.digest((secWebSocketKey.trim() + WS_GUID).toByteArray(Charsets.US_ASCII))
        return Base64.getEncoder().encodeToString(digest)
    }

    fun buildPacket(type: Byte, streamId: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(5 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(type)
        buf.putInt(streamId)
        buf.put(payload)
        return buf.array()
    }

    fun buildContinuePacket(streamId: Int, remainingCredit: Int): ByteArray {
        val payload = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(remainingCredit.coerceAtLeast(0))
            .array()
        return buildPacket(PKT_CONTINUE, streamId, payload)
    }

    fun serveWebSocketSession(
        clientSocket: Socket,
        inputStream: BufferedInputStream,
        outputStream: OutputStream,
        secWebSocketKey: String,
        config: Config,
        listener: Listener
    ) {
        val acceptKey = computeWebSocketAccept(secWebSocketKey)
        val handshake = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $acceptKey\r\n\r\n"
        outputStream.write(handshake.toByteArray(Charsets.US_ASCII))
        outputStream.flush()
        clientSocket.tcpNoDelay = true

        val wsWriteLock = Any()
        val closed = AtomicBoolean(false)

        fun sendFrame(opcode: Int, payload: ByteArray): Boolean {
            if (closed.get()) return false
            return try {
                synchronized(wsWriteLock) {
                    if (closed.get()) return false
                    val len = payload.size
                    val header = when {
                        len < 126 -> byteArrayOf((0x80 or opcode).toByte(), len.toByte())
                        len < 65536 -> byteArrayOf(
                            (0x80 or opcode).toByte(),
                            126.toByte(),
                            ((len shr 8) and 0xFF).toByte(),
                            (len and 0xFF).toByte()
                        )
                        else -> {
                            val b = ByteBuffer.allocate(10)
                            b.put((0x80 or opcode).toByte())
                            b.put(127.toByte())
                            b.putLong(len.toLong())
                            b.array()
                        }
                    }
                    outputStream.write(header)
                    if (len > 0) outputStream.write(payload)
                    outputStream.flush()
                }
                true
            } catch (_: IOException) {
                closed.set(true)
                false
            }
        }

        fun sendBinary(payload: ByteArray): Boolean = sendFrame(0x02, payload)

        fun closeWs(code: Int = 1000) {
            if (closed.compareAndSet(false, true)) {
                val body = byteArrayOf(((code shr 8) and 0xFF).toByte(), (code and 0xFF).toByte())
                try {
                    synchronized(wsWriteLock) {
                        outputStream.write(byteArrayOf(0x88.toByte(), 2))
                        outputStream.write(body)
                        outputStream.flush()
                    }
                } catch (_: IOException) {
                }
                try {
                    clientSocket.close()
                } catch (_: IOException) {
                }
            }
        }

        val ioDispatcher = Dispatchers.IO.limitedParallelism(config.maxConcurrentIo.coerceIn(2, 8))
        val sessionScope = CoroutineScope(SupervisorJob() + ioDispatcher)
        val streams = ConcurrentHashMap<Int, ActiveStream>()

        // Wisp v1 server opens with CONTINUE on stream 0 advertising credit window
        if (!sendBinary(buildContinuePacket(0, config.creditWindow))) {
            closeWs(1011)
            sessionScope.cancel()
            return
        }

        try {
            val fragments = mutableListOf<ByteArray>()
            var fragmentTotal = 0
            var fragmentOpcode = 0

            while (!closed.get()) {
                val b0 = inputStream.read()
                if (b0 < 0) break
                val b1 = inputStream.read()
                if (b1 < 0) break

                val fin = (b0 and 0x80) != 0
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var len = (b1 and 0x7F).toLong()

                if (len == 126L) {
                    val hi = inputStream.read()
                    val lo = inputStream.read()
                    if (hi < 0 || lo < 0) break
                    len = ((hi shl 8) or lo).toLong()
                } else if (len == 127L) {
                    val lenBytes = readExact(inputStream, 8) ?: break
                    len = ByteBuffer.wrap(lenBytes).long
                }

                // RFC 6455: Client-to-server frames MUST be masked
                if (!masked) {
                    closeWs(1002)
                    break
                }
                if (len < 0 || len > MAX_MESSAGE) {
                    closeWs(1009)
                    break
                }

                val mask = readExact(inputStream, 4) ?: break
                val payload = if (len > 0) readExact(inputStream, len.toInt()) ?: break else ByteArray(0)
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                }

                when (opcode) {
                    0x08 -> { // Close
                        closeWs(1000)
                        break
                    }
                    0x09 -> { // Ping -> Pong
                        sendFrame(0x0A, payload)
                        continue
                    }
                    0x0A -> continue // Pong
                }

                if (opcode != 0x00) {
                    fragments.clear()
                    fragmentTotal = 0
                    fragmentOpcode = opcode
                }
                fragments.add(payload)
                fragmentTotal += payload.size
                if (fragmentTotal > MAX_MESSAGE) {
                    closeWs(1009)
                    break
                }
                if (!fin) continue

                val message = if (fragments.size == 1) {
                    fragments[0]
                } else {
                    val merged = ByteArray(fragmentTotal)
                    var pos = 0
                    for (part in fragments) {
                        System.arraycopy(part, 0, merged, pos, part.size)
                        pos += part.size
                    }
                    merged
                }
                fragments.clear()
                fragmentTotal = 0

                if (fragmentOpcode == 0x02 && message.size >= 5) {
                    handleWispPacket(
                        message = message,
                        streams = streams,
                        scope = sessionScope,
                        config = config,
                        listener = listener,
                        sendBinary = ::sendBinary
                    )
                }
            }
        } catch (_: IOException) {
            // Normal socket close
        } finally {
            closed.set(true)
            val all = streams.values.toList()
            streams.clear()
            for (st in all) {
                st.end(0, tellClient = false)
            }
            sessionScope.cancel()
            try {
                clientSocket.close()
            } catch (_: IOException) {
            }
        }
    }

    private fun handleWispPacket(
        message: ByteArray,
        streams: ConcurrentHashMap<Int, ActiveStream>,
        scope: CoroutineScope,
        config: Config,
        listener: Listener,
        sendBinary: (ByteArray) -> Boolean
    ) {
        val bb = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN)
        val type = bb.get()
        val streamId = bb.int

        when (type) {
            PKT_CONNECT -> {
                if (message.size < 9 || streamId == 0) {
                    sendBinary(buildPacket(PKT_CLOSE, streamId, byteArrayOf(CLOSE_INVALID)))
                    return
                }
                val streamType = message[5]
                val port = ((message[6].toInt() and 0xFF) or ((message[7].toInt() and 0xFF) shl 8))
                val host = String(message, 8, message.size - 8, Charsets.UTF_8)
                val targetLabel = if (host.contains(':')) "[$host]:$port" else "$host:$port"

                val isUdp = streamType == STREAM_UDP
                if ((streamType != STREAM_TCP && streamType != STREAM_UDP) || port == 0 || host.isBlank() || host.length > 255) {
                    listener.onConnectionRefused()
                    listener.onLog("REFUSED $targetLabel: invalid stream", isRefused = true)
                    sendBinary(buildPacket(PKT_CLOSE, streamId, byteArrayOf(CLOSE_INVALID)))
                    return
                }
                if (isUdp && !config.allowUdp) {
                    listener.onConnectionRefused()
                    listener.onLog("REFUSED $targetLabel: UDP disabled in settings", isRefused = true)
                    sendBinary(buildPacket(PKT_CLOSE, streamId, byteArrayOf(CLOSE_INVALID)))
                    return
                }

                val stream = ActiveStream(
                    id = streamId,
                    isUdp = isUdp,
                    host = host,
                    port = port,
                    targetLabel = targetLabel,
                    config = config,
                    streams = streams,
                    listener = listener,
                    sendBinary = sendBinary
                )
                streams.put(streamId, stream)?.end(0, tellClient = false)
                stream.start(scope)
            }

            PKT_DATA -> {
                val stream = streams[streamId] ?: return
                val payload = message.copyOfRange(5, message.size)
                listener.onBytesTransferred(rxBytes = 0, txBytes = payload.size.toLong())
                stream.enqueueOutbound(payload)
            }

            PKT_CLOSE -> {
                streams[streamId]?.end(0, tellClient = false)
            }
        }
    }

    private class ActiveStream(
        val id: Int,
        val isUdp: Boolean,
        val host: String,
        val port: Int,
        val targetLabel: String,
        val config: Config,
        val streams: ConcurrentHashMap<Int, ActiveStream>,
        val listener: Listener,
        val sendBinary: (ByteArray) -> Boolean
    ) {
        private val outbound = Channel<ByteArray>(capacity = config.creditWindow)
        private val ended = AtomicBoolean(false)
        private val countedActive = AtomicBoolean(false)
        private var tcpSocket: Socket? = null
        private var udpSocket: DatagramSocket? = null
        private var writerJob: Job? = null
        private var readerJob: Job? = null

        fun enqueueOutbound(data: ByteArray) {
            if (ended.get()) return
            if (isUdp) {
                // UDP drops when queue is full, like a NAT
                outbound.trySend(data)
            } else {
                outbound.trySend(data)
            }
        }

        fun start(scope: CoroutineScope) {
            readerJob = scope.launch {
                val resolved = try {
                    NetworkPolicy.resolvePublicAddress(host)
                } catch (_: UnknownHostException) {
                    listener.onLog("$targetLabel: DNS unreachable", isRefused = true)
                    end(CLOSE_UNREACHABLE, tellClient = true)
                    return@launch
                } catch (t: Throwable) {
                    listener.onLog("$targetLabel: ${t.message ?: "lookup failed"}", isRefused = true)
                    end(CLOSE_NETWORK, tellClient = true)
                    return@launch
                }

                if (resolved == null) {
                    listener.onConnectionRefused()
                    listener.onLog("REFUSED $targetLabel: private/non-public IP blocked", isRefused = true)
                    end(CLOSE_BLOCKED, tellClient = true)
                    return@launch
                }

                if (isUdp) {
                    runUdp(scope, resolved)
                } else {
                    runTcp(scope, resolved)
                }
            }
        }

        private fun runTcp(scope: CoroutineScope, resolved: java.net.InetAddress) {
            val sock = Socket()
            try {
                sock.tcpNoDelay = true
                sock.connect(InetSocketAddress(resolved, port), config.dialTimeoutMs)
            } catch (e: SocketTimeoutException) {
                listener.onLog("$targetLabel: timeout")
                end(CLOSE_TIMEOUT, tellClient = true)
                return
            } catch (e: IOException) {
                val reason = if (e.message?.contains("refused", ignoreCase = true) == true) CLOSE_REFUSED else CLOSE_UNREACHABLE
                listener.onLog("$targetLabel: ${e.message ?: "connect failed"}")
                end(reason, tellClient = true)
                return
            }

            if (ended.get()) {
                try { sock.close() } catch (_: IOException) {}
                return
            }
            tcpSocket = sock
            if (countedActive.compareAndSet(false, true)) {
                listener.onStreamDelta(tcpDelta = 1, udpDelta = 0)
            }
            listener.onConnectionOpened()
            listener.onLog("TCP $targetLabel (${resolved.hostAddress})")

            val out = sock.getOutputStream()
            val continueStep = (config.creditWindow / 4).coerceAtLeast(16)

            writerJob = scope.launch {
                var sentCount = 0
                try {
                    for (chunk in outbound) {
                        if (ended.get()) break
                        out.write(chunk)
                        out.flush()
                        sentCount++
                        if (sentCount % continueStep == 0) {
                            if (!sendBinary(buildContinuePacket(id, config.creditWindow))) {
                                end(0, tellClient = false)
                                break
                            }
                        }
                    }
                } catch (_: IOException) {
                    end(CLOSE_NETWORK, tellClient = true)
                }
            }

            try {
                val input = sock.getInputStream()
                val buf = ByteArray(config.readBufferBytes)
                while (!ended.get() && scope.isActive) {
                    val n = input.read(buf)
                    if (n < 0) {
                        end(CLOSE_NORMAL, tellClient = true)
                        return
                    }
                    if (n > 0) {
                        listener.onBytesTransferred(rxBytes = n.toLong(), txBytes = 0)
                        val pkt = buildPacket(PKT_DATA, id, buf.copyOfRange(0, n))
                        if (!sendBinary(pkt)) {
                            end(0, tellClient = false)
                            return
                        }
                    }
                }
            } catch (_: IOException) {
                if (!ended.get()) end(CLOSE_NETWORK, tellClient = true)
            }
        }

        private fun runUdp(scope: CoroutineScope, resolved: java.net.InetAddress) {
            val ds = try {
                DatagramSocket().apply {
                    connect(InetSocketAddress(resolved, port))
                }
            } catch (e: IOException) {
                listener.onLog("UDP $targetLabel: ${e.message ?: "bind failed"}")
                end(CLOSE_UNREACHABLE, tellClient = true)
                return
            }

            if (ended.get()) {
                ds.close()
                return
            }
            udpSocket = ds
            if (countedActive.compareAndSet(false, true)) {
                listener.onStreamDelta(tcpDelta = 0, udpDelta = 1)
            }
            listener.onConnectionOpened()
            listener.onLog("UDP $targetLabel (${resolved.hostAddress})")

            writerJob = scope.launch {
                try {
                    for (chunk in outbound) {
                        if (ended.get()) break
                        try {
                            ds.send(DatagramPacket(chunk, chunk.size))
                        } catch (_: IOException) {
                            // Lost UDP datagram is non-fatal unless socket closed
                        }
                    }
                } catch (_: Throwable) {
                }
            }

            try {
                val buf = ByteArray(65535)
                val packet = DatagramPacket(buf, buf.size)
                while (!ended.get() && scope.isActive) {
                    ds.receive(packet)
                    if (packet.length > 0) {
                        listener.onBytesTransferred(rxBytes = packet.length.toLong(), txBytes = 0)
                        val data = buf.copyOfRange(0, packet.length)
                        if (!sendBinary(buildPacket(PKT_DATA, id, data))) {
                            end(0, tellClient = false)
                            return
                        }
                    }
                }
            } catch (_: IOException) {
                if (!ended.get()) end(CLOSE_NETWORK, tellClient = true)
            }
        }

        fun end(reason: Byte, tellClient: Boolean) {
            if (!ended.compareAndSet(false, true)) return
            outbound.close()
            try { tcpSocket?.close() } catch (_: IOException) {}
            try { udpSocket?.close() } catch (_: Throwable) {}
            writerJob?.cancel()
            streams.remove(id, this)
            if (countedActive.compareAndSet(true, false)) {
                listener.onStreamDelta(
                    tcpDelta = if (isUdp) 0 else -1,
                    udpDelta = if (isUdp) -1 else 0
                )
            }
            if (tellClient) {
                sendBinary(buildPacket(PKT_CLOSE, id, byteArrayOf(reason)))
            }
        }
    }

    private fun readExact(input: InputStream, count: Int): ByteArray? {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(out, offset, count - offset)
            if (n < 0) return null
            offset += n
        }
        return out
    }
}
