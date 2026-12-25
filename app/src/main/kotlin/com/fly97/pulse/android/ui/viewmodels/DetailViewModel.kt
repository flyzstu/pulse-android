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
import com.fly97.pulse.android.data.model.Reply
import com.fly97.pulse.android.data.prefs.PrefsStore
import com.fly97.pulse.android.data.realtime.RealtimeClient
import com.fly97.pulse.android.data.realtime.WsFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val message: Message? = null,
    val replies: List<Reply> = emptyList(),
    val repliesLoading: Boolean = false,
    val repliesHasMore: Boolean = false,
    val sendingReply: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val expired: Boolean = false,
    val working: Boolean = false,
    val deleted: Boolean = false,
)

/**
 * 消息详情：拉取、可选打开即标已读、状态切换、星标、删除、回复线程加载与实时发送。
 */
class DetailViewModel(
    private val api: PulseApi,
    private val prefsStore: PrefsStore,
    private val realtime: RealtimeClient,
    private val messageId: String,
) : ViewModel() {

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private var repliesCursor: String? = null
    private var suppressedAutoRead = false

    init {
        refresh()
        viewModelScope.launch {
            realtime.frames.collect { frame ->
                if (frame is WsFrame.Event &&
                    (frame.type == "message.replied" || frame.type == "message.updated")
                ) {
                    loadReplies(reset = true)
                }
            }
        }
    }

    fun refresh() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                var message = api.fetchMessage(messageId)
                _state.update { it.copy(loading = false, message = message) }
                loadReplies(reset = true)
                if (message.status == "unread" &&
                    prefsStore.state.value.markReadOnOpen &&
                    !suppressedAutoRead
                ) {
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

    fun loadReplies(reset: Boolean = true) {
        viewModelScope.launch {
            _state.update { it.copy(repliesLoading = true) }
            try {
                val page = api.fetchReplies(messageId, cursor = if (reset) null else repliesCursor)
                repliesCursor = page.nextCursor
                val merged = if (reset) page.replies else _state.value.replies + page.replies
                _state.update {
                    it.copy(
                        replies = merged,
                        repliesHasMore = page.hasMore,
                        repliesLoading = false,
                    )
                }
            } catch (e: PulseException) {
                _state.update { it.copy(repliesLoading = false) }
                if (e is PulseHttpException && e.status == 401) handleError(e)
            }
        }
    }

    fun sendReply(body: String, onSent: () -> Unit) {
        val text = body.trim()
        if (text.isEmpty() || _state.value.sendingReply) return
        _state.update { it.copy(sendingReply = true, error = null) }
        viewModelScope.launch {
            try {
                val created = api.createReply(messageId, text)
                _state.update {
                    it.copy(
                        sendingReply = false,
                        replies = it.replies + created,
                        notice = "回复已发送",
                    )
                }
                onSent()
            } catch (e: PulseException) {
                _state.update { it.copy(sendingReply = false) }
                handleError(e)
            }
        }
    }

    fun setStatus(status: String) {
        if (status == "unread") suppressedAutoRead = true
        runAction(
            successNotice = when (status) {
                "read" -> "已标为已读"
                "unread" -> "已标为未读"
                "archived" -> "已归档"
                else -> null
            },
        ) { api.updateMessage(messageId, status = status) }
    }

    fun toggleStar() {
        val current = _state.value.message ?: return
        val next = !current.starred
        runAction(successNotice = if (next) "已加星标" else "已取消星标") {
            api.updateMessage(messageId, starred = next)
        }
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

    fun showNotice(message: String) {
        _state.update { it.copy(notice = message) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    private fun runAction(successNotice: String? = null, block: suspend () -> Message) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = block()
                _state.update { it.copy(working = false, message = updated, notice = successNotice) }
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
                DetailViewModel(app.api, app.prefsStore, app.realtime, messageId)
            }
        }
    }
}
