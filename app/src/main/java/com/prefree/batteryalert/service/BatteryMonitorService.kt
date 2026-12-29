package com.prefree.batteryalert.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.prefree.batteryalert.MainActivity
import com.prefree.batteryalert.R
import com.prefree.batteryalert.alert.AlertDispatcher
import com.prefree.batteryalert.data.AlertConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 평상시 WakeLock 없이 OS의 ACTION_BATTERY_CHANGED 브로드캐스트만 수신하는
 * 초저전력 상시 배터리 감시 포그라운드 서비스.
 */
class BatteryMonitorService : Service() {

    companion object {
        private const val CHANNEL_ID = "tablet_battery_monitor"
        private const val NOTIFICATION_ID = 101
        private const val ACTION_START = "com.prefree.batteryalert.START"
        private const val ACTION_STOP = "com.prefree.batteryalert.STOP"

        fun start(context: Context) {
            val intent = Intent(context, BatteryMonitorService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BatteryMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var receiverRegistered = false
    private var lastDisplayedPercent = -1
    private var lastDisplayedCharging: Boolean? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val snap = AlertDispatcher.readCurrentBattery(context, intent)
            if (snap.levelPercent != lastDisplayedPercent || snap.isCharging != lastDisplayedCharging) {
                lastDisplayedPercent = snap.levelPercent
                lastDisplayedCharging = snap.isCharging
                updateOngoingNotification(snap.levelPercent, snap.isCharging)
            }
            serviceScope.launch {
                AlertDispatcher.evaluateAndNotifyIfNeeded(applicationContext, snap)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val snap = AlertDispatcher.readCurrentBattery(this)
        lastDisplayedPercent = snap.levelPercent
        lastDisplayedCharging = snap.isCharging
        val notification = buildOngoingNotification(snap.levelPercent, snap.isCharging)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            registerReceiver(batteryReceiver, filter)
            receiverRegistered = true
        }

        AlertConfigStore.getInstance(applicationContext).updateServiceRunning(true)
        serviceScope.launch {
            AlertDispatcher.evaluateAndNotifyIfNeeded(applicationContext, snap)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(batteryReceiver) }
            receiverRegistered = false
        }
        AlertConfigStore.getInstance(applicationContext).updateServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun updateOngoingNotification(percent: Int, charging: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIFICATION_ID, buildOngoingNotification(percent, charging)) }
    }

    private fun buildOngoingNotification(percent: Int, charging: Boolean): Notification {
        ensureChannel()
        val cfg = AlertConfigStore.getInstance(applicationContext).config.value
        val pctText = if (percent >= 0) "${percent}%" else "--%"
        val stateText = if (charging) "충전 중" else "대기 감시 중"
        val channelText = buildList {
            if (cfg.emailEnabled) add("메일")
            if (cfg.smsEnabled) add("문자")
        }.joinToString("+").ifBlank { "기기 알림" }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("배터리 감시 중 ($pctText · $stateText)")
            .setContentText("${cfg.thresholdPercent}% 이하 도달 시 $channelText 자동 발송")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "배터리 상시 감시",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "태블릿 배터리가 15% 이하인지 백그라운드에서 저전력으로 감시합니다."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }
}
