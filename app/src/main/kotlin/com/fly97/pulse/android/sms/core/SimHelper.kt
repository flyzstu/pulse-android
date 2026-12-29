package com.fly97.pulse.android.sms.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import java.util.Locale

data class SimInfo(
    val slot: Int? = null,
    val phoneNumber: String? = null,
    val displayName: String? = null,
)

data class SlotOverview(
    val slotIndex: Int,
    val isPresent: Boolean,
    val displayName: String,
    val carrierName: String,
    val phoneNumber: String?,
    val subscriptionId: Int = -1,
)

data class DeviceSimOverview(
    val brand: String,
    val manufacturer: String,
    val model: String,
    val marketName: String,
    val androidVersion: String,
    val slots: List<SlotOverview>,
)

object SimHelper {

    fun extractSimInfo(context: Context, intent: Intent): SimInfo {
        val subId = findSubscriptionId(intent)
        val slotIndex = findSlotIndex(intent)
        return getSimInfo(context, subId, slotIndex)
    }

    private fun findSubscriptionId(intent: Intent): Int {
        val keys = arrayOf(
            "subscription",
            "android.telephony.extra.SUBSCRIPTION_INDEX",
            "sub_id",
            "subscription_id",
        )
        for (k in keys) {
            val v = intent.getIntExtra(k, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
            if (v != SubscriptionManager.INVALID_SUBSCRIPTION_ID && v >= 0) return v
        }
        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    private fun findSlotIndex(intent: Intent): Int {
        val keys = arrayOf("slot", "simId", "phone", "simSlot", "slot_id", "sim_id")
        for (k in keys) {
            val v = intent.getIntExtra(k, -1)
            if (v >= 0) return v
        }
        return -1
    }

    fun getSimInfo(context: Context, subId: Int, slotIndex: Int): SimInfo {
        val hasState = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        val hasNumbers = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_NUMBERS,
        ) == PackageManager.PERMISSION_GRANTED

        val fallbackSlot = if (slotIndex >= 0) slotIndex + 1 else null
        if (!hasState && !hasNumbers) return SimInfo(slot = fallbackSlot)

        return try {
            val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val subInfo: SubscriptionInfo? = when {
                subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId >= 0 ->
                    subManager?.getActiveSubscriptionInfo(subId)
                slotIndex >= 0 ->
                    subManager?.getActiveSubscriptionInfoForSimSlotIndex(slotIndex)
                else ->
                    subManager?.activeSubscriptionInfoList?.firstOrNull()
            }
            if (subInfo != null) {
                val resolvedSlot = subInfo.simSlotIndex + 1
                val carrier = subInfo.displayName?.toString()
                    ?: subInfo.carrierName?.toString()
                    ?: "卡槽 $resolvedSlot"
                val phone = resolvePhoneNumber(context, subManager, subInfo)
                SimInfo(slot = resolvedSlot, phoneNumber = phone, displayName = carrier)
            } else {
                SimInfo(slot = fallbackSlot)
            }
        } catch (_: Exception) {
            SimInfo(slot = fallbackSlot)
        }
    }

    fun getDeviceOverview(context: Context): DeviceSimOverview {
        val brand = Build.BRAND.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        }
        val model = Build.MODEL
        val marketName = if (model.contains(brand, ignoreCase = true)) model else "$brand $model"
        val androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val maxSlots = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tm?.supportedModemCount ?: 2
            else @Suppress("DEPRECATION") (tm?.phoneCount ?: 2)
        } catch (_: Exception) {
            2
        }.coerceAtLeast(1)

        val hasState = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        val hasNumbers = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_NUMBERS,
        ) == PackageManager.PERMISSION_GRANTED

        val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        val activeList = if ((hasState || hasNumbers) && subManager != null) {
            try { subManager.activeSubscriptionInfoList.orEmpty() } catch (_: Exception) { emptyList() }
        } else {
            emptyList()
        }

        val activeMapBySlot = activeList.associateBy { it.simSlotIndex + 1 }
        val slotList = (1..maxSlots).map { s ->
            val subInfo = activeMapBySlot[s]
            if (subInfo != null) {
                val carrier = subInfo.carrierName?.toString()?.takeIf { it.isNotBlank() }
                val display = subInfo.displayName?.toString()?.takeIf { it.isNotBlank() } ?: carrier ?: "卡槽 $s"
                SlotOverview(
                    slotIndex = s,
                    isPresent = true,
                    displayName = display,
                    carrierName = carrier ?: display,
                    phoneNumber = resolvePhoneNumber(context, subManager, subInfo),
                    subscriptionId = subInfo.subscriptionId,
                )
            } else {
                SlotOverview(
                    slotIndex = s,
                    isPresent = false,
                    displayName = "卡槽 $s (无卡)",
                    carrierName = "未插卡",
                    phoneNumber = null,
                )
            }
        }

        return DeviceSimOverview(
            brand = brand,
            manufacturer = Build.MANUFACTURER,
            model = model,
            marketName = marketName,
            androidVersion = androidVersion,
            slots = slotList,
        )
    }

    private fun resolvePhoneNumber(
        context: Context,
        subManager: SubscriptionManager?,
        subInfo: SubscriptionInfo,
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && subManager != null) {
            try {
                val num = subManager.getPhoneNumber(subInfo.subscriptionId)
                if (!num.isNullOrBlank()) return num
            } catch (_: Exception) {}
        }
        try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val subTm = if (subInfo.subscriptionId >= 0) tm?.createForSubscriptionId(subInfo.subscriptionId) else tm
            val line1 = subTm?.line1Number
            if (!line1.isNullOrBlank()) return line1
        } catch (_: Exception) {}
        try {
            @Suppress("DEPRECATION")
            val legacy = subInfo.number
            if (!legacy.isNullOrBlank()) return legacy
        } catch (_: Exception) {}
        return null
    }
}
