package com.fly97.pulse.android.sms.ingest

import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.fly97.pulse.android.sms.SmsCoordinator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 挂载在常驻进程（如 PushSyncService）中的系统短信库监听：
 * 即使国产 ROM 拦截了三方静态 SMS_RECEIVED 广播，只要系统收件箱落库，
 * 也能在 1.2 秒防抖后实时扫出新短信并触发转发（由指纹 + systemSmsId 自动去重）。
 */
class SmsContentObserver(
    private val coordinator: SmsCoordinator,
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private var debounceJob: Job? = null

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        if (!coordinator.prefs.current.enabled) return
        debounceJob?.cancel()
        debounceJob = coordinator.scope.launch {
            delay(1_200L)
            coordinator.catchUpInbox(limit = 15, forceDirect = coordinator.prefs.current.directForward)
        }
    }
}
