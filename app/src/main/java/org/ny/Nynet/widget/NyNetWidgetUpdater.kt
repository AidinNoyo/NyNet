package org.ny.Nynet.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import org.ny.Nynet.MainActivity
import org.ny.Nynet.R
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.ConnectionState
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.model.VpnRuntimeStats
import org.ny.Nynet.model.formatBytes
import org.ny.Nynet.model.formatDuration
import org.ny.Nynet.service.NyNetVpnService

data class WidgetOption(
    val providerClass: Class<out AppWidgetProvider>,
    val title: String,
    val sizeLabel: String,
    val description: String
)

object NyNetWidgetUpdater {

    val widgetOptions: List<WidgetOption> = listOf(
        WidgetOption(NyNetMiniWidgetProvider::class.java, "Quick Toggle", "1×1", "One-tap VPN power button with live status"),
        WidgetOption(NyNetCompactWidgetProvider::class.java, "Compact", "2×1", "Toggle VPN and switch to next server"),
        WidgetOption(NyNetBarWidgetProvider::class.java, "Control Bar", "4×1", "Toggle VPN, switch servers, and check status"),
        WidgetOption(NyNetDashboardWidgetProvider::class.java, "Dashboard", "4×2", "Full VPN control, live speeds, and server switcher")
    )

    fun getWidgetCounts(context: Context): Map<Class<out AppWidgetProvider>, Int> {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return emptyMap()
        return widgetOptions.associate { opt ->
            opt.providerClass to manager.getAppWidgetIds(ComponentName(appCtx, opt.providerClass)).size
        }
    }

    fun requestPinWidget(context: Context, providerClass: Class<out AppWidgetProvider>): Boolean {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false
        return runCatching {
            manager.requestPinAppWidget(ComponentName(appCtx, providerClass), null, null)
        }.getOrDefault(false)
    }

    private val COLOR_ON_EMERALD = Color.parseColor("#032118")
    private val COLOR_TEXT_PRIMARY = Color.parseColor("#F1F5F9")
    private val COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8")
    private val COLOR_EMERALD = Color.parseColor("#00E5A3")
    private val COLOR_CYAN = Color.parseColor("#38BDF8")
    private val COLOR_AMBER = Color.parseColor("#F59E0B")
    private val COLOR_ROSE = Color.parseColor("#F43F5E")

    private val initializedIds = mutableSetOf<Int>()
    private val lastStateById = mutableMapOf<Int, ConnectionState>()

