package com.fly97.pulse.android.sms.core

import android.content.Context
import android.provider.BaseColumns
import android.provider.Telephony
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InboxSms(
    val id: Long,
    val address: String,
    val body: String,
    val date: Long,
    val subId: Int?,
)

/** 只读 `content://sms/inbox` 的扫描器，供回扫补发、ContentObserver 与手动导入使用。 */
class InboxScanner(private val context: Context) {

    suspend fun scan(limit: Int = 200): List<InboxSms> = withContext(Dispatchers.IO) {
        val out = ArrayList<InboxSms>(limit.coerceAtMost(64))
        try {
            val projection = arrayOf(
                BaseColumns._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.SUBSCRIPTION_ID,
            )
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                val idxId = cursor.getColumnIndex(BaseColumns._ID)
                val idxAddr = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val idxBody = cursor.getColumnIndex(Telephony.Sms.BODY)
                val idxDate = cursor.getColumnIndex(Telephony.Sms.DATE)
                val idxSub = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
                if (idxId < 0 || idxAddr < 0 || idxBody < 0 || idxDate < 0) return@withContext out
                while (cursor.moveToNext() && out.size < limit) {
                    val address = cursor.getString(idxAddr).orEmpty()
                    val body = cursor.getString(idxBody).orEmpty()
                    if (address.isEmpty() || body.isEmpty()) continue
                    val subId = if (idxSub >= 0 && !cursor.isNull(idxSub)) cursor.getInt(idxSub) else null
                    out.add(
                        InboxSms(
                            id = cursor.getLong(idxId),
                            address = address,
                            body = body,
                            date = cursor.getLong(idxDate),
                            subId = subId,
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "扫描系统收件箱失败：${e.message}")
        }
        out
    }

    suspend fun findSystemId(
        address: String,
        body: String,
        aroundDate: Long,
        windowMs: Long,
    ): Long? = withContext(Dispatchers.IO) {
        try {
            val selection =
                "${Telephony.Sms.ADDRESS}=? AND ${Telephony.Sms.BODY}=? AND " +
                    "${Telephony.Sms.DATE} BETWEEN ? AND ?"
            val args = arrayOf(
                address,
                body,
                (aroundDate - windowMs).toString(),
                (aroundDate + windowMs).toString(),
            )
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(BaseColumns._ID),
                selection,
                args,
                "${Telephony.Sms.DATE} ASC",
            )?.use { cursor ->
                val idxId = cursor.getColumnIndex(BaseColumns._ID)
                if (idxId >= 0 && cursor.moveToFirst()) return@withContext cursor.getLong(idxId)
            }
        } catch (e: Exception) {
            Log.w(TAG, "按正文反查系统 _id 失败：${e.message}")
        }
        null
    }

    companion object {
        private const val TAG = "InboxScanner"
    }
}
