package com.fly97.pulse.android.data.push

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fly97.pulse.android.MainActivity
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.R
import com.fly97.pulse.android.data.prefs.PushMode
import com.fly97.pulse.android.data.realtime.RealtimeStatus
import com.fly97.pulse.android.data.realtime.WsFrame
import com.fly97.pulse.android.sms.ingest.SmsContentObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 弱网 / 无 FCM 省电型后台长连接保活服务：
 * - 挂 `IMPORTANCE_MIN` 静默折叠常驻通知（Android 14+ `remoteMessaging` 类型）；
 * - 亮屏使用服务端 30s 协程心跳；熄屏切换为 `AlarmManager.setAndAllowWhileIdle` 定时唤醒
 *   （Wi-Fi 150s / 蜂窝 120s，均严格低于 Traefik 180s 空闲超时），仅收发包瞬间短持 WakeLock；
 * - 监听 `ConnectivityManager.NetworkCallback`：Wi-Fi ↔ 5G 切换或网络恢复时立刻清零退避重连；
 * - 收到 `message.created` 时经 [NotificationDeduper] 去重后弹出系统通知（与 FCM 绝不重复）。
 */
class PushSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var statusJob: Job? = null
    private var framesJob: Job? = null

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetworkHandle: Long? = null
    private var smsContentObserver: SmsContentObserver? = null

    @Volatile
    private var onWifi: Boolean = true

    @Volatile
    private var screenOn: Boolean = true

    /** 蜂窝网自适应退避状态：连续 ping 失败下探至 60s，连续稳定 3 次恢复 120s。 */
    @Volatile
    private var cellularHeartbeatMs: Long = CELLULAR_HEARTBEAT_MS

    @Volatile
    private var stablePongStreak: Int = 0

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    cancelHeartbeatAlarm()
                    appOrNull()?.realtime?.setExternalHeartbeatMode(false)
                }

                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    appOrNull()?.realtime?.setExternalHeartbeatMode(true)
                    scheduleNextHeartbeatAlarm()
                }

                ACTION_HEARTBEAT_ALARM -> {
                    handleAlarmHeartbeat()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        PushManager.ensureBackgroundSyncChannel(this)

        val pm = getSystemService(PowerManager::class.java)
        screenOn = pm?.isInteractive ?: true

        startForegroundCompat(buildOngoingNotification(RealtimeStatus.CONNECTING))

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(ACTION_HEARTBEAT_ALARM)
        }
        ContextCompat.registerReceiver(this, systemReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        registerNetworkWatcher()
        registerSmsObserver()
        startObservingRealtime()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = appOrNull()
        if (app == null ||
            !app.sessionStore.hasSession() ||
            app.prefsStore.state.value.pushMode != PushMode.HYBRID
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        app.realtime.setExternalHeartbeatMode(!screenOn)
        app.realtime.connect()
        if (!screenOn) scheduleNextHeartbeatAlarm()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        cancelHeartbeatAlarm()
        runCatching { unregisterReceiver(systemReceiver) }
        unregisterNetworkWatcher()
        unregisterSmsObserver()
        statusJob?.cancel()
        framesJob?.cancel()
        val app = appOrNull()
        app?.realtime?.setExternalHeartbeatMode(false)
        if (app != null && !app.isInForeground) {
            app.realtime.disconnect()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun appOrNull(): PulseApp? = applicationContext as? PulseApp

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ONGOING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING,
            )
        } else {
            startForeground(ONGOING_NOTIFICATION_ID, notification)
        }
    }

    private fun buildOngoingNotification(status: RealtimeStatus): Notification {
        val text = when (status) {
            RealtimeStatus.CONNECTED -> if (onWifi) "实时连接中（Wi-Fi 省电长心跳）" else "实时连接中（蜂窝省电长心跳）"
            RealtimeStatus.CONNECTING -> "正在连接 Pulse 服务器…"
            RealtimeStatus.BACKOFF -> "弱网重连中，有网后自动补齐消息…"
            RealtimeStatus.IDLE -> "后台同步待命"
        }
        val tapIntent = PendingIntent.getActivity(
            this,
            ONGOING_NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, PushManager.BG_SYNC_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Pulse 后台接收")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(tapIntent)
            .build()
    }

    private fun updateOngoingNotification(status: RealtimeStatus) {
        if (!PushManager.notificationsEnabled(this)) return
        runCatching {
            NotificationManagerCompat.from(this).notify(
                ONGOING_NOTIFICATION_ID,
                buildOngoingNotification(status),
            )
        }
    }

    private fun startObservingRealtime() {
        val app = appOrNull() ?: return
        statusJob?.cancel()
        statusJob = serviceScope.launch {
            app.realtime.status.collect { status ->
                updateOngoingNotification(status)
            }
        }
        framesJob?.cancel()
        framesJob = serviceScope.launch {
            app.realtime.frames.collect { frame ->
                when (frame) {
                    is WsFrame.Event -> {
                        if (frame.type == "message.created") {
                            val msg = frame.message
                            if (msg != null &&
                                msg.status == "unread" &&
                                !app.isInForeground &&
                                app.notificationDeduper.claimNotification(msg.id, frame.sequence)
                            ) {
                                withShortWakeLock("pulse:notify", 2_000L) {
                                    NotificationHelper.showFromMessage(this@PushSyncService, msg)
                                }
                            } else {
                                app.notificationDeduper.advanceSequence(frame.sequence)
                            }
                        } else {
                            app.notificationDeduper.advanceSequence(frame.sequence)
                        }
                    }

                    is WsFrame.ResyncRequired -> {
                        // 游标断层：用 REST 补拉兜底，确保断网期间的新消息不漏弹。
                        EventCatchupRunner.catchup(app, this@PushSyncService)
                    }

                    else -> Unit
                }
            }
        }
    }

    private fun handleAlarmHeartbeat() {
        val app = appOrNull() ?: return
        if (!app.sessionStore.hasSession() || app.prefsStore.state.value.pushMode != PushMode.HYBRID) {
            stopSelf()
            return
        }
        serviceScope.launch {
            withShortWakeLock("pulse:heartbeat", 10_000L) {
                val alive = app.realtime.probeHeartbeat(timeoutMs = 8_000L)
                if (!onWifi) {
                    if (alive) {
                        stablePongStreak++
                        if (stablePongStreak >= 3 && cellularHeartbeatMs < CELLULAR_HEARTBEAT_MS) {
                            cellularHeartbeatMs = CELLULAR_HEARTBEAT_MS
                        }
                    } else {
                        stablePongStreak = 0
                        cellularHeartbeatMs = CELLULAR_WEAK_HEARTBEAT_MS
                    }
                }
                if (!screenOn && isRunning) {
                    scheduleNextHeartbeatAlarm()
                }
            }
        }
    }

    private fun scheduleNextHeartbeatAlarm() {
        val am = getSystemService(AlarmManager::class.java) ?: return
        val intervalMs = if (onWifi) WIFI_HEARTBEAT_MS else cellularHeartbeatMs
        val triggerAt = SystemClock.elapsedRealtime() + intervalMs
        val pi = heartbeatPendingIntent()
        am.cancel(pi)
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
    }

    private fun cancelHeartbeatAlarm() {
        val am = getSystemService(AlarmManager::class.java) ?: return
        am.cancel(heartbeatPendingIntent())
    }

    private fun heartbeatPendingIntent(): PendingIntent {
        val intent = Intent(ACTION_HEARTBEAT_ALARM).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun registerNetworkWatcher() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        connectivityManager = cm
        val active = cm.activeNetwork
        lastNetworkHandle = active?.networkHandle
        onWifi = cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val handle = network.networkHandle
                val caps = cm.getNetworkCapabilities(network)
                onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                if (lastNetworkHandle != handle) {
                    lastNetworkHandle = handle
                    Log.i(TAG, "network changed (wifi=$onWifi), reconnecting immediately")
                    appOrNull()?.realtime?.reconnectNow()
                    if (!screenOn) scheduleNextHeartbeatAlarm()
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val wifiNow = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                if (wifiNow != onWifi) {
                    onWifi = wifiNow
                    if (!screenOn) scheduleNextHeartbeatAlarm()
                }
            }
        }
        networkCallback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
    }

    private fun unregisterNetworkWatcher() {
        val cm = connectivityManager ?: return
        val cb = networkCallback ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
        networkCallback = null
    }

    private fun registerSmsObserver() {
        val app = appOrNull() ?: return
        val observer = SmsContentObserver(app.smsCoordinator)
        runCatching {
            contentResolver.registerContentObserver(Uri.parse("content://sms"), true, observer)
            smsContentObserver = observer
        }
    }

    private fun unregisterSmsObserver() {
        val observer = smsContentObserver ?: return
        runCatching { contentResolver.unregisterContentObserver(observer) }
        smsContentObserver = null
    }

    private inline fun withShortWakeLock(tag: String, timeoutMs: Long, block: () -> Unit) {
        val pm = getSystemService(PowerManager::class.java)
        val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
        try {
            wl?.acquire(timeoutMs)
            block()
        } finally {
            if (wl?.isHeld == true) runCatching { wl.release() }
        }
    }

    companion object {
        private const val TAG = "PulseSyncSvc"
        private const val ONGOING_NOTIFICATION_ID = 10_001
        private const val ALARM_REQUEST_CODE = 10_002
        private const val ACTION_HEARTBEAT_ALARM = "com.fly97.pulse.android.ACTION_HEARTBEAT_ALARM"

        // 均严格低于 Traefik 180s 空闲超时与国内蜂窝 TCP NAT 回收窗口
        const val WIFI_HEARTBEAT_MS = 150_000L // 2.5 分钟
        const val CELLULAR_HEARTBEAT_MS = 120_000L // 2 分钟
        const val CELLULAR_WEAK_HEARTBEAT_MS = 60_000L // 弱网连续失败降探至 1 分钟

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
