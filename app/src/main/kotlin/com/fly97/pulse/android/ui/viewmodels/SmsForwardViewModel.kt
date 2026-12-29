package com.fly97.pulse.android.ui.viewmodels

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.api.PulseException
import com.fly97.pulse.android.data.api.userMessage
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.sms.SmsCoordinator
import com.fly97.pulse.android.sms.core.DeviceSimOverview
import com.fly97.pulse.android.sms.core.SimHelper
import com.fly97.pulse.android.sms.data.SmsForwardConfig
import com.fly97.pulse.android.sms.data.SmsMessageEntity
import com.fly97.pulse.android.sms.data.SmsRuleEntity
import com.fly97.pulse.android.sms.data.SmsRuleType
import com.fly97.pulse.android.sms.shizuku.ShizukuHelper
import com.fly97.pulse.android.sms.shizuku.ShizukuState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SmsForwardUiState(
    val channels: List<Channel> = emptyList(),
    val simOverview: DeviceSimOverview? = null,
    val hasReceiveSms: Boolean = false,
    val hasReadSms: Boolean = false,
    val hasPhoneState: Boolean = false,
    val shizukuState: ShizukuState = ShizukuState.UNAVAILABLE,
    val working: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
)

class SmsForwardViewModel(
    private val appContext: Context,
    private val api: PulseApi,
    private val coordinator: SmsCoordinator,
) : ViewModel() {

    val config: StateFlow<SmsForwardConfig> = coordinator.prefs.state

    val messages: StateFlow<List<SmsMessageEntity>> = coordinator.messageDao.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val rules: StateFlow<List<SmsRuleEntity>> = coordinator.ruleDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _ui = MutableStateFlow(SmsForwardUiState())
    val ui: StateFlow<SmsForwardUiState> = _ui.asStateFlow()

    init {
        refreshEnvironment()
        loadChannels()
    }

    fun refreshEnvironment() {
        val receive = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED
        val read = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        _ui.update {
            it.copy(
                hasReceiveSms = receive,
                hasReadSms = read,
                hasPhoneState = phone,
                simOverview = SimHelper.getDeviceOverview(appContext),
                shizukuState = ShizukuHelper.currentState(),
            )
        }
    }

    fun loadChannels() {
        viewModelScope.launch {
            runCatching { api.fetchChannels() }.getOrNull()?.let { list ->
                _ui.update { it.copy(channels = list) }
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        if (enabled && !coordinator.prefs.current.tokenReady) {
            val preferred = _ui.value.channels.find { it.slug == "general" } ?: _ui.value.channels.firstOrNull()
            if (preferred != null) {
                bindChannel(preferred, enableAfterBind = true)
                return
            }
        }
        coordinator.setEnabled(enabled)
        _ui.update { it.copy(notice = if (enabled) "本机短信转发已开启" else "本机短信转发已暂停") }
    }

    fun bindChannel(channel: Channel, enableAfterBind: Boolean = false) {
        viewModelScope.launch {
            _ui.update { it.copy(working = true, error = null) }
            try {
                coordinator.bindChannel(channel)
                if (enableAfterBind) {
                    coordinator.setEnabled(true)
                }
                _ui.update {
                    it.copy(
                        working = false,
                        notice = "已绑定频道「${channel.name}」并铸造专属令牌",
                    )
                }
            } catch (e: PulseException) {
                _ui.update { it.copy(working = false, error = e.userMessage()) }
            } catch (e: Exception) {
                _ui.update { it.copy(working = false, error = e.message ?: "绑定频道失败") }
            }
        }
    }

    fun updateTagOptions(defaultTags: String, appendSimSlot: Boolean, appendOtp: Boolean) {
        coordinator.prefs.update {
            it.copy(
                defaultTags = defaultTags.trim(),
                appendSimSlotTag = appendSimSlot,
                appendOtpTag = appendOtp,
            )
        }
        _ui.update { it.copy(notice = "标签策略已保存") }
    }

    fun setForwardAll(value: Boolean) {
        coordinator.prefs.update { it.copy(forwardAll = value) }
    }

    fun setDirectForward(value: Boolean) {
        coordinator.prefs.update { it.copy(directForward = value) }
    }

    fun setCatchUpReplay(value: Boolean) {
        coordinator.prefs.update { it.copy(catchUpReplayEnabled = value) }
    }

    fun requestShizukuPermission() {
        val sent = ShizukuHelper.requestPermission()
        if (!sent) {
            _ui.update { it.copy(error = "未检测到运行中的 Shizuku 服务") }
        }
    }

    fun grantViaShizuku() {
        viewModelScope.launch {
            _ui.update { it.copy(working = true, error = null) }
            val result = ShizukuHelper.grantSmsPermissionsAndAppOps(appContext)
            refreshEnvironment()
            _ui.update {
                it.copy(
                    working = false,
                    notice = if (result.success) result.summary else null,
                    error = if (!result.success) result.summary else null,
                )
            }
        }
    }

    fun triggerCatchUpNow() {
        viewModelScope.launch {
            _ui.update { it.copy(working = true, error = null) }
            val res = coordinator.catchUpInbox(limit = 50, forceDirect = true)
            _ui.update {
                it.copy(
                    working = false,
                    notice = "回扫完成：扫描 ${res.scanned} 条，新增 ${res.inserted} 条，重入队 ${res.requeued} 条",
                )
            }
        }
    }

    fun deduplicate() {
        viewModelScope.launch {
            val removed = coordinator.deduplicateMessages()
            _ui.update { it.copy(notice = "已清理 $removed 条重复短信记录") }
        }
    }

    fun retryMessage(id: Long) {
        viewModelScope.launch {
            coordinator.retryMessage(id)
            _ui.update { it.copy(notice = "已重新触发转发") }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            coordinator.messageDao.clearAll()
            _ui.update { it.copy(notice = "已清空本地短信记录") }
        }
    }

    fun saveRule(
        existingId: Long,
        name: String,
        type: SmsRuleType,
        senderKeyword: String,
        contentKeyword: String,
        useRegex: Boolean,
        extraTags: String,
    ) {
        viewModelScope.launch {
            val entity = SmsRuleEntity(
                id = existingId,
                name = name.trim().ifBlank { "未命名规则" },
                type = type,
                enabled = true,
                senderKeyword = senderKeyword.trim(),
                contentKeyword = contentKeyword.trim(),
                useRegex = useRegex,
                extraTags = extraTags.trim(),
            )
            if (existingId > 0L) coordinator.ruleDao.update(entity) else coordinator.ruleDao.insert(entity)
            _ui.update { it.copy(notice = "规则已保存") }
        }
    }

    fun toggleRule(rule: SmsRuleEntity, enabled: Boolean) {
        viewModelScope.launch {
            coordinator.ruleDao.update(rule.copy(enabled = enabled))
        }
    }

    fun deleteRule(ruleId: Long) {
        viewModelScope.launch {
            coordinator.ruleDao.deleteById(ruleId)
            _ui.update { it.copy(notice = "规则已删除") }
        }
    }

    fun clearNotice() = _ui.update { it.copy(notice = null) }
    fun clearError() = _ui.update { it.copy(error = null) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PulseApp
                SmsForwardViewModel(app.applicationContext, app.api, app.smsCoordinator)
            }
        }
    }
}
