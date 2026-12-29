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
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.model.ChannelDestination
import com.fly97.pulse.android.data.model.ChannelToken
import com.fly97.pulse.android.data.model.CreateChannelDestinationRequest
import com.fly97.pulse.android.data.model.CreateChannelRequest
import com.fly97.pulse.android.data.model.CreateChannelTokenRequest
import com.fly97.pulse.android.data.model.CreatedChannelToken
import com.fly97.pulse.android.data.model.DeviceRecord
import com.fly97.pulse.android.data.model.MergeChannelRequest
import com.fly97.pulse.android.data.model.UpdateChannelDestinationRequest
import com.fly97.pulse.android.data.model.UpdateChannelRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

data class ChannelsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val channels: List<Channel> = emptyList(),
    val devices: List<DeviceRecord> = emptyList(),
    val selectedChannel: Channel? = null,
    val detailLoading: Boolean = false,
    val tokens: List<ChannelToken> = emptyList(),
    val destinations: List<ChannelDestination> = emptyList(),
    /** 新签发或轮换后的明文令牌，仅展示一次。 */
    val revealedToken: CreatedChannelToken? = null,
    val working: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val expired: Boolean = false,
)

class ChannelsViewModel(private val api: PulseApi) : ViewModel() {

    private val _state = MutableStateFlow(ChannelsUiState())
    val state: StateFlow<ChannelsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = it.channels.isEmpty(),
                    refreshing = it.channels.isNotEmpty(),
                    error = null,
                )
            }
            try {
                val channelsDef = async { api.fetchChannels() }
                val devicesDef = async { runCatching { api.fetchDevices() }.getOrDefault(emptyList()) }
                val channels = channelsDef.await()
                val devices = devicesDef.await()
                val currentSelected = _state.value.selectedChannel?.id?.let { id ->
                    channels.find { it.id == id }
                }
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        channels = channels,
                        devices = devices,
                        selectedChannel = currentSelected,
                    )
                }
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    fun openChannel(channel: Channel) {
        _state.update {
            it.copy(
                selectedChannel = channel,
                detailLoading = true,
                tokens = emptyList(),
                destinations = emptyList(),
            )
        }
        loadChannelDetail(channel.id)
    }

    fun closeChannel() {
        _state.update { it.copy(selectedChannel = null) }
    }

    private fun loadChannelDetail(channelId: String) {
        viewModelScope.launch {
            _state.update { it.copy(detailLoading = true) }
            try {
                val detailDef = async { api.fetchChannel(channelId) }
                val tokensDef = async { api.fetchChannelTokens(channelId) }
                val detail = detailDef.await()
                val tokens = tokensDef.await()
                _state.update {
                    it.copy(
                        detailLoading = false,
                        selectedChannel = detail.channel,
                        destinations = detail.destinations,
                        tokens = tokens,
                    )
                }
            } catch (e: PulseException) {
                _state.update { it.copy(detailLoading = false) }
                handleError(e)
            }
        }
    }

    fun createChannel(
        slug: String,
        name: String,
        description: String,
        pushEnabled: Boolean,
        pushScope: String,
        pushDeviceIds: List<String>,
        issueDefaultToken: Boolean,
        onDone: () -> Unit,
    ) {
        runWorking {
            val detail = api.createChannel(
                CreateChannelRequest(
                    slug = slug.trim(),
                    name = name.trim(),
                    description = description.trim().takeIf { it.isNotEmpty() },
                    push_enabled = pushEnabled,
                    push_scope = pushScope,
                    push_device_ids = if (pushScope == "selected") pushDeviceIds else null,
                    issue_token = if (issueDefaultToken) CreateChannelTokenRequest(label = "default") else null,
                ),
            )
            _state.update {
                it.copy(
                    revealedToken = detail.token,
                    notice = "频道 ${detail.channel.name} 已创建",
                )
            }
            refresh()
            onDone()
        }
    }

    fun updateChannel(
        channelId: String,
        name: String,
        description: String,
        pushEnabled: Boolean,
        pushScope: String,
        pushDeviceIds: List<String>,
        onDone: () -> Unit,
    ) {
        runWorking {
            val detail = api.updateChannel(
                channelId,
                UpdateChannelRequest(
                    name = name.trim(),
                    description = description.trim(),
                    push_enabled = pushEnabled,
                    push_scope = pushScope,
                    push_device_ids = if (pushScope == "selected") pushDeviceIds else emptyList(),
                ),
            )
            _state.update {
                it.copy(
                    selectedChannel = detail.channel,
                    destinations = detail.destinations,
                    notice = "频道 ${detail.channel.name} 已更新",
                )
            }
            refresh()
            onDone()
        }
    }

    fun deleteChannel(channel: Channel) {
        runWorking {
            api.deleteChannel(channel.id)
            _state.update {
                it.copy(
                    selectedChannel = if (it.selectedChannel?.id == channel.id) null else it.selectedChannel,
                    notice = "频道 ${channel.name} 已删除",
                )
            }
            refresh()
        }
    }

    fun mergeChannel(
        source: Channel,
        targetChannelId: String,
        addTag: String,
        moveTokens: Boolean,
        deleteSource: Boolean,
        onDone: () -> Unit,
    ) {
        runWorking {
            val res = api.mergeChannel(
                source.id,
                MergeChannelRequest(
                    target_channel_id = targetChannelId,
                    add_tag = addTag.trim(),
                    move_tokens = moveTokens,
                    delete_source = source.slug != "general" && deleteSource,
                ),
            )
            _state.update {
                it.copy(
                    selectedChannel = if (it.selectedChannel?.id == source.id) null else it.selectedChannel,
                    notice = "已将 ${res.moved_messages} 条消息合并至 ${res.target_channel_slug}",
                )
            }
            refresh()
            onDone()
        }
    }

    fun issueToken(channelId: String, label: String) {
        runWorking {
            val created = api.createChannelToken(channelId, label.trim().takeIf { it.isNotEmpty() })
            _state.update { it.copy(revealedToken = created, notice = "已签发新令牌") }
            loadChannelDetail(channelId)
            refresh()
        }
    }

    fun rotateToken(channelId: String, tokenId: String) {
        runWorking {
            val rotated = api.rotateChannelToken(channelId, tokenId)
            _state.update { it.copy(revealedToken = rotated, notice = "令牌已轮换") }
            loadChannelDetail(channelId)
        }
    }

    fun revokeToken(channelId: String, tokenId: String) {
        runWorking {
            api.revokeChannelToken(channelId, tokenId)
            _state.update { it.copy(notice = "令牌已撤销") }
            loadChannelDetail(channelId)
            refresh()
        }
    }

    fun createDestination(
        channelId: String,
        name: String,
        type: String,
        enabled: Boolean,
        minPriority: String,
        config: JsonObject,
        onDone: () -> Unit,
    ) {
        runWorking {
            api.createChannelDestination(
                channelId,
                CreateChannelDestinationRequest(
                    name = name.trim().takeIf { it.isNotEmpty() },
                    type = type,
                    enabled = enabled,
                    config = config,
                    min_priority = minPriority,
                ),
            )
            _state.update { it.copy(notice = "推送目标已添加") }
            loadChannelDetail(channelId)
            refresh()
            onDone()
        }
    }

    fun toggleDestination(channelId: String, dest: ChannelDestination) {
        runWorking {
            api.updateChannelDestination(
                channelId,
                dest.id,
                UpdateChannelDestinationRequest(enabled = !dest.enabled),
            )
            loadChannelDetail(channelId)
        }
    }

    fun deleteDestination(channelId: String, destinationId: String) {
        runWorking {
            api.deleteChannelDestination(channelId, destinationId)
            _state.update { it.copy(notice = "推送目标已删除") }
            loadChannelDetail(channelId)
            refresh()
        }
    }

    fun testDestination(channelId: String, destinationId: String) {
        runWorking {
            val result = api.testChannelDestination(channelId, destinationId)
            _state.update {
                if (result.success) {
                    it.copy(notice = result.message.ifBlank { "测试通知已发送" })
                } else {
                    it.copy(error = result.message.ifBlank { "测试发送失败" })
                }
            }
        }
    }

    fun dismissRevealedToken() {
        _state.update { it.copy(revealedToken = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun showNotice(message: String) {
        _state.update { it.copy(notice = message) }
    }

    private fun runWorking(block: suspend () -> Unit) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                block()
                _state.update { it.copy(working = false) }
            } catch (e: PulseException) {
                _state.update { it.copy(working = false) }
                handleError(e)
            }
        }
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
                ChannelsViewModel(app.api)
            }
        }
    }
}
