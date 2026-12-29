package com.fly97.pulse.android.sms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.fly97.pulse.android.data.api.PulseApi
import com.fly97.pulse.android.data.device.DeviceStore
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.push.NotificationDeduper
import com.fly97.pulse.android.data.session.SessionStore
import com.fly97.pulse.android.sms.core.ContentFingerprint
import com.fly97.pulse.android.sms.core.InboxScanner
import com.fly97.pulse.android.sms.core.IngestPolicy
import com.fly97.pulse.android.sms.core.RuleMatcher
import com.fly97.pulse.android.sms.core.SimHelper
import com.fly97.pulse.android.sms.data.SmsDatabase
import com.fly97.pulse.android.sms.data.SmsForwardPrefs
import com.fly97.pulse.android.sms.data.SmsForwardStatus
import com.fly97.pulse.android.sms.data.SmsMessageDao
import com.fly97.pulse.android.sms.data.SmsMessageEntity
import com.fly97.pulse.android.sms.data.SmsRuleDao
import com.fly97.pulse.android.sms.forward.PulseSmsForwarder
import com.fly97.pulse.android.sms.forward.SmsForwardEngine
import com.fly97.pulse.android.sms.ingest.SmsCatchUpAlarmReceiver
import com.fly97.pulse.android.sms.ingest.SmsForwardWorker
import com.fly97.pulse.android.sms.ingest.SmsInboxRescanWorker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

enum class SmsIngestOutcome {
    INSERTED,
    REQUEUED,
    SKIPPED_DUPLICATE,
    SKIPPED_BY_RULE,
}

data class SmsCatchUpResult(
    val scanned: Int = 0,
    val inserted: Int = 0,
    val requeued: Int = 0,
    val skipped: Int = 0,
)

/**
 * 本机短信源总控容器：管理 Room、配置、频道自动绑定、去重入库、转发调度与回扫补偿。
 */
