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
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.Stats
import com.fly97.pulse.android.data.model.TagSummary
import com.fly97.pulse.android.data.prefs.PrefsStore
import com.fly97.pulse.android.data.prefs.ThemeMode
import com.fly97.pulse.android.data.realtime.RealtimeClient
import com.fly97.pulse.android.data.realtime.RealtimeStatus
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
    val channels: List<Channel> = emptyList(),
    val tags: List<TagSummary> = emptyList(),
    val hasMore: Boolean = false,
    val stats: Stats? = null,
    /** all | unread | starred | read | archived */
    val filter: String = "all",
    val channel: String = "all",
    val priority: String = "all",
    val tag: String = "all",
    val query: String = "",
    val error: String? = null,
    val expired: Boolean = false,
    val notice: String? = null,
)

/** 收件箱：列表、多维筛选（状态/星标/频道/优先级）、搜索、游标分页、统计、快捷操作、离线缓存与实时刷新。 */
class InboxViewModel(
    private val api: PulseApi,
    private val cache: MessageCache,
    private val realtime: RealtimeClient,
    private val prefsStore: PrefsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(InboxUiState())
    val state: StateFlow<InboxUiState> = _state.asStateFlow()

    val realtimeStatus: StateFlow<RealtimeStatus> = realtime.status

    private var cursor: String? = null
    private var searchJob: Job? = null
    private var liveRefreshJob: Job? = null

    init {
        viewModelScope.launch {
            realtime.frames.collect { frame ->
                when (frame) {
                    is WsFrame.Event -> if (frame.type.startsWith("message.")) scheduleLiveRefresh()
                    is WsFrame.ResyncRequired -> scheduleLiveRefresh()
                    else -> Unit
                }
            }
        }
        loadChannels()
        loadTags()
        syncServerTheme()
    }

    fun onForeground() = realtime.connect()

    fun onBackground() = realtime.disconnect()

    private fun scheduleLiveRefresh() {
        liveRefreshJob?.cancel()
        liveRefreshJob = viewModelScope.launch {
            delay(300)
            load(reset = true)
        }
    }

    private fun syncServerTheme() {
        viewModelScope.launch {
            runCatching { api.fetchSettings() }.getOrNull()?.let { settings ->
                prefsStore.setTheme(ThemeMode.fromWire(settings.theme))
            }
        }
    }

    fun loadChannels() {
        viewModelScope.launch {
            runCatching { api.fetchChannels() }.getOrNull()?.let { list ->
                _state.update { it.copy(channels = list) }
            }
        }
    }

    fun loadTags() {
        val ch = _state.value.channel.takeIf { it != "all" }
        viewModelScope.launch {
            runCatching { api.fetchTags(channel = ch) }.getOrNull()?.let { list ->
                _state.update { it.copy(tags = list) }
            }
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
            val s = _state.value
            val starredOnly = s.filter == "starred"
            val status = s.filter.takeIf { it != "all" && it != "starred" }
            val channel = s.channel.takeIf { it != "all" }
            val priority = s.priority.takeIf { it != "all" }
            val tag = s.tag.takeIf { it != "all" }
            val query = s.query.trim().takeIf { it.isNotEmpty() }
            val useCache = !starredOnly && channel == null && priority == null && tag == null
            val scope = cache.scope
            try {
                val page = api.fetchMessages(
                    status = status,
                    cursor = if (reset) null else cursor,
                    query = query,
                    starred = if (starredOnly) true else null,
                    channel = channel,
                    priority = priority,
                    tag = tag,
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
                if (useCache) {
                    runCatching {
                        cache.savePage(
                            scope,
                            status,
                            query,
                            CachedPage(merged, page.nextCursor, page.hasMore, System.currentTimeMillis()),
                        )
                    }
                }
                if (reset) {
                    loadStats()
                    loadChannels()
                    loadTags()
                }
            } catch (e: PulseException) {
                _state.update { it.copy(loading = false, refreshing = false, loadingMore = false) }
                if (e is PulseHttpException && e.status == 401) {
                    handleError(e)
                } else if (reset && useCache) {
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

    fun setAdvancedFilters(channel: String, priority: String) {
        val s = _state.value
        if (s.channel == channel && s.priority == priority) return
        _state.update { it.copy(channel = channel, priority = priority) }
        load(reset = true)
    }

    fun setTag(tag: String) {
        val next = if (_state.value.tag == tag) "all" else tag
        if (_state.value.tag == next) return
        _state.update { it.copy(tag = next) }
        load(reset = true)
    }

    fun applyChannelFilter(slug: String) {
        _state.update { it.copy(channel = slug, filter = "all", tag = "all") }
        load(reset = true)
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(350)
            load(reset = true)
        }
    }

    fun quickToggleRead(message: Message) {
        val nextStatus = if (message.status == "unread") "read" else "unread"
        viewModelScope.launch {
            try {
                api.updateMessage(message.id, status = nextStatus)
                _state.update {
                    it.copy(notice = if (nextStatus == "read") "已标为已读" else "已标为未读")
                }
                load(reset = true)
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    fun quickToggleStar(message: Message) {
        val nextStarred = !message.starred
        viewModelScope.launch {
            try {
                api.updateMessage(message.id, starred = nextStarred)
                _state.update {
                    it.copy(notice = if (nextStarred) "已加星标" else "已取消星标")
                }
                load(reset = true)
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    fun quickToggleArchive(message: Message) {
        val nextStatus = if (message.status == "archived") "unread" else "archived"
        viewModelScope.launch {
            try {
                api.updateMessage(message.id, status = nextStatus)
                _state.update {
                    it.copy(notice = if (nextStatus == "archived") "已归档" else "已恢复到收件箱")
                }
                load(reset = true)
            } catch (e: PulseException) {
                handleError(e)
            }
        }
    }

    fun markAllRead() {
        val s = _state.value
        viewModelScope.launch {
            try {
                val updated = api.markAllRead(
                    channel = s.channel.takeIf { it != "all" },
                    priority = s.priority.takeIf { it != "all" },
                    tag = s.tag.takeIf { it != "all" },
                )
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
                InboxViewModel(app.api, app.messageCache, app.realtime, app.prefsStore)
            }
        }
    }
}
