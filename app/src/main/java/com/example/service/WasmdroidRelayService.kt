package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.LocalWasmdroidServer
import com.example.core.WispProtocol
import com.example.core.WispRelayServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RelayLogEntry(
    val timestamp: String,
    val message: String,
    val isRefused: Boolean
)

data class RuntimeEngineState(
    val privateRelayRunning: Boolean = false,
    val localServerRunning: Boolean = false,
    val privateRelayPort: Int = 6001,
    val localServerPort: Int = 8497,
    val activeTcpStreams: Int = 0,
    val activeUdpStreams: Int = 0,
    val totalConnections: Long = 0L,
    val refusedConnections: Long = 0L,
    val bytesRx: Long = 0L,
    val bytesTx: Long = 0L,
    val lastError: String? = null,
    val logs: List<RelayLogEntry> = emptyList()
)

object WasmdroidRuntime : WispProtocol.Listener {

    private const val MAX_LOG_LINES = 180
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(RuntimeEngineState())
    val state: StateFlow<RuntimeEngineState> = _state.asStateFlow()

    @Volatile
    var wispConfig: WispProtocol.Config = WispProtocol.Config()

    private var privateRelay: WispRelayServer? = null
    private var localServer: LocalWasmdroidServer? = null

    @Synchronized
    fun startPrivateRelay(port: Int, localPort: Int): Result<Unit> {
        return try {
            privateRelay?.stop()
            val origins = setOf(
                "https://wasmdroid.dev",
                "http://127.0.0.1:$localPort",
                "http://localhost:$localPort"
            )
            val relay = WispRelayServer(
                port = port,
                allowedOrigins = origins,
                configProvider = { wispConfig },
                listener = this
            )
            relay.start()
            privateRelay = relay
            _state.update {
                it.copy(
                    privateRelayRunning = true,
                    privateRelayPort = port,
                    lastError = null
                )
            }
            Result.success(Unit)
        } catch (t: Throwable) {
            _state.update { it.copy(privateRelayRunning = false, lastError = t.message) }
            onLog("ERROR starting relay on :$port — ${t.message}", isRefused = true)
            Result.failure(t)
        }
    }

    @Synchronized
    fun stopPrivateRelay() {
        privateRelay?.stop()
        privateRelay = null
        _state.update {
            it.copy(
                privateRelayRunning = false,
                activeTcpStreams = 0,
                activeUdpStreams = 0
            )
        }
    }

    @Synchronized
    fun startLocalServer(port: Int, dataDir: File): Result<Unit> {
        return try {
            localServer?.stop()
            val server = LocalWasmdroidServer(
                port = port,
                dataDir = dataDir,
                configProvider = { wispConfig },
                listener = this
            )
            server.start()
            localServer = server
            _state.update {
                it.copy(
                    localServerRunning = true,
                    localServerPort = port,
                    lastError = null
                )
            }
            Result.success(Unit)
        } catch (t: Throwable) {
            _state.update { it.copy(localServerRunning = false, lastError = t.message) }
            onLog("ERROR starting local server on :$port — ${t.message}", isRefused = true)
            Result.failure(t)
        }
    }

    @Synchronized
    fun stopLocalServer() {
        localServer?.stop()
        localServer = null
        _state.update { it.copy(localServerRunning = false) }
    }

    @Synchronized
    fun stopAll() {
        stopPrivateRelay()
        stopLocalServer()
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    override fun onLog(message: String, isRefused: Boolean) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        val entry = RelayLogEntry(ts, message, isRefused)
        _state.update { current ->
            val updated = (current.logs + entry).takeLast(MAX_LOG_LINES)
            current.copy(logs = updated)
        }
    }

    override fun onStreamDelta(tcpDelta: Int, udpDelta: Int) {
        _state.update { current ->
            current.copy(
                activeTcpStreams = (current.activeTcpStreams + tcpDelta).coerceAtLeast(0),
                activeUdpStreams = (current.activeUdpStreams + udpDelta).coerceAtLeast(0)
            )
        }
    }

