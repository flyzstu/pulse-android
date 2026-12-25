package com.fly97.pulse.android

import android.app.Application
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.cache.MessageCache
import com.fly97.pulse.android.data.device.DeviceRegistrar
import com.fly97.pulse.android.data.device.DeviceStore
import com.fly97.pulse.android.data.prefs.PrefsStore
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.data.realtime.RealtimeClient
import com.fly97.pulse.android.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/** 应用级依赖容器与登录态。 */
class PulseApp : Application() {
    lateinit var sessionStore: SessionStore
        private set
    lateinit var api: PulseApi
        private set
    lateinit var messageCache: MessageCache
        private set
    lateinit var deviceStore: DeviceStore
        private set
    lateinit var deviceRegistrar: DeviceRegistrar
        private set
    lateinit var prefsStore: PrefsStore
        private set

    /** 顶层登录态：false 时显示登录页，true 时显示主界面。 */
    val authState = MutableStateFlow(false)

    /** 一次性提示（如登出时服务端撤销失败），登录页消费后清空。 */
    val notice = MutableStateFlow<String?>(null)

    /** 通知点击携带的消息 id，主界面导航消费后清空。 */
    val pendingMessageId = MutableStateFlow<String?>(null)

    /** 系统浏览器 SSO 回跳携带的一次性回跳码（pulse://auth/callback），登录页消费后清空。 */
    val pendingHandoffCode = MutableStateFlow<String?>(null)

    /** 应用级后台作用域（通知标读等一次性任务）。 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 实时 WebSocket：前台收件箱连接，退出登录/离开前台断开。 */
    val realtime: RealtimeClient by lazy {
        RealtimeClient(
            baseUrl = { sessionStore.serverUrl },
            origin = { runCatching { PulseApi.originOf(sessionStore.serverUrl) }.getOrDefault("") },
            fetchTicket = { api.wsTicket().ticket },
            scope = appScope,
        )
    }

    override fun onCreate() {
        super.onCreate()
        sessionStore = SessionStore(this)
        messageCache = MessageCache(getSharedPreferences(MessageCache.PREFS_NAME, MODE_PRIVATE)) {
            sessionStore.cacheScope()
        }
        api = PulseApi(
            baseUrl = { sessionStore.serverUrl },
            credentials = { sessionStore.credentials() },
        )
        deviceStore = DeviceStore(this)
        deviceRegistrar = DeviceRegistrar(this, api, deviceStore)
        prefsStore = PrefsStore(this)
        // Firebase 未配置时静默跳过，不影响启动。
        PushManager.initIfConfigured(this)
    }
}
