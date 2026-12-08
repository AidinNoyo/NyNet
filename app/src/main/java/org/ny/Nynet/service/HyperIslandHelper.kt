package org.ny.Nynet.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.ny.Nynet.model.ConnectionState

object HyperIslandHelper {
    private val xiaomi: Boolean by lazy {
        val m = Build.MANUFACTURER ?: ""
        val b = Build.BRAND ?: ""
        m.equals("Xiaomi", true) || b.equals("Xiaomi", true) || b.equals("Redmi", true) || b.equals("POCO", true)
    }

    fun isXiaomiDevice(): Boolean = xiaomi

    // The focus-permission check is an IPC call; the notification is rebuilt every second, so cache it briefly.
    @Volatile private var focusCheckedAt = 0L
    @Volatile private var focusCached = false

    fun hasHyperFocusPermission(context: Context): Boolean {
        if (!xiaomi) return false
        val now = SystemClock.elapsedRealtime()
        if (focusCheckedAt != 0L && now - focusCheckedAt < 5_000L) return focusCached
        focusCached = try {
            val bundle = context.contentResolver.call(
                Uri.parse("content://miui.statusbar.notification.public"), "canShowFocus", null,
                Bundle().apply { putString("package", context.packageName) }
            )
            bundle?.getBoolean("canShowFocus", false) ?: false
        } catch (_: Exception) { false }
        focusCheckedAt = now
        return focusCached
    }

    private val islandProp: Boolean by lazy {
        if (!xiaomi) false else try {
            Class.forName("android.os.SystemProperties")
                .getDeclaredMethod("getBoolean", String::class.java, Boolean::class.java)
                .invoke(null, "persist.sys.feature.island", false) as? Boolean ?: false
        } catch (_: Exception) { false }
    }

    fun isDynamicIslandSupported(context: Context): Boolean {
        if (!xiaomi) return false
        return islandProp || hasHyperFocusPermission(context)
    }

