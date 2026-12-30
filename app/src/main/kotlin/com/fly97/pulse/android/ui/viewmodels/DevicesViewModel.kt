package com.fly97.pulse.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.api.PulseException
import com.fly97.pulse.android.data.api.PulseHttpException
import com.fly97.pulse.android.data.api.userMessage
import com.fly97.pulse.android.data.device.DeviceStore
import com.fly97.pulse.android.data.model.DeviceRecord
import com.fly97.pulse.android.data.model.TagSummary
import com.fly97.pulse.android.data.model.UpdateDeviceRequest
import com.fly97.pulse.android.sms.core.RuleMatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DevicesUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val devices: List<DeviceRecord> = emptyList(),
    val availableTags: List<TagSummary> = emptyList(),
    val currentInstallationId: String = "",
    val working: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val expired: Boolean = false,
)

class DevicesViewModel(
    private val api: PulseApi,
    private val deviceStore: DeviceStore,
) : ViewModel() {

    private val _state = MutableStateFlow(
        DevicesUiState(currentInstallationId = deviceStore.installationId),
    )
    val state: StateFlow<DevicesUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = it.devices.isEmpty(),
                    refreshing = it.devices.isNotEmpty(),
                    error = null,
                )
            }
            try {
                val list = api.fetchDevices()
                val tags = runCatching { api.fetchTags() }.getOrDefault(emptyList())
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        devices = list,
                        availableTags = tags,
                        currentInstallationId = deviceStore.installationId,
                    )
                }
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    fun updateDevice(
        deviceId: String,
        name: String,
        identifier: String,
        minPriority: String,
        mutedTagsRaw: String,
        onDone: () -> Unit,
    ) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                api.updateDevice(
                    deviceId,
                    UpdateDeviceRequest(
                        name = name.trim().takeIf { it.isNotEmpty() },
                        identifier = identifier.trim().takeIf { it.isNotEmpty() },
                        min_priority = minPriority,
                        muted_tags = RuleMatcher.parseTags(mutedTagsRaw),
                    ),
                )
                _state.update { it.copy(working = false, notice = "设备配置已保存") }
                refresh()
                onDone()
            } catch (e: PulseException) {
                _state.update { it.copy(working = false) }
                handleError(e)
            }
        }
    }

    fun testDevice(device: DeviceRecord) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                val result = api.testDevice(device.id)
                _state.update {
                    if (result.success) {
                        it.copy(working = false, notice = result.message.ifBlank { "已发送测试推送" })
                    } else {
                        it.copy(working = false, error = result.message.ifBlank { "测试推送失败" })
                    }
                }
            } catch (e: PulseException) {
                _state.update { it.copy(working = false) }
                handleError(e)
            }
        }
    }

    fun revokeDevice(device: DeviceRecord) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                api.revokeDevice(device.id)
                _state.update { it.copy(working = false, notice = "${device.name} 已撤销") }
                refresh()
            } catch (e: PulseException) {
                _state.update { it.copy(working = false) }
                handleError(e)
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    private fun handleError(e: PulseException) {
        if (e is PulseHttpException && e.status == 401) {
            _state.update { it.copy(loading = false, refreshing = false, expired = true) }
        } else {
            _state.update { it.copy(loading = false, refreshing = false, error = e.userMessage()) }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PulseApp
                DevicesViewModel(app.api, app.deviceStore)
            }
        }
    }
}
