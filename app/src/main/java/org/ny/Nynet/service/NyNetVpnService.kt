package org.ny.Nynet.service

import android.app.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.ny.Nynet.MainActivity
import org.ny.Nynet.R
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.*
import org.ny.Nynet.xray.Libv2rayBridge
import org.ny.Nynet.xray.XrayConfigBuilder

class NyNetVpnService : VpnService() {
    companion object {
        const val ACTION_START = "org.ny.Nynet.START_VPN"
        const val ACTION_STOP = "org.ny.Nynet.STOP_VPN"
        const val ACTION_SWITCH_NEXT = "org.ny.Nynet.SWITCH_NEXT_VPN"
        const val ACTION_REFRESH_NOTIF = "org.ny.Nynet.REFRESH_NOTIF"
        const val CHANNEL_ID = "nynet_vpn_live_v2"
        private const val NOTIFICATION_ID = 1001
        private val _stats = MutableStateFlow(VpnRuntimeStats())
        val stats: StateFlow<VpnRuntimeStats> = _stats.asStateFlow()

        fun start(c: Context) {
            val i = Intent(c, NyNetVpnService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i) else c.startService(i)
        }
        fun stop(c: Context) {
            c.startService(Intent(c, NyNetVpnService::class.java).apply { action = ACTION_STOP })
        }
        fun switchNext(c: Context) {
            val i = Intent(c, NyNetVpnService::class.java).apply { action = ACTION_SWITCH_NEXT }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i) else c.startService(i)
        }
        fun refreshNotification(c: Context) {
            if (_stats.value.state == ConnectionState.DISCONNECTED) return
            try {
                c.startService(Intent(c, NyNetVpnService::class.java).apply { action = ACTION_REFRESH_NOTIF })
            } catch (_: Throwable) {}
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunPfd: ParcelFileDescriptor? = null
    private var monitorJob: Job? = null
    private lateinit var repo: NyNetRepository
    private lateinit var bridge: Libv2rayBridge
    @Volatile private var activeServerName: String = "NyNet"
    @Volatile private var activeProtocolLabel: String = "VPN"
    @Volatile private var activePingMs: Int? = null
    @Volatile private var lastUpBps: Long = 0L
    @Volatile private var lastDownBps: Long = 0L
    @Volatile private var lastSessionUp: Long = 0L
    @Volatile private var lastSessionDown: Long = 0L
    @Volatile private var lastDurationSec: Long = 0L

    override fun onCreate() {
        super.onCreate()
        repo = NyNetRepository(applicationContext)
        bridge = Libv2rayBridge(applicationContext)
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "NyNet Live VPN", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel()
            ACTION_SWITCH_NEXT -> {
                repo.selectNextConfig()
                startTunnel()
            }
            ACTION_REFRESH_NOTIF -> {
                val st = _stats.value.state
                if (st != ConnectionState.DISCONNECTED) {
                    getSystemService(NotificationManager::class.java).notify(
                        NOTIFICATION_ID,
                        buildNotif(st, shouldFloat = repo.isDynamicIslandEnabled())
                    )
                }
            }
            ACTION_START -> startTunnel()
        }
        return START_STICKY
    }

