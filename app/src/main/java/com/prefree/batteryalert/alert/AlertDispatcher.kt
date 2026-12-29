package com.prefree.batteryalert.alert

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.prefree.batteryalert.MainActivity
import com.prefree.batteryalert.R
import com.prefree.batteryalert.data.AlertConfig
import com.prefree.batteryalert.data.AlertConfigStore
import com.prefree.batteryalert.data.BatterySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AlertDispatcher {

    private const val ALERT_CHANNEL_ID = "tablet_low_battery_alarm"
    private const val ALERT_NOTIFICATION_ID = 3001
    private const val FAILED_RETRY_COOLDOWN_MS = 3 * 60 * 1000L

    private val dispatchMutex = Mutex()

    fun readCurrentBattery(context: Context, intentOverride: Intent? = null): BatterySnapshot {
        val intent = intentOverride ?: context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ) ?: return BatterySnapshot()

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        return BatterySnapshot(
            levelPercent = pct,
            isCharging = charging,
            temperatureC = tempTenths / 10f
        )
    }

    fun supportsSms(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    fun hasSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * 배터리 상태를 평가하고 기준(예: 15% 이하) 도달 시 메일/문자 알림을 발송한다.
     */
    suspend fun evaluateAndNotifyIfNeeded(context: Context, snapshot: BatterySnapshot) {
        val appContext = context.applicationContext
        val store = AlertConfigStore.getInstance(appContext)
        store.updateBatterySnapshot(snapshot)

        if (snapshot.levelPercent !in 1..100) return

        dispatchMutex.withLock {
            val cfg = store.config.value
            if (!cfg.monitoringEnabled) return

            val lastMilestone = store.getLastNotifiedMilestone()
            val decision = BatteryTriggerPolicy.evaluate(
                levelPercent = snapshot.levelPercent,
                isCharging = snapshot.isCharging,
                thresholdPercent = cfg.thresholdPercent,
                extraReminders = cfg.extraReminders,
                lastNotifiedMilestone = lastMilestone
            )

            when (decision) {
                BatteryTriggerPolicy.Decision.None -> return
                BatteryTriggerPolicy.Decision.Reset -> {
                    store.setLastNotifiedMilestone(null)
                    store.setLastFailedRetryMs(0L)
                    val stamp = nowShort()
                    store.appendHistory("$stamp · 충전 회복(${snapshot.levelPercent}%) — 알림 상태 초기화됨")
                    return
                }
                is BatteryTriggerPolicy.Decision.Trigger -> {
                    // 직전 발송 실패 후 3분 쿨다운 동안은 연속 재시도 방지
                    val now = System.currentTimeMillis()
                    if (now - store.getLastFailedRetryMs() < FAILED_RETRY_COOLDOWN_MS) {
                        return
                    }

                    val result = sendLowBatteryAlertWithWake(
                        appContext = appContext,
                        cfg = cfg,
                        levelPercent = snapshot.levelPercent,
                        isFollowUp = decision.isFollowUp
                    )
                    if (result.deliveredAny) {
                        store.setLastNotifiedMilestone(decision.milestonePercent)
                        store.setLastFailedRetryMs(0L)
                    } else {
                        // Wi-Fi 일시 끊김 등으로 실패한 경우 다음 배터리 변화 시 재시도할 수 있게 마일스톤 미확정
                        store.setLastFailedRetryMs(now)
                    }
                    store.appendHistory("${nowShort()} · ${snapshot.levelPercent}% -> ${result.summary}")
                }
            }
        }
    }

    suspend fun sendTestEmail(context: Context, cfg: AlertConfig): Result<String> {
        val appContext = context.applicationContext
        val store = AlertConfigStore.getInstance(appContext)
        val bat = readCurrentBattery(appContext)
        val batText = if (bat.levelPercent >= 0) "${bat.levelPercent}%" else "확인 불가"
        val subject = "[배터리 알림이 테스트] ${cfg.deviceName} 메일 연동 확인"
        val body = buildString {
            append("[배터리 알림이 테스트 메일]\n")
            append("기기: ${cfg.deviceName}\n")
            append("현재 배터리: $batText (${if (bat.isCharging) "충전 중" else "방전 중"})\n")
            append("알림 기준: ${cfg.thresholdPercent}% 이하 시 자동 발송\n")
            append("시각: ${nowFull()}")
        }
        val res = sendEmailWithRetry(cfg, subject, body, maxAttempts = 1)
        return res.map {
            val msg = "테스트 메일 발송 완료 (${cfg.parsedEmailRecipients().joinToString(", ")})"
            store.appendHistory("${nowShort()} · $msg")
            msg
        }.onFailure { err ->
            store.appendHistory("${nowShort()} · 테스트 메일 실패: ${err.message}")
        }
    }

    suspend fun sendTestSms(context: Context, cfg: AlertConfig): Result<String> {
        val appContext = context.applicationContext
        val store = AlertConfigStore.getInstance(appContext)
        val bat = readCurrentBattery(appContext)
        val batText = if (bat.levelPercent >= 0) "${bat.levelPercent}%" else "확인 불가"
        val body = "[배터리 알림이 테스트] ${cfg.deviceName} 현재 $batText · ${cfg.thresholdPercent}% 이하 시 자동 문자 발송이 설정되었습니다."
        val res = sendSmsInternal(appContext, cfg, body)
        return res.map {
            val msg = "테스트 문자 발송 완료 (${cfg.parsedSmsRecipients().joinToString(", ")})"
            store.appendHistory("${nowShort()} · $msg")
            msg
        }.onFailure { err ->
            store.appendHistory("${nowShort()} · 테스트 문자 실패: ${err.message}")
        }
    }

    private data class DeliveryOutcome(
        val deliveredAny: Boolean,
        val summary: String
    )

    private suspend fun sendLowBatteryAlertWithWake(
        appContext: Context,
        cfg: AlertConfig,
        levelPercent: Int,
        isFollowUp: Boolean
    ): DeliveryOutcome {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BatteryAlert::AlertSendLock").apply {
            setReferenceCounted(false)
            runCatching { acquire(60_000L) }
        }
        val wifiLock = runCatching {
            val wm = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wm.createWifiLock(mode, "BatteryAlert::AlertWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        return try {
            val tag = if (isFollowUp) "[재알림] " else ""
            val subject = "${tag}[충전 필요] ${cfg.deviceName} 배터리 ${levelPercent}%"
            val body = buildString {
                append("${tag}${cfg.deviceName}의 배터리가 ${levelPercent}%입니다. 충전기를 연결해 주세요.\n")
                append("설정 기준: ${cfg.thresholdPercent}% 이하\n")
                append("시각: ${nowFull()}")
            }

            showHighPriorityNotification(appContext, subject, "${cfg.deviceName} 배터리 ${levelPercent}% · 충전이 필요합니다.")

            val logs = mutableListOf<String>()
            var deliveredAny = false

            if (cfg.emailEnabled) {
                val emailRes = sendEmailWithRetry(cfg, subject, body, maxAttempts = 3)
                if (emailRes.isSuccess) {
                    deliveredAny = true
                    logs.add("메일 성공(${cfg.parsedEmailRecipients().size}명)")
                } else {
                    logs.add("메일 실패(${emailRes.exceptionOrNull()?.message ?: "오류"})")
                }
            }

            if (cfg.smsEnabled) {
                val smsRes = sendSmsInternal(appContext, cfg, body)
                if (smsRes.isSuccess) {
                    deliveredAny = true
                    logs.add("문자 성공(${cfg.parsedSmsRecipients().size}명)")
                } else {
                    logs.add("문자 실패(${smsRes.exceptionOrNull()?.message ?: "오류"})")
                }
            }

            if (!cfg.emailEnabled && !cfg.smsEnabled) {
                deliveredAny = true
                logs.add("기기 알림만 표시(메일/문자 미설정)")
            }

            DeliveryOutcome(deliveredAny = deliveredAny, summary = logs.joinToString(" · "))
        } finally {
            runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
            runCatching { if (wakeLock.isHeld) wakeLock.release() }
        }
    }

    private suspend fun sendEmailWithRetry(
        cfg: AlertConfig,
        subject: String,
        body: String,
        maxAttempts: Int
    ): Result<Unit> {
        val recipients = cfg.parsedEmailRecipients()
        if (recipients.isEmpty()) return Result.failure(IllegalArgumentException("받는 메일 주소 없음"))
        if (cfg.smtpUser.isBlank()) return Result.failure(IllegalArgumentException("보내는 메일 계정 없음"))
        if (cfg.smtpPassword.isBlank()) return Result.failure(IllegalArgumentException("앱 비밀번호 없음"))

        val backoffsMs = listOf(0L, 5_000L, 12_000L)
        var lastErr: Throwable? = null
        for (attempt in 0 until maxAttempts.coerceAtLeast(1)) {
            val wait = backoffsMs.getOrElse(attempt) { 12_000L }
            if (wait > 0L) delay(wait)
            val res = runCatching {
                SmtpEmailClient.send(
                    SmtpEmailClient.Request(
                        host = cfg.smtpHost,
                        port = cfg.smtpPort,
                        username = cfg.smtpUser,
                        password = cfg.smtpPassword,
                        fromAddress = cfg.smtpUser,
                        toAddresses = recipients,
                        subject = subject,
                        body = body
                    )
                )
            }
            if (res.isSuccess) return Result.success(Unit)
            lastErr = res.exceptionOrNull()
        }
        return Result.failure(lastErr ?: IllegalStateException("메일 발송 실패"))
    }

    private suspend fun sendSmsInternal(
        appContext: Context,
        cfg: AlertConfig,
        message: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!supportsSms(appContext)) {
                error("Wi-Fi 전용 기기에서는 문자(SMS)를 보낼 수 없습니다.")
            }
            if (!hasSmsPermission(appContext)) {
                error("문자 발송 권한이 허용되지 않았습니다.")
            }
            val recipients = cfg.parsedSmsRecipients()
            require(recipients.isNotEmpty()) { "받는 전화번호를 입력해 주세요." }

            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            } ?: error("SMS 관리자를 사용할 수 없습니다.")

            for (number in recipients) {
                val parts = smsManager.divideMessage(message)
                if (parts.size > 1) {
                    smsManager.sendMultipartTextMessage(number, null, parts, null, null)
                } else {
                    smsManager.sendTextMessage(number, null, message, null, null)
                }
            }
        }
    }

    private fun showHighPriorityNotification(context: Context, title: String, body: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                ALERT_CHANNEL_ID,
                "배터리 충전 알림",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "태블릿 배터리가 15% 이하로 떨어지면 충전 알림을 표시합니다."
                enableVibration(true)
            }
            nm.createNotificationChannel(ch)
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { nm.notify(ALERT_NOTIFICATION_ID, notification) }
    }

    private fun nowShort(): String = SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(Date())
    private fun nowFull(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date())
}
