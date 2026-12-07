package org.ny.Nynet.service

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.ny.Nynet.MainActivity
import org.ny.Nynet.R
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.ConnectionState

class NyNetTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val state = NyNetVpnService.stats.value.state
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING) {
            NyNetVpnService.stop(applicationContext)
        } else {
            val prepare = VpnService.prepare(applicationContext)
            if (prepare == null) {
                NyNetVpnService.start(applicationContext)
            } else {
                val intent = Intent(applicationContext, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(intent)
                }
            }
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val stats = NyNetVpnService.stats.value
        val activeName = NyNetRepository(applicationContext).getSelectedConfig()?.name
        when (stats.state) {
            ConnectionState.CONNECTED -> {
                tile.state = Tile.STATE_ACTIVE
                tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_shield_on)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = activeName ?: "Connected"
            }
            ConnectionState.CONNECTING -> {
                tile.state = Tile.STATE_ACTIVE
                tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_shield_on)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Connecting..."
            }
            ConnectionState.DISCONNECTED -> {
                tile.state = Tile.STATE_INACTIVE
                tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_shield_off)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = activeName ?: "Off"
            }
        }
        tile.updateTile()
    }
}
