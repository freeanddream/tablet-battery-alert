package com.prefree.batteryalert.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AlertConfig(
    val monitoringEnabled: Boolean = true,
    val deviceName: String = defaultDeviceLabel(),
    val thresholdPercent: Int = 15,
    val extraReminders: Boolean = true,
    val emailEnabled: Boolean = true,
    val emailTo: String = "",
    val smtpHost: String = "smtp.gmail.com",
    val smtpPort: Int = 465,
    val smtpUser: String = "",
    val smtpPassword: String = "",
    val smsEnabled: Boolean = false,
    val smsRecipients: String = ""
) {
    fun parsedSmsRecipients(): List<String> =
        smsRecipients
            .split(',', ';', '\n')
            .map { it.trim().replace(" ", "") }
            .filter { it.isNotBlank() }

    fun parsedEmailRecipients(): List<String> =
        emailTo
            .split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }

    val hasValidEmail: Boolean
        get() = emailEnabled &&
            parsedEmailRecipients().isNotEmpty() &&
            smtpUser.isNotBlank() &&
            smtpPassword.isNotBlank()

    val hasValidSms: Boolean
        get() = smsEnabled && parsedSmsRecipients().isNotEmpty()

    val hasAnyDeliveryChannel: Boolean
        get() = hasValidEmail || hasValidSms

    companion object {
        fun defaultDeviceLabel(): String {
            val model = Build.MODEL?.trim().orEmpty()
            return if (model.isBlank()) "내 태블릿" else model
        }
    }
}

data class BatterySnapshot(
    val levelPercent: Int = -1,
    val isCharging: Boolean = false,
    val temperatureC: Float = 0f
)

class AlertConfigStore private constructor(appContext: Context) {

    companion object {
        private const val PREFS_NAME = "tablet_battery_alert_prefs"
        private const val KEY_HISTORY = "alert_history_lines"
        private const val KEY_LAST_MILESTONE = "last_notified_milestone"
        private const val KEY_LAST_RETRY_MS = "last_failed_retry_ms"

        @Volatile
        private var instance: AlertConfigStore? = null

        fun getInstance(context: Context): AlertConfigStore {
            return instance ?: synchronized(this) {
                instance ?: AlertConfigStore(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(readConfigFromPrefs())
    val config: StateFlow<AlertConfig> = _config.asStateFlow()

    private val _history = MutableStateFlow(readHistoryFromPrefs())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private val _battery = MutableStateFlow(BatterySnapshot())
    val battery: StateFlow<BatterySnapshot> = _battery.asStateFlow()

    fun updateServiceRunning(running: Boolean) {
        _serviceRunning.value = running
    }

    fun updateBatterySnapshot(snapshot: BatterySnapshot) {
        _battery.value = snapshot
    }

    fun saveConfig(newConfig: AlertConfig) {
        prefs.edit()
            .putBoolean("monitoring_enabled", newConfig.monitoringEnabled)
            .putString("device_name", newConfig.deviceName.trim().ifBlank { AlertConfig.defaultDeviceLabel() })
            .putInt("threshold_percent", newConfig.thresholdPercent.coerceIn(5, 50))
            .putBoolean("extra_reminders", newConfig.extraReminders)
            .putBoolean("email_enabled", newConfig.emailEnabled)
            .putString("email_to", newConfig.emailTo.trim())
            .putString("smtp_host", newConfig.smtpHost.trim().ifBlank { "smtp.gmail.com" })
            .putInt("smtp_port", newConfig.smtpPort)
            .putString("smtp_user", newConfig.smtpUser.trim())
            .putString("smtp_password", newConfig.smtpPassword)
            .putBoolean("sms_enabled", newConfig.smsEnabled)
            .putString("sms_recipients", newConfig.smsRecipients.trim())
            .apply()
        _config.value = readConfigFromPrefs()
    }

    fun getLastNotifiedMilestone(): Int? {
        val raw = prefs.getInt(KEY_LAST_MILESTONE, -1)
        return if (raw > 0) raw else null
    }

    fun setLastNotifiedMilestone(milestone: Int?) {
        prefs.edit().putInt(KEY_LAST_MILESTONE, milestone ?: -1).apply()
    }

    fun getLastFailedRetryMs(): Long = prefs.getLong(KEY_LAST_RETRY_MS, 0L)

    fun setLastFailedRetryMs(ts: Long) {
        prefs.edit().putLong(KEY_LAST_RETRY_MS, ts).apply()
    }

    fun appendHistory(entry: String) {
        val updated = (listOf(entry) + readHistoryFromPrefs()).take(10)
        prefs.edit().putString(KEY_HISTORY, updated.joinToString("\n")).apply()
        _history.value = updated
    }

    private fun readConfigFromPrefs(): AlertConfig = AlertConfig(
        monitoringEnabled = prefs.getBoolean("monitoring_enabled", true),
        deviceName = prefs.getString("device_name", null)?.takeIf { it.isNotBlank() }
            ?: AlertConfig.defaultDeviceLabel(),
        thresholdPercent = prefs.getInt("threshold_percent", 15).coerceIn(5, 50),
        extraReminders = prefs.getBoolean("extra_reminders", true),
        emailEnabled = prefs.getBoolean("email_enabled", true),
        emailTo = prefs.getString("email_to", "").orEmpty(),
        smtpHost = prefs.getString("smtp_host", "smtp.gmail.com").orEmpty().ifBlank { "smtp.gmail.com" },
        smtpPort = prefs.getInt("smtp_port", 465),
        smtpUser = prefs.getString("smtp_user", "").orEmpty(),
        smtpPassword = prefs.getString("smtp_password", "").orEmpty(),
        smsEnabled = prefs.getBoolean("sms_enabled", false),
        smsRecipients = prefs.getString("sms_recipients", "").orEmpty()
    )

    private fun readHistoryFromPrefs(): List<String> =
        prefs.getString(KEY_HISTORY, "")
            .orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
}
