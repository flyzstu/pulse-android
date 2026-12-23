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
import com.fly97.pulse.android.data.model.Message
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val message: Message? = null,
    val error: String? = null,
    val expired: Boolean = false,
    val working: Boolean = false,
    val deleted: Boolean = false,
)

/**
 * 消息详情：拉取、打开即标已读（已读同步）、状态切换、星标、删除。
 * 所有写操作走 PATCH / DELETE，携带 Origin + CSRF。
 */
class DetailViewModel(
    private val api: PulseApi,
    private val messageId: String,
) : ViewModel() {

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                var message = api.fetchMessage(messageId)
                _state.update { it.copy(loading = false, message = message) }
                if (message.status == "unread") {
                    // 打开即标为已读，与服务端同步。
                    try {
                        message = api.updateMessage(messageId, status = "read")
                        _state.update { it.copy(message = message) }
                    } catch (e: PulseException) {
                        handleError(e)
                    }
                }
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    fun setStatus(status: String) {
        runAction { api.updateMessage(messageId, status = status) }
    }

    fun toggleStar() {
        val current = _state.value.message ?: return
        runAction { api.updateMessage(messageId, starred = !current.starred) }
    }

    fun delete() {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                api.deleteMessage(messageId)
                _state.update { it.copy(working = false, deleted = true) }
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun runAction(block: suspend () -> Message) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = block()
                _state.update { it.copy(working = false, message = updated) }
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    private fun handleError(e: PulseException) {
        if (e is PulseHttpException && e.status == 401) {
            _state.update { it.copy(expired = true, loading = false, working = false) }
        } else {
            _state.update { it.copy(error = e.userMessage(), loading = false, working = false) }
        }
    }

    companion object {
        fun factory(messageId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PulseApp
                DetailViewModel(app.api, messageId)
            }
        }
    }
}
