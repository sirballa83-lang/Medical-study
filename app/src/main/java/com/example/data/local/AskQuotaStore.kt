package com.example.data.local

import android.content.Context
import com.example.data.model.DAILY_ASK_REQUEST_LIMIT_PER_DOC
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PREFS_ASK_QUOTA = "med_mastery_ask_quota"

class AskQuotaStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_ASK_QUOTA,
        Context.MODE_PRIVATE
    )

    private fun dateKey(nowMillis: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return formatter.format(Date(nowMillis))
    }

    private fun quotaKey(documentId: String, nowMillis: Long): String {
        return "${dateKey(nowMillis)}_$documentId"
    }

    fun getUsedToday(
        documentId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        return prefs.getInt(quotaKey(documentId, nowMillis), 0).coerceAtLeast(0)
    }

    fun getRemainingToday(
        documentId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val used = getUsedToday(documentId, nowMillis)
        return (DAILY_ASK_REQUEST_LIMIT_PER_DOC - used).coerceIn(0, DAILY_ASK_REQUEST_LIMIT_PER_DOC)
    }

    fun recordRequestUsed(
        documentId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val key = quotaKey(documentId, nowMillis)
        val next = getUsedToday(documentId, nowMillis) + 1
        prefs.edit().putInt(key, next).commit()
        return (DAILY_ASK_REQUEST_LIMIT_PER_DOC - next).coerceIn(0, DAILY_ASK_REQUEST_LIMIT_PER_DOC)
    }

    fun getRemainingToday(
        bucketKey: String,
        dailyLimit: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val safeLimit = dailyLimit.coerceAtLeast(0)
        val used = getUsedToday(bucketKey, nowMillis)
        return (safeLimit - used).coerceIn(0, safeLimit)
    }

    fun recordRequestUsed(
        bucketKey: String,
        dailyLimit: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val safeLimit = dailyLimit.coerceAtLeast(0)
        val key = quotaKey(bucketKey, nowMillis)
        val next = getUsedToday(bucketKey, nowMillis) + 1
        prefs.edit().putInt(key, next).commit()
        return (safeLimit - next).coerceIn(0, safeLimit)
    }

    fun refundRequest(
        bucketKey: String,
        dailyLimit: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val safeLimit = dailyLimit.coerceAtLeast(0)
        val key = quotaKey(bucketKey, nowMillis)
        val current = getUsedToday(bucketKey, nowMillis)
        val next = (current - 1).coerceAtLeast(0)
        prefs.edit().putInt(key, next).commit()
        return (safeLimit - next).coerceIn(0, safeLimit)
    }
}