    @Synchronized
    fun updateAll(context: Context, forceFull: Boolean = false) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return
        val providers: List<Class<out AppWidgetProvider>> = listOf(
            NyNetMiniWidgetProvider::class.java,
            NyNetCompactWidgetProvider::class.java,
            NyNetBarWidgetProvider::class.java,
            NyNetDashboardWidgetProvider::class.java
        )
        for (cls in providers) {
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, cls))
            if (ids.isNotEmpty()) {
                updateWidgetsInternal(appCtx, manager, ids, cls, forceFull = forceFull)
            }
        }
    }

    @Synchronized
    fun updateTraffic(context: Context) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return
        val stats = NyNetVpnService.stats.value
        if (stats.state != ConnectionState.CONNECTED) return

        val repo = NyNetRepository(appCtx)
        if (!repo.isWidgetsEnabled()) return
        val cfg = repo.getSelectedConfig()

        val barIds = manager.getAppWidgetIds(ComponentName(appCtx, NyNetBarWidgetProvider::class.java))
        if (barIds.isNotEmpty()) {
            val rv = RemoteViews(appCtx.packageName, R.layout.widget_bar)
            rv.setTextViewText(R.id.txt_subline, buildBarSubline(stats, cfg))
            manager.partiallyUpdateAppWidget(barIds, rv)
        }

        val dashIds = manager.getAppWidgetIds(ComponentName(appCtx, NyNetDashboardWidgetProvider::class.java))
        if (dashIds.isNotEmpty()) {
            val rv = RemoteViews(appCtx.packageName, R.layout.widget_dashboard)
            bindDashboardTraffic(rv, stats)
            manager.partiallyUpdateAppWidget(dashIds, rv)
        }
    }

    @Synchronized
    fun updateWidgets(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        providerClass: Class<out AppWidgetProvider>
    ) {
        updateWidgetsInternal(context.applicationContext, manager, ids, providerClass, forceFull = true)
    }

    private fun updateWidgetsInternal(
        appCtx: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        providerClass: Class<out AppWidgetProvider>,
        forceFull: Boolean
    ) {
        if (ids.isEmpty()) return
        val repo = NyNetRepository(appCtx)
        val enabled = repo.isWidgetsEnabled()
        val stats = if (enabled) NyNetVpnService.stats.value else VpnRuntimeStats(state = ConnectionState.DISCONNECTED)
        val cfg = if (enabled) repo.getSelectedConfig() else null

        val fullIds = ids.filter { forceFull || !initializedIds.contains(it) }.toIntArray()
        val partialIds = ids.filter { !forceFull && initializedIds.contains(it) }.toIntArray()

        if (fullIds.isNotEmpty()) {
            buildRemoteViews(appCtx, providerClass, stats, cfg, includeState = true, enabled = enabled)?.let { rv ->
                manager.updateAppWidget(fullIds, rv)
            }
            for (id in fullIds) {
                initializedIds.add(id)
                lastStateById[id] = stats.state
            }
        }

        if (partialIds.isNotEmpty()) {
            val stateChangedIds = partialIds.filter { lastStateById[it] != stats.state }.toIntArray()
            val sameStateIds = partialIds.filter { lastStateById[it] == stats.state }.toIntArray()

            if (stateChangedIds.isNotEmpty()) {
                buildRemoteViews(appCtx, providerClass, stats, cfg, includeState = true, enabled = enabled)?.let { rv ->
                    manager.partiallyUpdateAppWidget(stateChangedIds, rv)
                }
                for (id in stateChangedIds) {
                    lastStateById[id] = stats.state
                }
            }

            if (sameStateIds.isNotEmpty() && providerClass != NyNetMiniWidgetProvider::class.java) {
                buildRemoteViews(appCtx, providerClass, stats, cfg, includeState = false, enabled = enabled)?.let { rv ->
                    manager.partiallyUpdateAppWidget(sameStateIds, rv)
                }
            }
        }
    }

    private fun buildRemoteViews(
        context: Context,
        providerClass: Class<out AppWidgetProvider>,
        stats: VpnRuntimeStats,
        cfg: ServerConfig?,
        includeState: Boolean,
        enabled: Boolean
    ): RemoteViews? = when (providerClass) {
        NyNetMiniWidgetProvider::class.java -> buildMini(context, stats, includeState, enabled)
        NyNetCompactWidgetProvider::class.java -> buildCompact(context, stats, cfg, includeState, enabled)
        NyNetBarWidgetProvider::class.java -> buildBar(context, stats, cfg, includeState, enabled)
        NyNetDashboardWidgetProvider::class.java -> buildDashboard(context, stats, cfg, includeState, enabled)
        else -> null
    }

    private fun buildMini(context: Context, stats: VpnRuntimeStats, includeState: Boolean, enabled: Boolean): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_mini)
        if (includeState) applyCommonState(rv, stats.state, hasBadgeBg = false, if (enabled) "OFF" else "PAUSED", "WAIT", "ON")
        rv.setOnClickPendingIntent(R.id.btn_toggle, actionIntent(context, NyNetWidgetActionReceiver.ACTION_TOGGLE_VPN, 4101))
        return rv
    }

    private fun buildCompact(context: Context, stats: VpnRuntimeStats, cfg: ServerConfig?, includeState: Boolean, enabled: Boolean): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_compact)
        if (includeState) applyCommonState(rv, stats.state, hasBadgeBg = false, if (enabled) "Off" else "Paused", "Connecting", "Active")
        rv.setTextViewText(R.id.txt_server_name, if (!enabled) "Widgets Off" else cfg?.name ?: "No Server")
        val (pingText, pingColor) = formatPing(cfg?.pingMs)
        rv.setTextViewText(R.id.txt_ping, if (pingText.isNotEmpty()) "• $pingText" else "")
        rv.setTextColor(R.id.txt_ping, pingColor)

        rv.setOnClickPendingIntent(R.id.btn_toggle, actionIntent(context, NyNetWidgetActionReceiver.ACTION_TOGGLE_VPN, 4201))
        rv.setOnClickPendingIntent(R.id.btn_next_server, actionIntent(context, NyNetWidgetActionReceiver.ACTION_NEXT_SERVER, 4202))
        rv.setOnClickPendingIntent(R.id.layout_open_app, openAppIntent(context, 4203))
        return rv
    }

    private fun buildBar(context: Context, stats: VpnRuntimeStats, cfg: ServerConfig?, includeState: Boolean, enabled: Boolean): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_bar)
        if (includeState) applyCommonState(rv, stats.state, hasBadgeBg = true, if (enabled) "OFF" else "PAUSED", "SYNC", "LIVE")
        rv.setTextViewText(R.id.txt_server_name, if (!enabled) "Widgets Paused" else cfg?.name ?: "No Server Selected")
        rv.setTextViewText(R.id.txt_subline, if (!enabled) "Enable Home Screen Widgets in Settings" else buildBarSubline(stats, cfg))

        rv.setOnClickPendingIntent(R.id.btn_toggle, actionIntent(context, NyNetWidgetActionReceiver.ACTION_TOGGLE_VPN, 4301))
        rv.setOnClickPendingIntent(R.id.btn_prev_server, actionIntent(context, NyNetWidgetActionReceiver.ACTION_PREV_SERVER, 4302))
        rv.setOnClickPendingIntent(R.id.btn_fastest_server, actionIntent(context, NyNetWidgetActionReceiver.ACTION_FASTEST_SERVER, 4303))
        rv.setOnClickPendingIntent(R.id.btn_next_server, actionIntent(context, NyNetWidgetActionReceiver.ACTION_NEXT_SERVER, 4304))
        rv.setOnClickPendingIntent(R.id.layout_open_app, openAppIntent(context, 4305))
        return rv
    }

    private fun buildDashboard(context: Context, stats: VpnRuntimeStats, cfg: ServerConfig?, includeState: Boolean, enabled: Boolean): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_dashboard)
        if (includeState) applyCommonState(rv, stats.state, hasBadgeBg = true, if (enabled) "DISCONNECTED" else "PAUSED", "CONNECTING", "CONNECTED")
        bindDashboardTraffic(rv, stats, enabled)

        rv.setTextViewText(R.id.txt_server_name, if (!enabled) "Widgets Paused" else cfg?.name ?: "No Server Selected")
        val meta = if (!enabled) "Enable Home Screen Widgets in Settings" else cfg?.let { "${it.protocol.label} • ${it.address}:${it.port}" } ?: "Tap to open NyNet & add config"
        rv.setTextViewText(R.id.txt_server_meta, meta)

        val (pingText, pingColor) = formatPing(cfg?.pingMs)
        rv.setTextViewText(R.id.txt_ping, pingText)
        rv.setTextColor(R.id.txt_ping, pingColor)

        rv.setOnClickPendingIntent(R.id.layout_header, openAppIntent(context, 4400))
        rv.setOnClickPendingIntent(R.id.btn_toggle, actionIntent(context, NyNetWidgetActionReceiver.ACTION_TOGGLE_VPN, 4401))
        rv.setOnClickPendingIntent(R.id.btn_prev_server, actionIntent(context, NyNetWidgetActionReceiver.ACTION_PREV_SERVER, 4402))
        rv.setOnClickPendingIntent(R.id.btn_fastest_server, actionIntent(context, NyNetWidgetActionReceiver.ACTION_FASTEST_SERVER, 4403))
        rv.setOnClickPendingIntent(R.id.btn_next_server, actionIntent(context, NyNetWidgetActionReceiver.ACTION_NEXT_SERVER, 4404))
        rv.setOnClickPendingIntent(R.id.layout_server_info, openAppIntent(context, 4405))
        return rv
    }

    private fun bindDashboardTraffic(rv: RemoteViews, stats: VpnRuntimeStats, enabled: Boolean = true) {
        val connected = enabled && stats.state == ConnectionState.CONNECTED
        rv.setTextViewText(
            R.id.txt_duration,
            when {
                !enabled -> "Paused"
                stats.state == ConnectionState.CONNECTED -> formatDuration(stats.connectedDurationSec)
                stats.state == ConnectionState.CONNECTING -> "Starting..."
                else -> "Xray Core"
            }
        )
        rv.setTextColor(R.id.txt_duration, if (connected) COLOR_EMERALD else COLOR_TEXT_SECONDARY)
        rv.setTextViewText(R.id.txt_down_speed, "${formatBytes(stats.downloadSpeedBps)}/s")
        rv.setTextViewText(R.id.txt_down_total, "Session: ${formatBytes(stats.sessionDownloadBytes)}")
        rv.setTextViewText(R.id.txt_up_speed, "${formatBytes(stats.uploadSpeedBps)}/s")
        rv.setTextViewText(R.id.txt_up_total, "Session: ${formatBytes(stats.sessionUploadBytes)}")
    }

    private fun applyCommonState(
        rv: RemoteViews,
        state: ConnectionState,
        hasBadgeBg: Boolean,
        offLabel: String,
        waitLabel: String,
        onLabel: String
    ) {
        when (state) {
            ConnectionState.DISCONNECTED -> {
                rv.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_off)
                rv.setInt(R.id.btn_toggle, "setBackgroundResource", R.drawable.widget_power_off)
                rv.setInt(R.id.img_power, "setColorFilter", COLOR_TEXT_PRIMARY)
                rv.setViewVisibility(R.id.progress_connecting, View.GONE)
                rv.setTextViewText(R.id.txt_state_badge, offLabel)
                rv.setTextColor(R.id.txt_state_badge, COLOR_TEXT_SECONDARY)
                if (hasBadgeBg) rv.setInt(R.id.txt_state_badge, "setBackgroundResource", R.drawable.widget_badge_off)
            }
            ConnectionState.CONNECTING -> {
                rv.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_connecting)
                rv.setInt(R.id.btn_toggle, "setBackgroundResource", R.drawable.widget_power_connecting)
                rv.setInt(R.id.img_power, "setColorFilter", COLOR_CYAN)
                rv.setViewVisibility(R.id.progress_connecting, View.VISIBLE)
                rv.setTextViewText(R.id.txt_state_badge, waitLabel)
                rv.setTextColor(R.id.txt_state_badge, COLOR_CYAN)
                if (hasBadgeBg) rv.setInt(R.id.txt_state_badge, "setBackgroundResource", R.drawable.widget_badge_connecting)
            }
            ConnectionState.CONNECTED -> {
                rv.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_connected)
                rv.setInt(R.id.btn_toggle, "setBackgroundResource", R.drawable.widget_power_connected)
                rv.setInt(R.id.img_power, "setColorFilter", COLOR_ON_EMERALD)
                rv.setViewVisibility(R.id.progress_connecting, View.GONE)
                rv.setTextViewText(R.id.txt_state_badge, onLabel)
                rv.setTextColor(R.id.txt_state_badge, COLOR_EMERALD)
                if (hasBadgeBg) rv.setInt(R.id.txt_state_badge, "setBackgroundResource", R.drawable.widget_badge_connected)
            }
        }
    }

    private fun buildBarSubline(stats: VpnRuntimeStats, cfg: ServerConfig?): String {
        val (pingStr, _) = formatPing(cfg?.pingMs)
        return when (stats.state) {
            ConnectionState.CONNECTED -> {
                val base = "↓ ${formatBytes(stats.downloadSpeedBps)}/s  ↑ ${formatBytes(stats.uploadSpeedBps)}/s"
                if (pingStr.isNotEmpty()) "$base  •  $pingStr" else base
            }
            ConnectionState.CONNECTING -> "Establishing tunnel..."
            ConnectionState.DISCONNECTED -> {
                if (cfg == null) "Tap to open NyNet"
                else if (pingStr.isNotEmpty()) "${cfg.protocol.label} • $pingStr • Tap power"
                else "${cfg.protocol.label} • Tap power to connect"
            }
        }
    }

    private fun formatPing(pingMs: Int?): Pair<String, Int> = when {
        pingMs == null -> "" to COLOR_TEXT_SECONDARY
        pingMs < 0 -> "Timeout" to COLOR_ROSE
        pingMs < 150 -> "${pingMs}ms" to COLOR_EMERALD
        pingMs < 350 -> "${pingMs}ms" to COLOR_AMBER
        else -> "${pingMs}ms" to COLOR_ROSE
    }

    private fun actionIntent(context: Context, action: String, reqCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            reqCode,
            Intent(context, NyNetWidgetActionReceiver::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun openAppIntent(context: Context, reqCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            reqCode,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
