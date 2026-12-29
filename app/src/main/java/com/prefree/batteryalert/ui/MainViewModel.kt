package com.prefree.batteryalert.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prefree.batteryalert.alert.AlertDispatcher
import com.prefree.batteryalert.data.AlertConfig
import com.prefree.batteryalert.data.AlertConfigStore
import com.prefree.batteryalert.data.BatterySnapshot
import com.prefree.batteryalert.service.BatteryMonitorService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val config: AlertConfig = AlertConfig(),
    val battery: BatterySnapshot = BatterySnapshot(),
    val serviceRunning: Boolean = false,
    val history: List<String> = emptyList(),
    val supportsSms: Boolean = false,
    val hasSmsPermission: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val isSendingTest: Boolean = false,
    val snackbarMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val store = AlertConfigStore.getInstance(appContext)

    private val _uiState = MutableStateFlow(
        MainUiState(
            config = store.config.value,
            battery = AlertDispatcher.readCurrentBattery(appContext),
            serviceRunning = store.serviceRunning.value,
            history = store.history.value,
            supportsSms = AlertDispatcher.supportsSms(appContext),
            hasSmsPermission = AlertDispatcher.hasSmsPermission(appContext),
            ignoringBatteryOptimizations = AlertDispatcher.isIgnoringBatteryOptimizations(appContext)
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            store.config.collect { cfg -> _uiState.update { it.copy(config = cfg) } }
        }
        viewModelScope.launch {
            store.battery.collect { bat ->
                if (bat.levelPercent >= 0) {
                    _uiState.update { it.copy(battery = bat) }
                }
            }
        }
        viewModelScope.launch {
            store.serviceRunning.collect { running -> _uiState.update { it.copy(serviceRunning = running) } }
        }
        viewModelScope.launch {
            store.history.collect { list -> _uiState.update { it.copy(history = list) } }
        }

        // 앱을 열었을 때 상시 감시가 켜져 있으면 백그라운드 서비스가 확실히 돌도록 시작
        if (store.config.value.monitoringEnabled) {
            runCatching { BatteryMonitorService.start(appContext) }
        }
    }

    fun refreshSystemStatus() {
        _uiState.update {
            it.copy(
                battery = AlertDispatcher.readCurrentBattery(appContext),
                supportsSms = AlertDispatcher.supportsSms(appContext),
                hasSmsPermission = AlertDispatcher.hasSmsPermission(appContext),
                ignoringBatteryOptimizations = AlertDispatcher.isIgnoringBatteryOptimizations(appContext)
            )
        }
    }

    fun updateConfig(transform: (AlertConfig) -> AlertConfig) {
        val updated = transform(store.config.value)
        store.saveConfig(updated)
        if (updated.monitoringEnabled) {
            runCatching { BatteryMonitorService.start(appContext) }
        } else {
            BatteryMonitorService.stop(appContext)
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun sendTestEmail() {
        val cfg = store.config.value
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingTest = true) }
            val res = AlertDispatcher.sendTestEmail(appContext, cfg)
            _uiState.update {
                it.copy(
                    isSendingTest = false,
                    snackbarMessage = res.getOrElse { err -> "메일 실패: ${err.message}" }
                )
            }
        }
    }

    fun sendTestSms() {
        val cfg = store.config.value
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingTest = true) }
            val res = AlertDispatcher.sendTestSms(appContext, cfg)
            _uiState.update {
                it.copy(
                    isSendingTest = false,
                    hasSmsPermission = AlertDispatcher.hasSmsPermission(appContext),
                    snackbarMessage = res.getOrElse { err -> "문자 실패: ${err.message}" }
                )
            }
        }
    }
}
