package org.ny.Nynet

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.service.NyNetVpnService
import org.ny.Nynet.ui.NyNetApp
import org.ny.Nynet.ui.theme.NyNetTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_AUTO_CONNECT = "org.ny.Nynet.EXTRA_AUTO_CONNECT"
    }

    private var autoConnectRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = NyNetRepository(applicationContext)
        autoConnectRequested = intent?.getBooleanExtra(EXTRA_AUTO_CONNECT, false) == true

        setContent {
            val vpnPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    NyNetVpnService.start(applicationContext)
                }
            }

            val notifPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }

            val triggerStartVpn: () -> Unit = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }

                val prepareIntent = VpnService.prepare(this)
                if (prepareIntent != null) {
                    vpnPermissionLauncher.launch(prepareIntent)
                } else {
                    NyNetVpnService.start(applicationContext)
                }
            }

            LaunchedEffect(autoConnectRequested) {
                if (autoConnectRequested) {
                    autoConnectRequested = false
                    intent?.removeExtra(EXTRA_AUTO_CONNECT)
                    triggerStartVpn()
                }
            }

            NyNetTheme {
                NyNetApp(
                    repository = repository,
                    onRequestStartVpn = triggerStartVpn,
                    onStopVpn = {
                        NyNetVpnService.stop(applicationContext)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_CONNECT, false)) {
            autoConnectRequested = true
        }
    }
}
