package org.ny.Nynet.service

import android.app.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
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
        private const val CHANNEL_ID = "nynet_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private val _stats = MutableStateFlow(VpnRuntimeStats())
        val stats: StateFlow<VpnRuntimeStats> = _stats.asStateFlow()

        fun start(c: Context) {
            val i = Intent(c, NyNetVpnService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i) else c.startService(i)
        }
        fun stop(c: Context) { c.startService(Intent(c, NyNetVpnService::class.java).apply { action = ACTION_STOP }) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunPfd: ParcelFileDescriptor? = null
    private var monitorJob: Job? = null
    private lateinit var repo: NyNetRepository
    private lateinit var bridge: Libv2rayBridge

    override fun onCreate() {
        super.onCreate()
        repo = NyNetRepository(applicationContext)
        bridge = Libv2rayBridge(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "NyNet VPN", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel()
            ACTION_START -> startTunnel()
        }
        return START_STICKY
    }

    private fun startTunnel() {
        val cfg = repo.getSelectedConfig() ?: run {
            _stats.value = VpnRuntimeStats(state = ConnectionState.DISCONNECTED, statusMessage = "No config selected")
            stopSelf(); return
        }
        val lan = repo.lanShareEnabled.value; val httpPort = repo.httpProxyPort.value; val socksPort = repo.socksProxyPort.value
        _stats.value = VpnRuntimeStats(ConnectionState.CONNECTING, cfg.id, coreLoaded = bridge.isCoreAvailable(), lanShareActive = lan, httpProxyPort = httpPort, statusMessage = "Connecting to ${cfg.name}...")
        val notif = buildNotif("Connecting to ${cfg.name}...")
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
                runCatching { TileService.requestListeningState(applicationContext, ComponentName(applicationContext, NyNetTileService::class.java)) }
                startTrafficLoop(cfg.id, cfg.name, coreOk)
            }.onFailure {
                _stats.value = VpnRuntimeStats(ConnectionState.DISCONNECTED, statusMessage = "Error: ${it.message}")
                stopTunnel()
            }
        }
    }

    private fun startTrafficLoop(configId: String, name: String, coreOk: Boolean) {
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
                sUp += dUp; sDown += dDown
                repo.addTrafficUsage(configId, dUp, dDown)
                _stats.value = _stats.value.copy(uploadSpeedBps = dUp, downloadSpeedBps = dDown, sessionUploadBytes = sUp, sessionDownloadBytes = sDown, connectedDurationSec = sec)
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotif("$name  ↑${formatBytes(dUp)}/s  ↓${formatBytes(dDown)}/s"))
            }
        }
    }

    private fun stopTunnel() {
        monitorJob?.cancel(); runCatching { bridge.stopCore() }; runCatching { tunPfd?.close() }; tunPfd = null
        _stats.value = VpnRuntimeStats(ConnectionState.DISCONNECTED, coreLoaded = bridge.isCoreAvailable(), statusMessage = "Disconnected")
        runCatching { TileService.requestListeningState(applicationContext, ComponentName(applicationContext, NyNetTileService::class.java)) }
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun buildNotif(text: String): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle("NyNet").setContentText(text).setSmallIcon(R.drawable.ic_nynet_logo).setOngoing(true).setContentIntent(pi).build()
    }

    override fun onDestroy() { monitorJob?.cancel(); runCatching { bridge.stopCore() }; runCatching { tunPfd?.close() }; scope.cancel(); super.onDestroy() }
}
