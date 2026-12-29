package com.fly97.pulse.android.sms.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

enum class SmsForwardStatus { PENDING, SUCCESS, FAILED, SKIPPED }

enum class SmsRuleType { WHITELIST, BLACKLIST }

@Entity(tableName = "sms_messages")
data class SmsMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val status: SmsForwardStatus = SmsForwardStatus.PENDING,
    val attempts: Int = 0,
    val matchedRuleId: Long? = null,
    val matchedRuleName: String? = null,
    /** 转发时附带的标签（逗号分隔保存，供展示与重试复现） */
    val appliedTags: String = "",
    val forwardedAt: Long? = null,
    val remoteMessageId: String? = null,
    val lastError: String? = null,
    val simSlot: Int? = null,
    val receiverPhone: String? = null,
    val simDisplayName: String? = null,
    val systemSmsId: Long? = null,
    val fingerprint: String? = null,
)

@Entity(tableName = "sms_rules")
data class SmsRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: SmsRuleType = SmsRuleType.WHITELIST,
    val enabled: Boolean = true,
    val senderKeyword: String = "",
    val contentKeyword: String = "",
    val useRegex: Boolean = false,
    /** 命中该白名单规则时额外附加的标签（如 "bank, otp"），留空则仅用默认标签 */
    val extraTags: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

class SmsRoomConverters {
    @TypeConverter
    fun fromStatus(v: SmsForwardStatus): String = v.name

    @TypeConverter
    fun toStatus(v: String): SmsForwardStatus =
        runCatching { SmsForwardStatus.valueOf(v) }.getOrDefault(SmsForwardStatus.PENDING)

    @TypeConverter
    fun fromRuleType(v: SmsRuleType): String = v.name

    @TypeConverter
    fun toRuleType(v: String): SmsRuleType =
        runCatching { SmsRuleType.valueOf(v) }.getOrDefault(SmsRuleType.WHITELIST)
}

@Dao
interface SmsMessageDao {
    @Insert
    suspend fun insert(message: SmsMessageEntity): Long

    @Update
    suspend fun update(message: SmsMessageEntity)

    @Delete
    suspend fun delete(message: SmsMessageEntity)

    @Query("SELECT * FROM sms_messages ORDER BY receivedAt DESC LIMIT 300")
    fun observeRecent(): Flow<List<SmsMessageEntity>>

    @Query("SELECT * FROM sms_messages WHERE id = :id")
    suspend fun getById(id: Long): SmsMessageEntity?

    @Query("SELECT * FROM sms_messages WHERE systemSmsId = :id LIMIT 1")
    suspend fun getBySystemSmsId(id: Long): SmsMessageEntity?

    @Query(
        "SELECT * FROM sms_messages WHERE fingerprint = :fingerprint " +
            "AND receivedAt BETWEEN :from AND :to ORDER BY receivedAt LIMIT 1",
    )
    suspend fun findByFingerprint(fingerprint: String, from: Long, to: Long): SmsMessageEntity?

    @Query("SELECT * FROM sms_messages WHERE systemSmsId = :id AND id != :excludeId LIMIT 1")
    suspend fun getBySystemSmsIdExcluding(id: Long, excludeId: Long): SmsMessageEntity?

    @Query(
        "SELECT * FROM sms_messages WHERE fingerprint = :fingerprint " +
            "AND receivedAt BETWEEN :from AND :to AND id != :excludeId ORDER BY receivedAt LIMIT 1",
    )
    suspend fun findByFingerprintExcluding(
        fingerprint: String,
        from: Long,
        to: Long,
        excludeId: Long,
    ): SmsMessageEntity?

    @Query("SELECT * FROM sms_messages WHERE status IN ('PENDING', 'FAILED')")
    suspend fun getUnforwarded(): List<SmsMessageEntity>

    @Query(
        "DELETE FROM sms_messages WHERE systemSmsId IS NOT NULL " +
            "AND id NOT IN (SELECT MIN(id) FROM sms_messages WHERE systemSmsId IS NOT NULL GROUP BY systemSmsId)",
    )
    suspend fun deleteDuplicateBySystemId(): Int

    @Query("DELETE FROM sms_messages")
    suspend fun clearAll()
}

@Dao
interface SmsRuleDao {
    @Insert
    suspend fun insert(rule: SmsRuleEntity): Long

    @Update
    suspend fun update(rule: SmsRuleEntity)

    @Query("DELETE FROM sms_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM sms_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SmsRuleEntity>>

    @Query("SELECT * FROM sms_rules WHERE enabled = 1")
    suspend fun getEnabled(): List<SmsRuleEntity>
}

@Database(
    entities = [SmsMessageEntity::class, SmsRuleEntity::class],
    version = 1,
    exportSchema = false,
)
@TypeConverters(SmsRoomConverters::class)
abstract class SmsDatabase : RoomDatabase() {
    abstract fun messageDao(): SmsMessageDao
    abstract fun ruleDao(): SmsRuleDao

    companion object {
        fun build(context: Context): SmsDatabase =
            Room.databaseBuilder(context.applicationContext, SmsDatabase::class.java, "pulse_sms.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
