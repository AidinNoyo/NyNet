package org.ny.Nynet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class NyNetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            NyNetVpnService.ACTION_STOP -> NyNetVpnService.stop(context)
            NyNetVpnService.ACTION_SWITCH_NEXT -> NyNetVpnService.switchNext(context)
        }
    }
}