    private fun startTunnel() {
        val cfg = repo.getSelectedConfig() ?: run {
            _stats.value = VpnRuntimeStats(state = ConnectionState.DISCONNECTED, statusMessage = "No config selected")
            stopSelf(); return
        }
        monitorJob?.cancel()
        runCatching { bridge.stopCore() }
        runCatching { tunPfd?.close() }
        tunPfd = null

        activeServerName = cfg.name
        activeProtocolLabel = cfg.protocol.label
        activePingMs = cfg.pingMs
        lastUpBps = 0L; lastDownBps = 0L; lastSessionUp = 0L; lastSessionDown = 0L; lastDurationSec = 0L

        val lan = repo.lanShareEnabled.value; val httpPort = repo.httpProxyPort.value; val socksPort = repo.socksProxyPort.value
        _stats.value = VpnRuntimeStats(ConnectionState.CONNECTING, cfg.id, coreLoaded = bridge.isCoreAvailable(), lanShareActive = lan, httpProxyPort = httpPort, statusMessage = "Connecting to ${cfg.name}...")
        val notif = buildNotif(ConnectionState.CONNECTING, shouldFloat = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIFICATION_ID, notif)

        scope.launch {
            runCatching {
                val builder = Builder().setSession("NyNet").setMtu(1500).addAddress("10.0.0.2", 30).addRoute("0.0.0.0", 0).addDnsServer(repo.dnsServer.value)
                val selected = repo.selectedAppPackages.value.filter { it != packageName }
                when (repo.appRoutingMode.value) {
                    AppRoutingMode.ONLY_SELECTED -> if (selected.isNotEmpty()) selected.forEach { runCatching { builder.addAllowedApplication(it) } } else runCatching { builder.addDisallowedApplication(packageName) }
                    AppRoutingMode.BYPASS_SELECTED -> { runCatching { builder.addDisallowedApplication(packageName) }; selected.forEach { runCatching { builder.addDisallowedApplication(it) } } }
                    AppRoutingMode.ALL_APPS -> runCatching { builder.addDisallowedApplication(packageName) }
                }
                val pfd = builder.establish() ?: error("VPN permission denied")
                tunPfd = pfd
                val json = XrayConfigBuilder.build(cfg, repo.routingMode.value, repo.dnsServer.value, socksPort, httpPort, lan, repo.allowInsecure.value, repo.enableMux.value, repo.enableFragment.value)
                val coreOk = bridge.isCoreAvailable()
                if (coreOk) bridge.startCore(json, pfd.fd, socksPort).getOrThrow()
                val msg = when {
                    coreOk && lan -> "Xray Active • LAN :$httpPort"
                    coreOk -> "Xray-core Active"
                    else -> "Core missing"
                }
                _stats.value = VpnRuntimeStats(ConnectionState.CONNECTED, cfg.id, coreLoaded = coreOk, lanShareActive = lan, httpProxyPort = httpPort, statusMessage = msg)
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotif(ConnectionState.CONNECTED, shouldFloat = true))
                runCatching { TileService.requestListeningState(applicationContext, ComponentName(applicationContext, NyNetTileService::class.java)) }
                startTrafficLoop(cfg.id, coreOk)
            }.onFailure {
                _stats.value = VpnRuntimeStats(ConnectionState.DISCONNECTED, statusMessage = "Error: ${it.message}")
                stopTunnel()
            }
        }
    }

    private fun startTrafficLoop(configId: String, coreOk: Boolean) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val uid = Process.myUid()
            var pTx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L); var pRx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
            var sUp = 0L; var sDown = 0L; var sec = 0L
            while (isActive) {
                delay(1000); sec++
                val (dUp, dDown) = if (coreOk) {
                    val tp = bridge.getTProxyBytes(); val u = tp?.first ?: 0L; val d = tp?.second ?: 0L
                    if (u > 0L || d > 0L) (u - sUp).coerceAtLeast(0L) to (d - sDown).coerceAtLeast(0L)
                    else {
                        val tx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L); val rx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
                        val pair = (tx - pTx).coerceAtLeast(0L) to (rx - pRx).coerceAtLeast(0L); pTx = tx; pRx = rx; pair
                    }
                } else {
                    val tx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L); val rx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
                    val pair = (tx - pTx).coerceAtLeast(0L) to (rx - pRx).coerceAtLeast(0L); pTx = tx; pRx = rx; pair
                }
                val hadFlow = dUp > 0L || dDown > 0L || lastUpBps > 0L || lastDownBps > 0L
                sUp += dUp; sDown += dDown
                lastUpBps = dUp; lastDownBps = dDown
                lastSessionUp = sUp; lastSessionDown = sDown; lastDurationSec = sec
                repo.addTrafficUsage(configId, dUp, dDown)
                _stats.value = _stats.value.copy(uploadSpeedBps = dUp, downloadSpeedBps = dDown, sessionUploadBytes = sUp, sessionDownloadBytes = sDown, connectedDurationSec = sec)
                if (hadFlow || sec % 2L == 0L) {
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotif(ConnectionState.CONNECTED, shouldFloat = false))
                }
            }
        }
    }

    private fun stopTunnel() {
        monitorJob?.cancel(); runCatching { bridge.stopCore() }; runCatching { tunPfd?.close() }; tunPfd = null
        _stats.value = VpnRuntimeStats(ConnectionState.DISCONNECTED, coreLoaded = bridge.isCoreAvailable(), statusMessage = "Disconnected")
        runCatching { TileService.requestListeningState(applicationContext, ComponentName(applicationContext, NyNetTileService::class.java)) }
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun buildNotif(state: ConnectionState, shouldFloat: Boolean): Notification {
        ensureChannel()
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val islandEnabled = repo.isDynamicIslandEnabled()
        val connecting = state == ConnectionState.CONNECTING
        val body = if (connecting) "Connecting..." else "↓${formatBytes(lastDownBps)}/s  •  ↑${formatBytes(lastUpBps)}/s  •  ${formatDuration(lastDurationSec)}"

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)

        builder
            .setContentTitle(if (connecting) "NyNet • Connecting" else "$activeServerName ($activeProtocolLabel)")
            .setContentText(body)
            .setSmallIcon(R.drawable.ic_qs_shield_on)
            .setColor(Color.parseColor(if (connecting) "#F59E0B" else "#00E5A3"))
            .setOngoing(true)
            .setOnlyAlertOnce(!shouldFloat)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi)

        HyperIslandHelper.applyBuilderEnhancements(
            context = this,
            builder = builder,
            dynamicIslandEnabled = islandEnabled,
            shortText = if (connecting) "..." else "↓${formatBytes(lastDownBps)}",
            statusLabel = "$activeServerName • $body"
        )
        val notif = builder.build()
        HyperIslandHelper.attachHyperOsExtras(
            context = this,
            notification = notif,
            enabled = islandEnabled,
            state = state,
            serverName = activeServerName,
            protocolLabel = activeProtocolLabel,
            pingMs = activePingMs,
            upBps = lastUpBps,
            downBps = lastDownBps,
            sessionUp = lastSessionUp,
            sessionDown = lastSessionDown,
            durationSec = lastDurationSec,
            shouldFloat = shouldFloat
        )
        return notif
    }

    override fun onDestroy() { monitorJob?.cancel(); runCatching { bridge.stopCore() }; runCatching { tunPfd?.close() }; scope.cancel(); super.onDestroy() }
}