    fun canPostLiveUpdates(context: Context): Boolean {
        if (xiaomi) return hasHyperFocusPermission(context) || isDynamicIslandSupported(context)
        if (Build.VERSION.SDK_INT >= 36) {
            return try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.javaClass.getMethod("canPostPromotedNotifications").invoke(nm) as? Boolean ?: false
            } catch (_: Throwable) { false }
        }
        return true
    }

    fun openLiveNotificationSettings(context: Context) {
        val intents = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= 36) {
            intents.add(Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").apply { putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName) })
        }
        intents.add(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, NyNetVpnService.CHANNEL_ID)
        })
        intents.add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply { putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName) })
        for (i in intents) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
                return
            } catch (_: Exception) {}
        }
        Toast.makeText(context, "Open App Info -> Notifications", Toast.LENGTH_SHORT).show()
    }

    private fun pendingAction(context: Context, action: String, reqCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, reqCode,
            Intent(context, NyNetActionReceiver::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun compactSpeed(bps: Long): String = when {
        bps <= 0L -> "0B/s"
        bps < 1024L -> "${bps}B/s"
        bps < 1024L * 1024L -> "${bps / 1024L}K/s"
        else -> String.format("%.1fM/s", bps / (1024.0 * 1024.0))
    }

    // Bitmaps never change between ticks, so draw each one once instead of every second.
    private val bitmapCache = HashMap<String, Bitmap>()
    private fun cached(key: String, create: () -> Bitmap): Bitmap = synchronized(bitmapCache) { bitmapCache.getOrPut(key, create) }

    private fun vpnBadgeBitmap(connecting: Boolean): Bitmap = cached("badge_$connecting") {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val cx = s / 2f; val cy = s / 2f
        val accent = Color.parseColor(if (connecting) "#F59E0B" else "#00E5A3")
        c.drawCircle(cx, cy, s * 0.45f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0B1220") })
        c.drawCircle(cx, cy, s * 0.43f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; color = accent })
        val shield = Path().apply {
            moveTo(cx, s * 0.22f); lineTo(s * 0.72f, s * 0.32f); lineTo(s * 0.72f, s * 0.51f)
            quadTo(s * 0.71f, s * 0.70f, cx, s * 0.80f); quadTo(s * 0.29f, s * 0.70f, s * 0.28f, s * 0.51f)
            lineTo(s * 0.28f, s * 0.32f); close()
        }
        c.drawPath(shield, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5.5f; strokeJoin = Paint.Join.ROUND; color = accent })
        val bolt = Path().apply {
            moveTo(cx + 3f, s * 0.36f); lineTo(cx - 9f, cy + 2f); lineTo(cx + 1f, cy + 2f)
            lineTo(cx - 3f, s * 0.66f); lineTo(cx + 10f, cy - 3f); lineTo(cx, cy - 3f); close()
        }
        c.drawPath(bolt, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        bmp
    }

    private fun vpnCardBitmap(connecting: Boolean): Bitmap = cached("card_$connecting") {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val cx = s / 2f; val cy = s / 2f
        val accent = Color.parseColor(if (connecting) "#F59E0B" else "#00E5A3")
        val rect = RectF(6f, 6f, s - 6f, s - 6f)
        c.drawRoundRect(rect, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") })
        c.drawRoundRect(rect, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.parseColor("#233047") })
        val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4.5f; color = Color.parseColor("#38BDF8") }
        c.drawCircle(cx, cy, s * 0.26f, gp)
        c.drawOval(RectF(cx - s * 0.12f, cy - s * 0.26f, cx + s * 0.12f, cy + s * 0.26f), gp)
        c.drawLine(cx - s * 0.25f, cy, cx + s * 0.25f, cy, gp)
        c.drawCircle(s * 0.77f, s * 0.25f, 11f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        bmp
    }

    private fun switchBitmap(): Bitmap = cached("switch") {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val cx = s / 2f; val cy = s / 2f
        c.drawCircle(cx, cy, s * 0.46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6.5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Color.WHITE }
        c.drawLine(s * 0.30f, s * 0.40f, s * 0.70f, s * 0.40f, p); c.drawLine(s * 0.59f, s * 0.30f, s * 0.70f, s * 0.40f, p); c.drawLine(s * 0.59f, s * 0.50f, s * 0.70f, s * 0.40f, p)
        c.drawLine(s * 0.70f, s * 0.62f, s * 0.30f, s * 0.62f, p); c.drawLine(s * 0.41f, s * 0.52f, s * 0.30f, s * 0.62f, p); c.drawLine(s * 0.41f, s * 0.72f, s * 0.30f, s * 0.62f, p)
        bmp
    }

    private fun powerOffBitmap(): Bitmap = cached("power") {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val cx = s / 2f; val cy = s / 2f
        c.drawCircle(cx, cy, s * 0.46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E11D48") })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8f; strokeCap = Paint.Cap.ROUND; color = Color.WHITE }
        c.drawArc(RectF(s * 0.31f, s * 0.32f, s * 0.69f, s * 0.70f), -52f, 284f, false, p)
        c.drawLine(cx, s * 0.25f, cx, cy, p)
        bmp
    }

    fun applyBuilderEnhancements(context: Context, builder: Notification.Builder, dynamicIslandEnabled: Boolean, shortText: String, statusLabel: String) {
        // On HyperOS the island carries its own buttons; everywhere else (or when the island is
        // unavailable / disabled) fall back to normal notification actions so controls never vanish.
        val hyperActive = xiaomi && dynamicIslandEnabled && canPostLiveUpdates(context)
        if (!hyperActive) {
            builder.addAction(Notification.Action.Builder(Icon.createWithBitmap(switchBitmap()), "Switch", pendingAction(context, NyNetVpnService.ACTION_SWITCH_NEXT, 301)).build())
            builder.addAction(Notification.Action.Builder(Icon.createWithBitmap(powerOffBitmap()), "Disconnect", pendingAction(context, NyNetVpnService.ACTION_STOP, 302)).build())
        }
        if (Build.VERSION.SDK_INT >= 36 && !xiaomi && dynamicIslandEnabled) {
            runCatching { builder.javaClass.getMethod("setShortCriticalText", String::class.java).invoke(builder, shortText.take(10)) }
            runCatching { builder.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) }) }
            runCatching { builder.setStyle(Notification.BigTextStyle().bigText(statusLabel)) }
        }
    }

    fun attachHyperOsExtras(
        context: Context,
        notification: Notification,
        enabled: Boolean,
        state: ConnectionState,
        serverName: String,
        protocolLabel: String,
        pingMs: Int?,
        upBps: Long,
        downBps: Long,
        sessionUp: Long,
        sessionDown: Long,
        durationSec: Long,
        shouldFloat: Boolean = false
    ) {
        if (!enabled || !xiaomi) return
        try {
            val connecting = state == ConnectionState.CONNECTING
            val accent = if (connecting) "#F59E0B" else "#00E5A3"
            val picsBundle = Bundle().apply {
                putParcelable("miui.focus.pic_vpn_badge", Icon.createWithBitmap(vpnBadgeBitmap(connecting)))
                putParcelable("miui.focus.pic_vpn_card", Icon.createWithBitmap(vpnCardBitmap(connecting)))
            }
            val actionsBundle = Bundle()
            val actionsArr = JSONArray()

            actionsBundle.putParcelable("miui.focus.action_switch", Notification.Action.Builder(Icon.createWithBitmap(switchBitmap()), "", pendingAction(context, NyNetVpnService.ACTION_SWITCH_NEXT, 301)).build())
            actionsArr.put(JSONObject().put("type", 0).put("action", "miui.focus.action_switch").put("actionIntentType", 2).put("actionBgColor", "#1E293B"))

            actionsBundle.putParcelable("miui.focus.action_disconnect", Notification.Action.Builder(Icon.createWithBitmap(powerOffBitmap()), "", pendingAction(context, NyNetVpnService.ACTION_STOP, 302)).build())
            actionsArr.put(JSONObject().put("type", 0).put("action", "miui.focus.action_disconnect").put("actionIntentType", 2).put("actionBgColor", "#E11D48"))

            val name = serverName.trim().ifBlank { "NyNet" }.take(18)
            val pingSuffix = if (pingMs != null && pingMs > 0) " • ${pingMs}ms" else ""

            val highlightInfo = JSONObject()
                .put("title", if (connecting) "Connecting..." else "↓ ${compactSpeed(downBps)}  ↑ ${compactSpeed(upBps)}")
                .put("content", if (connecting) name else "$name$pingSuffix")
                .put("colorContent", "#00E5A3")
                .put("colorContentDark", "#94A3B8")
                .put("picFunction", "miui.focus.pic_vpn_card")

            val smallIslandArea = JSONObject().put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_vpn_badge"))
            val bigIslandArea = JSONObject()
                .put("imageTextInfoLeft", JSONObject().put("type", 1).put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_vpn_badge")))
                .put("imageTextInfoRight", JSONObject().put("type", 2).put("textInfo", JSONObject().put("title", if (connecting) "..." else compactSpeed(downBps))))

            val paramIsland = JSONObject()
                .put("islandProperty", 1).put("islandPriority", 2).put("dismissIsland", false).put("needCloseAnimation", true)
                .put("highlightColor", accent).put("smallIslandArea", smallIslandArea).put("bigIslandArea", bigIslandArea)

            val ticker = if (connecting) "Connecting $name" else "$name • ${compactSpeed(downBps)}"
            val paramV2 = JSONObject()
                .put("protocol", 3).put("business", "vpn_tunnel").put("ticker", ticker)
                .put("updatable", true).put("enableFloat", shouldFloat).put("islandFirstFloat", false)
                .put("isShowNotification", true).put("showSmallIcon", false)
                .put("smallWindowInfo", JSONObject().put("smallWindowTarget", "${context.packageName}.MainActivity"))
                .put("highlightInfo", highlightInfo).put("actions", actionsArr).put("param_island", paramIsland)
            if (shouldFloat) paramV2.put("reopen", true)

            notification.extras.putString("miui.focus.param", JSONObject().put("param_v2", paramV2).toString())
            notification.extras.putString("miui.focus.ticker", ticker)
            notification.extras.putBundle("miui.focus.pics", picsBundle)
            notification.extras.putBundle("miui.focus.actions", actionsBundle)
        } catch (_: Throwable) {}
    }
}
