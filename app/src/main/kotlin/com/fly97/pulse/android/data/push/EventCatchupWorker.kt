package com.fly97.pulse.android.data.push

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.api.PulseHttpException
import com.fly97.pulse.android.data.prefs.PushMode
import com.fly97.pulse.android.data.realtime.WsFrameParser
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/**
 * REST 增量补拉执行器：复用 `/api/v1/events?after_sequence=`，为
 * `POLL_ONLY` 定时模式和 `HYBRID` 断线/resync 兜底提供零漏推保障。
 */
object EventCatchupRunner {
    private const val TAG = "PulseCatchup"
    private val MAX_NOTIFY_AGE: Duration = Duration.ofHours(24)

    suspend fun catchup(app: PulseApp, context: Context = app.applicationContext): Int {
        if (!app.sessionStore.hasSession()) return 0
        val deduper = app.notificationDeduper
        val lastSeq = deduper.lastSequence()

        // 首次从未记录过游标：用一次轻查询建立水位，不轰炸历史旧消息；
        // 但若最近 15 分钟内刚产生未读消息仍提醒。
        if (lastSeq == null) {
            return seedCursorAndNotifyRecent(app, context)
        }

        return try {
            val page = app.api.fetchEvents(afterSequence = lastSeq, limit = 100)
            var notified = 0
            for (ev in page.events) {
                if (ev.type == "message.created") {
                    val msg = WsFrameParser.parseEmbeddedMessage(ev.data)
                    if (msg != null &&
                        msg.status == "unread" &&
                        isWithinAge(msg.created_at, MAX_NOTIFY_AGE) &&
                        !app.isInForeground &&
                        deduper.claimNotification(msg.id, ev.sequence)
                    ) {
                        NotificationHelper.showFromMessage(context, msg)
                        notified++
                    } else {
                        deduper.advanceSequence(ev.sequence)
                    }
                } else {
                    deduper.advanceSequence(ev.sequence)
                }
            }
            deduper.advanceSequence(page.throughSequence)
            notified
        } catch (e: PulseHttpException) {
            if (e.status == 410 || e.code == "cursor_expired") {
                Log.i(TAG, "event cursor expired, resyncing recent unread")
                seedCursorAndNotifyRecent(app, context)
            } else {
                Log.w(TAG, "catchup http error: ${e.status} ${e.code}")
                0
            }
        } catch (e: Exception) {
            Log.w(TAG, "catchup failed: ${e.message}")
            0
        }
    }

    private suspend fun seedCursorAndNotifyRecent(app: PulseApp, context: Context): Int {
        var notified = 0
        val deduper = app.notificationDeduper
        val page = runCatching { app.api.fetchMessages(status = "unread", limit = 10) }.getOrNull()
        if (page != null) {
            val recentWindow = Duration.ofMinutes(20)
            for (msg in page.messages.reversed()) {
                val shouldAlert = !app.isInForeground && isWithinAge(msg.created_at, recentWindow)
                if (deduper.claimNotification(msg.id) && shouldAlert) {
                    NotificationHelper.showFromMessage(context, msg)
                    notified++
                }
            }
        }
        return notified
    }

    private fun isWithinAge(rfc3339: String?, maxAge: Duration): Boolean {
        if (rfc3339.isNullOrBlank()) return true
        return try {
            val created = OffsetDateTime.parse(rfc3339).toInstant()
            Duration.between(created, Instant.now()) <= maxAge
        } catch (_: Exception) {
            true
        }
    }
}

/**
 * WorkManager 15 分钟周期增量兜底：
 * - `POLL_ONLY` 模式下作为极省电唯一同步通道（系统合并进 Doze 维护窗口）；
 * - `HYBRID` 模式下作为进程被系统强杀后的自愈兜底。
 */
class EventCatchupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PulseApp ?: return Result.success()
        if (!app.sessionStore.hasSession()) return Result.success()
        val mode = app.prefsStore.state.value.pushMode
        if (mode == PushMode.FCM_ONLY) return Result.success()

        // HYBRID 模式下若长连接服务被系统回收，尝试拉起（Android 12+ 后台限制时静默回退到本轮 REST 补拉）。
        if (mode == PushMode.HYBRID && !PushSyncService.isRunning) {
            runCatching { app.pushRuntimeController.ensureServiceRunning() }
        }

        EventCatchupRunner.catchup(app, applicationContext)
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "pulse_event_catchup"
    }
}
