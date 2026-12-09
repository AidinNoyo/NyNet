package org.ny.Nynet.service

import org.ny.Nynet.widget.NyNetWidgetUpdater
import android.service.quicksettings.TileService
import android.content.ComponentName
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.ny.Nynet.MainActivity
import org.ny.Nynet.R
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.*
import org.ny.Nynet.xray.Libv2rayBridge
import org.ny.Nynet.xray.XrayConfigBuilder
import java.util.concurrent.atomic.AtomicInteger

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
            runCatching { c.startService(Intent(c, NyNetVpnService::class.java).apply { action = ACTION_STOP }) }
        }
        fun switchNext(c: Context) {
            val i = Intent(c, NyNetVpnService::class.java).apply { action = ACTION_SWITCH_NEXT }
            runCatching { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i) else c.startService(i) }
        }
        fun refreshNotification(c: Context) {
            if (_stats.value.state == ConnectionState.DISCONNECTED) return
            runCatching { c.startService(Intent(c, NyNetVpnService::class.java).apply { action = ACTION_REFRESH_NOTIF }) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunPfd: ParcelFileDescriptor? = null
    private var monitorJob: Job? = null
    private var startJob: Job? = null
    private var screenOffJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private val generation = AtomicInteger(0)
    private lateinit var repo: NyNetRepository
    private lateinit var bridge: Libv2rayBridge
    @Volatile private var activeConfigId: String? = null
    @Volatile private var activeServerName: String = "NyNet"
    @Volatile private var activeProtocolLabel: String = "VPN"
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
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val ch = NotificationChannel(CHANNEL_ID, "NyNet Live VPN", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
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
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotif(st, shouldFloat = false))
                    NyNetWidgetUpdater.updateTraffic(applicationContext)
                }
            }
            ACTION_START -> startTunnel()
        }
        return START_NOT_STICKY
    }

    private fun enterForeground(notif: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIFICATION_ID, notif)
    }

    private fun clearScreenMonitor() {
        screenOffJob?.cancel()
        screenOffJob = null
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
    }

    private fun setupScreenSaverMonitor(saver: GroupDataSaverConfig?, myGen: Int) {
        clearScreenMonitor()
        if (saver == null || !saver.enabled || !saver.disconnectOnScreenOff) return
        val delayMs = saver.screenOffMinutes.coerceIn(1, 30) * 60_000L
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenOffJob?.cancel()
                        screenOffJob = scope.launch {
                            delay(delayMs)
                            if (myGen == generation.get() && _stats.value.state == ConnectionState.CONNECTED) {
                                stopTunnel("Disconnected (screen-off saver)")
                            }
                        }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        screenOffJob?.cancel()
                        screenOffJob = null
                    }
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        ContextCompat.registerReceiver(this, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = r
    }

    private fun startTunnel() {
        val myGen = generation.incrementAndGet()
        startJob?.cancel(); monitorJob?.cancel()
        clearScreenMonitor()

        val cfg = repo.getSelectedConfig()
        if (cfg == null) {
            enterForeground(buildNotif(ConnectionState.CONNECTING, shouldFloat = false))
            NyNetWidgetUpdater.updateAll(applicationContext)
            stopTunnel("No config selected")
            return
        }
        runCatching { bridge.stopCore() }
        runCatching { tunPfd?.close() }
        tunPfd = null

        val dataSaver = cfg.subscriptionId
            ?.let { sid -> repo.subscriptions.value.firstOrNull { it.id == sid }?.dataSaver }
            ?.takeIf { it.enabled }

        activeConfigId = cfg.id
        activeServerName = cfg.name
        activeProtocolLabel = cfg.protocol.label
        lastUpBps = 0L; lastDownBps = 0L; lastSessionUp = 0L; lastSessionDown = 0L; lastDurationSec = 0L

        val lan = repo.lanShareEnabled.value; val httpPort = repo.httpProxyPort.value; val socksPort = repo.socksProxyPort.value
        _stats.value = VpnRuntimeStats(ConnectionState.CONNECTING, cfg.id, coreLoaded = bridge.isCoreAvailable(), lanShareActive = lan, httpProxyPort = httpPort, statusMessage = "Connecting to ${cfg.name}...")
        enterForeground(buildNotif(ConnectionState.CONNECTING, shouldFloat = false))
        NyNetWidgetUpdater.updateAll(applicationContext)

        startJob = scope.launch {
            runCatching {
                val builder = Builder().setSession("NyNet").setMtu(1500).addAddress("10.0.0.2", 30).addRoute("0.0.0.0", 0).addDnsServer(repo.dnsServer.value)
                val selected = repo.selectedAppPackages.value.filter { it != packageName }
                when (repo.appRoutingMode.value) {
                    AppRoutingMode.ONLY_SELECTED -> if (selected.isNotEmpty()) selected.forEach { runCatching { builder.addAllowedApplication(it) } } else runCatching { builder.addDisallowedApplication(packageName) }
                    AppRoutingMode.BYPASS_SELECTED -> { runCatching { builder.addDisallowedApplication(packageName) }; selected.forEach { runCatching { builder.addDisallowedApplication(it) } } }
                    AppRoutingMode.ALL_APPS -> runCatching { builder.addDisallowedApplication(packageName) }
                }
                val pfd = builder.establish() ?: error("VPN permission denied")
                if (myGen != generation.get()) { runCatching { pfd.close() }; return@launch }
                tunPfd = pfd
                val json = XrayConfigBuilder.build(
                    config = cfg,
                    routingMode = repo.routingMode.value,
                    dnsServer = repo.dnsServer.value,
                    socksPort = socksPort,
                    httpPort = httpPort,
                    lanShareEnabled = lan,
                    allowInsecure = repo.allowInsecure.value,
                    enableMux = repo.enableMux.value,
                    enableFragment = repo.enableFragment.value,
                    dataSaver = dataSaver
                )
                val coreOk = bridge.isCoreAvailable()
                if (coreOk) bridge.startCore(json, pfd.fd, socksPort).getOrThrow()
                if (myGen != generation.get()) return@launch
                repo.markConfigUsed(cfg.id)
                val baseMsg = when {
                    coreOk && lan -> "Xray Active • LAN :$httpPort"
                    coreOk -> "Xray-core Active"
                    else -> "Core missing"
                }
                val msg = if (dataSaver != null && coreOk) "$baseMsg • Saver" else baseMsg
                _stats.value = VpnRuntimeStats(ConnectionState.CONNECTED, cfg.id, coreLoaded = coreOk, lanShareActive = lan, httpProxyPort = httpPort, statusMessage = msg)
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotif(ConnectionState.CONNECTED, shouldFloat = true))
                NyNetWidgetUpdater.updateTraffic(applicationContext)
                runCatching { TileService.requestListeningState(applicationContext, ComponentName(applicationContext, NyNetTileService::class.java)) }
                NyNetWidgetUpdater.updateAll(applicationContext)
                setupScreenSaverMonitor(dataSaver, myGen)
                startTrafficLoop(cfg.id, coreOk, myGen, dataSaver)
            }.onFailure {
                if (it is CancellationException) throw it
                if (myGen == generation.get()) stopTunnel("Error: ${it.message}")
            }
        }
    }

    private fun startTrafficLoop(configId: String, coreOk: Boolean, myGen: Int, dataSaver: GroupDataSaverConfig?) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val uid = Process.myUid()
            var pTx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L); var pRx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
            var sUp = 0L; var sDown = 0L; var sec = 0L; var idleSec = 0L
            val idleLimitSec = if (dataSaver != null && dataSaver.autoDisconnectOnIdle) dataSaver.idleMinutes.coerceIn(3, 60) * 60L else Long.MAX_VALUE
            while (isActive && myGen == generation.get()) {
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
                if (!isActive || myGen != generation.get()) break
                if (dUp == 0L && dDown == 0L) idleSec++ else idleSec = 0L
                if (idleSec >= idleLimitSec) {
                    stopTunnel("Disconnected (idle saver)")
                    break
                }
                val hadFlow = dUp > 0L || dDown > 0L || lastUpBps > 0L || lastDownBps > 0L
                sUp += dUp; sDown += dDown
                lastUpBps = dUp; lastDownBps = dDown
                lastSessionUp = sUp; lastSessionDown = sDown; lastDurationSec = sec
                repo.addTrafficUsage(configId, dUp, dDown)
                _stats.value = _stats.value.copy(uploadSpeedBps = dUp, downloadSpeedBps = dDown, sessionUploadBytes = sUp, sessionDownloadBytes = sDown, connectedDurationSec = sec)
                if ((hadFlow || sec % 2L == 0L) && _stats.value.state == ConnectionState.CONNECTED) {
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotif(ConnectionState.CONNECTED, shouldFloat = false))
                    NyNetWidgetUpdater.updateTraffic(applicationContext)
                }
            }
        }
    }

    private fun stopTunnel(message: String = "Disconnected") {
        generation.incrementAndGet()
        startJob?.cancel(); monitorJob?.cancel()
        clearScreenMonitor()
        runCatching { bridge.stopCore() }; runCatching { tunPfd?.close() }; tunPfd = null
        repo.flushTraffic()
        _stats.value = VpnRuntimeStats(ConnectionState.DISCONNECTED, coreLoaded = bridge.isCoreAvailable(), statusMessage = message)
        runCatching { TileService.requestListeningState(applicationContext, ComponentName(applicationContext, NyNetTileService::class.java)) }
        NyNetWidgetUpdater.updateAll(applicationContext)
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
        val livePing = activeConfigId?.let { id -> repo.configs.value.firstOrNull { it.id == id }?.pingMs }
        val body = if (connecting) "Connecting..." else "↓${HyperIslandHelper.compactSpeed(lastDownBps)}  •  ↑${HyperIslandHelper.compactSpeed(lastUpBps)}  •  ${formatDuration(lastDurationSec)}"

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
            context = this, builder = builder, dynamicIslandEnabled = islandEnabled,
            shortText = if (connecting) "..." else HyperIslandHelper.compactSpeed(lastDownBps),
            statusLabel = "$activeServerName • $body"
        )
        val notif = builder.build()
        HyperIslandHelper.attachHyperOsExtras(
            context = this, notification = notif, enabled = islandEnabled, state = state,
            serverName = activeServerName, protocolLabel = activeProtocolLabel, pingMs = livePing,
            upBps = lastUpBps, downBps = lastDownBps, sessionUp = lastSessionUp, sessionDown = lastSessionDown,
            durationSec = lastDurationSec, shouldFloat = shouldFloat
        )
        return notif
    }

    override fun onDestroy() {
        generation.incrementAndGet()
        startJob?.cancel(); monitorJob?.cancel()
        clearScreenMonitor()
        runCatching { bridge.stopCore() }; runCatching { tunPfd?.close() }
        repo.flushTraffic()
        scope.cancel(); super.onDestroy()
    }
}