class SmsCoordinator(
    private val appContext: Context,
    private val api: PulseApi,
    private val sessionStore: SessionStore,
    private val deviceStore: DeviceStore,
    private val notificationDeduper: NotificationDeduper,
) {
    val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "短信转发后台协程未捕获异常", e)
        },
    )

    private val database: SmsDatabase by lazy { SmsDatabase.build(appContext) }
    val messageDao: SmsMessageDao get() = database.messageDao()
    val ruleDao: SmsRuleDao get() = database.ruleDao()

    val prefs: SmsForwardPrefs = SmsForwardPrefs(appContext)
    val inboxScanner: InboxScanner by lazy { InboxScanner(appContext) }

    val forwarder: PulseSmsForwarder by lazy {
        PulseSmsForwarder(installationIdProvider = { deviceStore.installationId })
    }

    val forwardEngine: SmsForwardEngine by lazy {
        SmsForwardEngine(messageDao, prefs, forwarder, notificationDeduper)
    }

    private val catchUpMutex = Mutex()

    /**
     * 一键绑定目标 Pulse 频道并铸造专属发送令牌（形如 `pch_...`），
     * 存入本地私有 SharedPreferences（allowBackup=false）。
     */
    suspend fun bindChannel(channel: Channel): String {
        val label = "android-sms-${Build.MODEL}".take(60)
        val created = api.createChannelToken(channel.id, label)
        prefs.update {
            it.copy(
                channelId = channel.id,
                channelSlug = channel.slug,
                channelName = channel.name,
                channelToken = created.key,
                boundServerUrl = sessionStore.serverUrl,
            )
        }
        return created.key
    }

    /** 切换启用开关时同步启停周期回扫与兜底闹钟。 */
    fun setEnabled(enabled: Boolean) {
        prefs.update { it.copy(enabled = enabled) }
        if (enabled) {
            scheduleCatchUp()
            scheduleCatchUpAlarm()
        } else {
            cancelCatchUp()
        }
    }

    /** 登录态或服务器变化时校验绑定一致性；登出时自动暂停并清空令牌。 */
    fun onLogoutOrSessionExpired() {
        prefs.clearBindingOnLogout()
        cancelCatchUp()
    }

    suspend fun handleIncomingSms(
        sender: String,
        body: String,
        receivedAt: Long,
        simSlot: Int? = null,
        receiverPhone: String? = null,
        simDisplayName: String? = null,
        systemSmsId: Long? = null,
        forceDirect: Boolean = false,
        ingestOnly: Boolean = false,
    ): SmsIngestOutcome {
        val config = prefs.current
        if (!config.enabled && !ingestOnly) return SmsIngestOutcome.SKIPPED_BY_RULE

        val rules = ruleDao.getEnabled()
        val decision = RuleMatcher.decide(
            forwardAll = config.forwardAll,
            rules = rules,
            sender = sender,
            body = body,
        )

        val fingerprint = ContentFingerprint.compute(sender, body)
        val duplicate = systemSmsId?.let { messageDao.getBySystemSmsId(it) }
            ?: messageDao.findByFingerprint(
                fingerprint = fingerprint,
                from = receivedAt - ContentFingerprint.DEDUP_WINDOW_MS,
                to = receivedAt + ContentFingerprint.DEDUP_WINDOW_MS,
            )

        if (duplicate != null) {
            if (ingestOnly || !decision.shouldForward || !IngestPolicy.shouldRequeueExisting(duplicate.status)) {
                return SmsIngestOutcome.SKIPPED_DUPLICATE
            }
            val repaired = duplicate.copy(
                systemSmsId = duplicate.systemSmsId ?: systemSmsId,
                fingerprint = duplicate.fingerprint ?: fingerprint,
                status = SmsForwardStatus.PENDING,
                attempts = 0,
                lastError = null,
                forwardedAt = null,
            )
            messageDao.update(repaired)
            dispatchForward(repaired, decision.matchedRule?.extraTags.orEmpty(), config.directForward || forceDirect)
            return SmsIngestOutcome.REQUEUED
        }

        val shouldForward = decision.shouldForward && !ingestOnly
        val status = if (shouldForward) SmsForwardStatus.PENDING else SmsForwardStatus.SKIPPED
        val extraTags = decision.matchedRule?.extraTags.orEmpty()
        val entity = SmsMessageEntity(
            sender = sender,
            body = body,
            receivedAt = receivedAt,
            status = status,
            matchedRuleId = decision.matchedRule?.id,
            matchedRuleName = decision.matchedRule?.name,
            appliedTags = extraTags,
            simSlot = simSlot,
            receiverPhone = receiverPhone,
            simDisplayName = simDisplayName,
            systemSmsId = systemSmsId,
            fingerprint = fingerprint,
        )
        val id = messageDao.insert(entity)
        if (status == SmsForwardStatus.PENDING) {
            dispatchForward(entity.copy(id = id), extraTags, config.directForward || forceDirect)
        }
        return if (shouldForward) SmsIngestOutcome.INSERTED else SmsIngestOutcome.SKIPPED_BY_RULE
    }

    private suspend fun dispatchForward(message: SmsMessageEntity, ruleExtraTags: String, direct: Boolean) {
        if (!direct) {
            enqueueForward(message.id)
            return
        }
        val updated = try {
            forwardEngine.forward(message, ruleExtraTags)
        } catch (e: Exception) {
            Log.e(TAG, "直接转发异常: ${e.message}", e)
            null
        }
        if (updated?.status != SmsForwardStatus.SUCCESS && updated?.status != SmsForwardStatus.SKIPPED) {
            enqueueForward(message.id)
        }
    }

    suspend fun catchUpInbox(limit: Int = 100, forceDirect: Boolean = false): SmsCatchUpResult =
        withContext(Dispatchers.IO) {
            if (!prefs.current.enabled) return@withContext SmsCatchUpResult()
            catchUpMutex.withLock {
                ensureWorkManagerComponentsEnabled()
                val scanTimeMillis = System.currentTimeMillis()
                val replayEnabled = prefs.current.catchUpReplayEnabled
                val inbox = inboxScanner.scan(limit)
                var inserted = 0
                var requeued = 0
                var skipped = 0
                for (item in inbox) {
                    val simInfo = SimHelper.getSimInfo(appContext, item.subId ?: -1, -1)
                    when (
                        handleIncomingSms(
                            sender = item.address,
                            body = item.body,
                            receivedAt = item.date,
                            simSlot = simInfo.slot,
                            receiverPhone = simInfo.phoneNumber,
                            simDisplayName = simInfo.displayName,
                            systemSmsId = item.id,
                            forceDirect = forceDirect,
                            ingestOnly = !IngestPolicy.shouldForwardOnCatchUp(item.date, scanTimeMillis, replayEnabled),
                        )
                    ) {
                        SmsIngestOutcome.INSERTED -> inserted++
                        SmsIngestOutcome.REQUEUED -> requeued++
                        else -> skipped++
                    }
                }
                if (replayEnabled) {
                    val stuckToRequeue = messageDao.getUnforwarded()
                        .filter { IngestPolicy.shouldForwardOnCatchUp(it.receivedAt, scanTimeMillis, true) }
                        .sortedBy { it.receivedAt }
                        .take(IngestPolicy.MAX_STUCK_REQUEUE_PER_SCAN)
                    for (stuck in stuckToRequeue) {
                        enqueueForward(stuck.id)
                    }
                }
                SmsCatchUpResult(inbox.size, inserted, requeued, skipped)
            }
        }

    suspend fun importRecentFromInbox(limit: Int = 20): Int = withContext(Dispatchers.IO) {
        val inbox = inboxScanner.scan(limit)
        var imported = 0
        for (item in inbox) {
            val simInfo = SimHelper.getSimInfo(appContext, item.subId ?: -1, -1)
            val outcome = handleIncomingSms(
                sender = item.address,
                body = item.body,
                receivedAt = item.date,
                simSlot = simInfo.slot,
                receiverPhone = simInfo.phoneNumber,
                simDisplayName = simInfo.displayName,
                systemSmsId = item.id,
                ingestOnly = !prefs.current.enabled,
            )
            if (outcome == SmsIngestOutcome.INSERTED) imported++
        }
        imported
    }

    suspend fun retryMessage(messageId: Long) {
        val msg = messageDao.getById(messageId) ?: return
        val reset = msg.copy(status = SmsForwardStatus.PENDING, attempts = 0, lastError = null)
        messageDao.update(reset)
        dispatchForward(reset, reset.appliedTags, prefs.current.directForward)
    }

    suspend fun deduplicateMessages(): Int = withContext(Dispatchers.IO) {
        messageDao.deleteDuplicateBySystemId()
    }

    fun enqueueForward(messageId: Long) {
        val request = OneTimeWorkRequestBuilder<SmsForwardWorker>()
            .setInputData(workDataOf(SmsForwardWorker.KEY_MESSAGE_ID to messageId))
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .addTag(SmsForwardWorker.TAG)
            .build()
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork("pulse-sms-forward-$messageId", ExistingWorkPolicy.REPLACE, request)
    }

    fun ensureWorkManagerComponentsEnabled() {
        enableIfDisabled("androidx.work.impl.background.systemjob.SystemJobService")
        enableIfDisabled("androidx.work.impl.background.systemalarm.RescheduleReceiver")
    }

    private fun enableIfDisabled(className: String) {
        try {
            val component = ComponentName(appContext, className)
            val pm = appContext.packageManager
            if (pm.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        } catch (_: Exception) {}
    }

    fun scheduleCatchUp() {
        if (!prefs.current.enabled) return
        ensureWorkManagerComponentsEnabled()
        val request = PeriodicWorkRequestBuilder<SmsInboxRescanWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
            .addTag(SmsInboxRescanWorker.TAG)
            .build()
        WorkManager.getInstance(appContext)
            .enqueueUniquePeriodicWork("pulse-sms-catchup", ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun scheduleCatchUpAlarm() {
        if (!prefs.current.enabled) return
        val alarm = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = catchUpAlarmPendingIntent()
        try {
            alarm.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + ALARM_INTERVAL_MS,
                ALARM_INTERVAL_MS,
                pi,
            )
        } catch (e: Exception) {
            Log.w(TAG, "安排短信补偿闹钟失败：${e.message}")
        }
    }

    fun cancelCatchUp() {
        WorkManager.getInstance(appContext).cancelUniqueWork("pulse-sms-catchup")
        val alarm = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { alarm.cancel(catchUpAlarmPendingIntent()) }
    }

    private fun catchUpAlarmPendingIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            appContext,
            ALARM_REQUEST_CODE,
            Intent(appContext, SmsCatchUpAlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        private const val TAG = "SmsCoordinator"
        private const val ALARM_REQUEST_CODE = 10_201
        private const val ALARM_INTERVAL_MS = 30L * 60 * 1000
    }
}
