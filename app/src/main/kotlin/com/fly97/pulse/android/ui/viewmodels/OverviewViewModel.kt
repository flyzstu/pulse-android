package com.fly97.pulse.android.ui.viewmodels

import android.content.Context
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
import com.fly97.pulse.android.data.device.DeviceRegistrar
import com.fly97.pulse.android.data.device.FcmConnectionState
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.Stats
import com.fly97.pulse.android.data.prefs.LocalPrefs
import com.fly97.pulse.android.data.prefs.PrefsStore
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.data.realtime.RealtimeClient
import com.fly97.pulse.android.data.realtime.RealtimeStatus
import com.fly97.pulse.android.ui.isToday
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OverviewUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val stats: Stats? = null,
    val channels: List<Channel> = emptyList(),
    val recentMessages: List<Message> = emptyList(),
    val todayDisplay: String = "0",
    val pushConfigured: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val error: String? = null,
    val expired: Boolean = false,
)

class OverviewViewModel(
    private val api: PulseApi,
    private val realtime: RealtimeClient,
    private val deviceRegistrar: DeviceRegistrar,
    private val prefsStore: PrefsStore,
    private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(
        OverviewUiState(
            pushConfigured = PushManager.isConfigured(appContext),
            notificationsEnabled = PushManager.notificationsEnabled(appContext),
        ),
    )
    val state: StateFlow<OverviewUiState> = _state.asStateFlow()
    val realtimeStatus: StateFlow<RealtimeStatus> = realtime.status
    val fcmState: StateFlow<FcmConnectionState> = deviceRegistrar.fcmState
    val localPrefs: StateFlow<LocalPrefs> = prefsStore.state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = it.stats == null,
                    refreshing = it.stats != null,
                    error = null,
                    pushConfigured = PushManager.isConfigured(appContext),
                    notificationsEnabled = PushManager.notificationsEnabled(appContext),
                )
            }
            try {
                val statsDef = async { api.fetchStats() }
                val channelsDef = async { api.fetchChannels() }
                val messagesDef = async { api.fetchMessages(limit = 50) }

                val stats = statsDef.await()
                val channels = channelsDef.await()
                val page = messagesDef.await()
                val todayCount = page.messages.count { isToday(it.created_at) }
                val todayDisplay = if (todayCount == page.messages.size && page.hasMore) {
                    "$todayCount+"
                } else {
                    todayCount.toString()
                }
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        stats = stats,
                        channels = channels,
                        recentMessages = page.messages.take(6),
                        todayDisplay = todayDisplay,
                        error = null,
                    )
                }
            } catch (e: PulseException) {
                if (e is PulseHttpException && e.status == 401) {
                    _state.update { it.copy(loading = false, refreshing = false, expired = true) }
                } else {
                    _state.update { it.copy(loading = false, refreshing = false, error = e.userMessage()) }
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PulseApp
                OverviewViewModel(
                    app.api,
                    app.realtime,
                    app.deviceRegistrar,
                    app.prefsStore,
                    app.applicationContext,
                )
            }
        }
    }
}
