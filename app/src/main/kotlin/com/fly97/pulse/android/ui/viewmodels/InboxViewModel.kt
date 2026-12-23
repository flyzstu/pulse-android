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
import com.fly97.pulse.android.data.cache.CachedPage
import com.fly97.pulse.android.data.cache.MessageCache
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.Stats
import com.fly97.pulse.android.data.realtime.RealtimeClient
import com.fly97.pulse.android.data.realtime.WsFrame
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InboxUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val messages: List<Message> = emptyList(),
    val hasMore: Boolean = false,
    val stats: Stats? = null,
    /** all | unread | read | archived */
    val filter: String = "all",
    val query: String = "",
    val error: String? = null,
    val expired: Boolean = false,
    val notice: String? = null,
)

/** 收件箱：列表、筛选、搜索、游标分页、统计、全部已读、离线缓存回退与实时刷新。 */
class InboxViewModel(
    private val api: PulseApi,
    private val cache: MessageCache,
    private val realtime: RealtimeClient,
) : ViewModel() {

    private val _state = MutableStateFlow(InboxUiState())
    val state: StateFlow<InboxUiState> = _state.asStateFlow()

    private var cursor: String? = null
    private var searchJob: Job? = null
    private var liveRefreshJob: Job? = null

    init {
        // 实时事件 → 合并去抖后整表刷新（含统计与缓存回写）。
        viewModelScope.launch {
            realtime.frames.collect { frame ->
                when (frame) {
                    is WsFrame.Event -> if (frame.type.startsWith("message.")) scheduleLiveRefresh()
                    is WsFrame.ResyncRequired -> scheduleLiveRefresh()
                    else -> Unit
                }
            }
        }
    }

    /** 进入前台：建立实时连接（客户端内部幂等，防重复连接）。 */
    fun onForeground() = realtime.connect()

    /** 离开前台/退出登录：断开连接并停止重连。 */
    fun onBackground() = realtime.disconnect()

    /** 连续事件 300ms 尾随去抖，只保留最后一次刷新。 */
    private fun scheduleLiveRefresh() {
        liveRefreshJob?.cancel()
        liveRefreshJob = viewModelScope.launch {
            delay(300)
            load(reset = true)
        }
    }

    fun load(reset: Boolean = true) {
        viewModelScope.launch {
            _state.update {
                when {
                    reset && it.messages.isEmpty() -> it.copy(loading = true, refreshing = false, error = null)
                    reset -> it.copy(loading = false, refreshing = true, error = null)
                    else -> it.copy(loadingMore = true)
                }
            }
            val status = _state.value.filter.takeIf { it != "all" }
            val query = _state.value.query.trim().takeIf { it.isNotEmpty() }
            // 请求发起时捕获隔离域；完成写缓存前若域已变化（切换/401/退出）则拒绝回写。
            val scope = cache.scope
            try {
                val page = api.fetchMessages(
                    status = status,
                    cursor = if (reset) null else cursor,
                    query = query,
                )
                cursor = page.nextCursor
                val merged = if (reset) page.messages else _state.value.messages + page.messages
                _state.update {
                    it.copy(
                        messages = merged,
                        hasMore = page.hasMore,
                        loading = false,
                        refreshing = false,
                        loadingMore = false,
                        error = null,
                    )
                }
                runCatching {
                    cache.savePage(
                        scope,
                        status,
                        query,
                        CachedPage(merged, page.nextCursor, page.hasMore, System.currentTimeMillis()),
                    )
                }
                if (reset) loadStats()
            } catch (e: PulseException) {
                _state.update { it.copy(loading = false, refreshing = false, loadingMore = false) }
                if (e is PulseHttpException && e.status == 401) {
                    handleError(e)
                } else if (reset) {
                    // 网络不可用时回退到本地缓存，保证列表可用。
                    val cached = runCatching { cache.loadPage(status, query) }.getOrNull()
                        ?.takeIf { it.messages.isNotEmpty() }
                    if (cached != null) {
                        cursor = null
                        val cachedStats = runCatching { cache.loadStats() }.getOrNull()
                        _state.update {
                            it.copy(
                                messages = cached.messages,
                                hasMore = false,
                                error = null,
                                stats = cachedStats?.stats ?: it.stats,
                                notice = "网络不可用，已显示本地缓存消息",
                            )
                        }
                    } else {
                        handleError(e)
                    }
                } else {
                    handleError(e)
                }
            }
        }
    }

    fun refresh() = load(reset = true)

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.refreshing || s.loadingMore || !s.hasMore) return
        load(reset = false)
    }

    fun setFilter(filter: String) {
        if (_state.value.filter == filter) return
        _state.update { it.copy(filter = filter) }
        load(reset = true)
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(400)
            load(reset = true)
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            try {
                val updated = api.markAllRead()
                _state.update {
                    it.copy(notice = if (updated > 0) "已将 $updated 条消息标为已读" else "没有未读消息")
                }
                load(reset = true)
            } catch (e: PulseException) {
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

    private fun loadStats() {
        viewModelScope.launch {
            val scope = cache.scope
            try {
                val stats = api.fetchStats()
                _state.update { it.copy(stats = stats) }
                runCatching { cache.saveStats(scope, stats) }
            } catch (e: PulseException) {
                // 统计失败不阻塞列表；只有 401 视为会话失效。
                if (e is PulseHttpException && e.status == 401) handleError(e)
            }
        }
    }

    private fun handleError(e: PulseException) {
        if (e is PulseHttpException && e.status == 401) {
            _state.update { it.copy(expired = true, loading = false, refreshing = false, loadingMore = false) }
        } else {
            _state.update { it.copy(error = e.userMessage()) }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PulseApp
                InboxViewModel(app.api, app.messageCache, app.realtime)
            }
        }
    }
}
