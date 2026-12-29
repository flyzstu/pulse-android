package com.fly97.pulse.android

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.cache.MessageCache
import com.fly97.pulse.android.data.device.DeviceRegistrar
import com.fly97.pulse.android.data.device.DeviceStore
import com.fly97.pulse.android.data.prefs.PrefsStore
import com.fly97.pulse.android.data.push.NotificationDeduper
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.data.push.PushRuntimeController
import com.fly97.pulse.android.data.realtime.RealtimeClient
import com.fly97.pulse.android.data.session.SessionStore
import com.fly97.pulse.android.sms.SmsCoordinator
import java.util.concurrent.atomic.AtomicInteger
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
    lateinit var notificationDeduper: NotificationDeduper
        private set
    lateinit var pushRuntimeController: PushRuntimeController
        private set
    lateinit var smsCoordinator: SmsCoordinator
        private set

    private val startedActivities = AtomicInteger(0)

    /** 应用当前是否处于前台（前台时不重复弹系统通知，只刷新列表）。 */
    val isInForeground: Boolean
        get() = startedActivities.get() > 0

    /** 顶层登录态：false 时显示登录页，true 时显示主界面。 */
    val authState = MutableStateFlow(false)

    /** 一次性提示（如登出时服务端撤销失败），登录页消费后清空。 */
    val notice = MutableStateFlow<String?>(null)

    /** 通知点击携带的消息 id，主界面导航消费后清空。 */
    val pendingMessageId = MutableStateFlow<String?>(null)

    /** 系统浏览器 SSO 回跳携带的一次性回跳码（pulse://auth/callback），登录页消费后清空。 */
    val pendingHandoffCode = MutableStateFlow<String?>(null)

    /** 应用级后台作用域（通知标读、WS 实时连接等）。 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 实时 WebSocket：带 8 秒 pong 死链超时与持久化游标接力。 */
    val realtime: RealtimeClient by lazy {
        RealtimeClient(
            baseUrl = { sessionStore.serverUrl },
            origin = { runCatching { PulseApi.originOf(sessionStore.serverUrl) }.getOrDefault("") },
            fetchTicket = { api.wsTicket().ticket },
            scope = appScope,
            pongTimeoutMs = RealtimeClient.DEFAULT_PONG_TIMEOUT_MS,
            loadInitialSequence = { notificationDeduper.lastSequence() },
            onSequenceAdvanced = { notificationDeduper.advanceSequence(it) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities.incrementAndGet()
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities.updateAndGet { (it - 1).coerceAtLeast(0) }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        sessionStore = SessionStore(this)
        messageCache = MessageCache(getSharedPreferences(MessageCache.PREFS_NAME, MODE_PRIVATE)) {
            sessionStore.cacheScope()
        }
        notificationDeduper = NotificationDeduper(
            prefs = getSharedPreferences(NotificationDeduper.PREFS_NAME, MODE_PRIVATE),
            scopeProvider = { sessionStore.cacheScope() },
        )
        api = PulseApi(
            baseUrl = { sessionStore.serverUrl },
            credentials = { sessionStore.credentials() },
        )
        deviceStore = DeviceStore(this)
        deviceRegistrar = DeviceRegistrar(this, api, deviceStore)
        prefsStore = PrefsStore(this)
        pushRuntimeController = PushRuntimeController(this)
        smsCoordinator = SmsCoordinator(
            appContext = this,
            api = api,
            sessionStore = sessionStore,
            deviceStore = deviceStore,
            notificationDeduper = notificationDeduper,
        )
        if (smsCoordinator.prefs.current.enabled) {
            smsCoordinator.scheduleCatchUp()
            smsCoordinator.scheduleCatchUpAlarm()
        }
        // Firebase 未配置时静默跳过，不影响启动。
        PushManager.initIfConfigured(this)
    }
}