    override fun onBytesTransferred(rxBytes: Long, txBytes: Long) {
        _state.update { current ->
            current.copy(
                bytesRx = current.bytesRx + rxBytes,
                bytesTx = current.bytesTx + txBytes
            )
        }
    }

    override fun onConnectionOpened() {
        _state.update { it.copy(totalConnections = it.totalConnections + 1) }
    }

    override fun onConnectionRefused() {
        _state.update { it.copy(refusedConnections = it.refusedConnections + 1) }
    }
}

class WasmdroidRelayService : Service() {

    companion object {
        private const val CHANNEL_ID = "wasmdroid_engine_channel"
        private const val NOTIF_ID = 4201

        const val ACTION_START_RELAY = "com.example.action.START_RELAY"
        const val ACTION_STOP_RELAY = "com.example.action.STOP_RELAY"
        const val ACTION_START_LOCAL = "com.example.action.START_LOCAL"
        const val ACTION_STOP_LOCAL = "com.example.action.STOP_LOCAL"
        const val ACTION_STOP_ALL = "com.example.action.STOP_ALL"

        const val EXTRA_RELAY_PORT = "relay_port"
        const val EXTRA_LOCAL_PORT = "local_port"

        fun startRelay(context: Context, relayPort: Int, localPort: Int) {
            val intent = Intent(context, WasmdroidRelayService::class.java).apply {
                action = ACTION_START_RELAY
                putExtra(EXTRA_RELAY_PORT, relayPort)
                putExtra(EXTRA_LOCAL_PORT, localPort)
            }
            context.startForegroundService(intent)
        }

        fun stopRelay(context: Context) {
            val intent = Intent(context, WasmdroidRelayService::class.java).apply {
                action = ACTION_STOP_RELAY
            }
            context.startService(intent)
        }

        fun startLocalServer(context: Context, localPort: Int) {
            val intent = Intent(context, WasmdroidRelayService::class.java).apply {
                action = ACTION_START_LOCAL
                putExtra(EXTRA_LOCAL_PORT, localPort)
            }
            context.startForegroundService(intent)
        }

        fun stopLocalServer(context: Context) {
            val intent = Intent(context, WasmdroidRelayService::class.java).apply {
                action = ACTION_STOP_LOCAL
            }
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val relayPort = intent?.getIntExtra(EXTRA_RELAY_PORT, 6001) ?: 6001
        val localPort = intent?.getIntExtra(EXTRA_LOCAL_PORT, 8497) ?: 8497

        when (intent?.action) {
            ACTION_START_RELAY -> {
                promoteToForeground()
                WasmdroidRuntime.startPrivateRelay(relayPort, localPort)
                updateNotification()
            }
            ACTION_STOP_RELAY -> {
                WasmdroidRuntime.stopPrivateRelay()
                checkStopSelf()
            }
            ACTION_START_LOCAL -> {
                promoteToForeground()
                val dataDir = File(filesDir, "local-data")
                WasmdroidRuntime.startLocalServer(localPort, dataDir)
                updateNotification()
            }
            ACTION_STOP_LOCAL -> {
                WasmdroidRuntime.stopLocalServer()
                checkStopSelf()
            }
            ACTION_STOP_ALL -> {
                WasmdroidRuntime.stopAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        WasmdroidRuntime.stopAll()
        super.onDestroy()
    }

    private fun checkStopSelf() {
        val s = WasmdroidRuntime.state.value
        if (!s.privateRelayRunning && !s.localServerRunning) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            updateNotification()
        }
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val s = WasmdroidRuntime.state.value
        val parts = mutableListOf<String>()
        if (s.privateRelayRunning) parts.add("Wisp :${s.privateRelayPort}")
        if (s.localServerRunning) parts.add("Host :${s.localServerPort}")
        val statusText = if (parts.isEmpty()) "Starting engine…" else parts.joinToString(" · ")

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WasmdroidRelayService::class.java).apply { action = ACTION_STOP_ALL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }
}
