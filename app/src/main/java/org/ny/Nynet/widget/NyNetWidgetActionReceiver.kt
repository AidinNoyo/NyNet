package org.ny.Nynet.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.widget.Toast
import org.ny.Nynet.MainActivity
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.ConnectionState
import org.ny.Nynet.service.NyNetVpnService

class NyNetWidgetActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_TOGGLE_VPN = "org.ny.Nynet.widget.ACTION_TOGGLE_VPN"
        const val ACTION_NEXT_SERVER = "org.ny.Nynet.widget.ACTION_NEXT_SERVER"
        const val ACTION_PREV_SERVER = "org.ny.Nynet.widget.ACTION_PREV_SERVER"
        const val ACTION_FASTEST_SERVER = "org.ny.Nynet.widget.ACTION_FASTEST_SERVER"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        if (!NyNetRepository(appCtx).isWidgetsEnabled()) {
            Toast.makeText(appCtx, "Enable Home Screen Widgets in NyNet Settings", Toast.LENGTH_SHORT).show()
            openMainApp(appCtx, autoConnect = false)
            return
        }
        when (intent?.action) {
            ACTION_TOGGLE_VPN -> handleToggle(appCtx)
            ACTION_NEXT_SERVER -> handleSwitch(appCtx, next = true)
            ACTION_PREV_SERVER -> handleSwitch(appCtx, next = false)
            ACTION_FASTEST_SERVER -> handleFastest(appCtx)
        }
    }

    private fun handleToggle(context: Context) {
        val state = NyNetVpnService.stats.value.state
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING) {
            NyNetVpnService.stop(context)
            return
        }
        val repo = NyNetRepository(context)
        if (repo.getSelectedConfig() == null) {
            Toast.makeText(context, "Add a server config first", Toast.LENGTH_SHORT).show()
            openMainApp(context, autoConnect = false)
            return
        }
        if (VpnService.prepare(context) == null) {
            NyNetVpnService.start(context)
        } else {
            openMainApp(context, autoConnect = true)
        }
    }

    private fun handleSwitch(context: Context, next: Boolean) {
        val repo = NyNetRepository(context)
        val picked = if (next) {
            repo.selectNextConfig()
        } else {
            val list = repo.configs.value
            if (list.isEmpty()) null else {
                val cur = list.indexOfFirst { it.id == repo.selectedConfigId.value }
                val prevIdx = if (cur <= 0) list.lastIndex else cur - 1
                list[prevIdx].also { repo.selectConfig(it.id) }
            }
        }
        if (picked == null) {
            Toast.makeText(context, "No server configs available", Toast.LENGTH_SHORT).show()
            return
        }
        NyNetWidgetUpdater.updateAll(context)
        if (NyNetVpnService.stats.value.state != ConnectionState.DISCONNECTED) {
            if (VpnService.prepare(context) == null) {
                NyNetVpnService.start(context)
            } else {
                openMainApp(context, autoConnect = true)
            }
        } else {
            Toast.makeText(context, picked.name, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleFastest(context: Context) {
        val repo = NyNetRepository(context)
        val best = repo.selectFastestConfig()
        if (best == null) {
            Toast.makeText(context, "Run Ping in NyNet first", Toast.LENGTH_SHORT).show()
            return
        }
        NyNetWidgetUpdater.updateAll(context)
        Toast.makeText(context, "Fastest: ${best.name} (${best.pingMs}ms)", Toast.LENGTH_SHORT).show()
        if (NyNetVpnService.stats.value.state != ConnectionState.DISCONNECTED) {
            if (VpnService.prepare(context) == null) {
                NyNetVpnService.start(context)
            } else {
                openMainApp(context, autoConnect = true)
            }
        }
    }

    private fun openMainApp(context: Context, autoConnect: Boolean) {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (autoConnect) putExtra(MainActivity.EXTRA_AUTO_CONNECT, true)
        }
        context.startActivity(i)
    }
}
