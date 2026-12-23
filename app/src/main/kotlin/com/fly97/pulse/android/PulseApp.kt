package com.fly97.pulse.android

import android.app.Application
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.session.SessionStore
import kotlinx.coroutines.flow.MutableStateFlow

/** 应用级依赖容器与登录态。 */
class PulseApp : Application() {
    lateinit var sessionStore: SessionStore
        private set
    lateinit var api: PulseApi
        private set

    /** 顶层登录态：false 时显示登录页，true 时显示主界面。 */
    val authState = MutableStateFlow(false)

    /** 一次性提示（如登出时服务端撤销失败），登录页消费后清空。 */
    val notice = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        sessionStore = SessionStore(this)
        api = PulseApi(
            baseUrl = { sessionStore.serverUrl },
            credentials = { sessionStore.credentials() },
        )
    }
}
