package com.prefree.batteryalert.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.prefree.batteryalert.alert.AlertDispatcher
import com.prefree.batteryalert.data.AlertConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 1) 재부팅 / 앱 업데이트 후 상시 감시 서비스 자동 재시작
 * 2) 서비스가 꺼져 있더라도 OS 기본 BATTERY_LOW(15%) 브로드캐스트 수신 시 즉시 메일/문자 발송
 */
class BatteryEventReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val store = AlertConfigStore.getInstance(appContext)
        val cfg = store.config.value
        if (!cfg.monitoringEnabled) return

        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                runCatching { BatteryMonitorService.start(appContext) }
            }
            Intent.ACTION_BATTERY_LOW -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val snap = AlertDispatcher.readCurrentBattery(appContext)
                        AlertDispatcher.evaluateAndNotifyIfNeeded(appContext, snap)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
