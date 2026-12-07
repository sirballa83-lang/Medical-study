package com.example.data.local

import android.content.Context
import com.example.data.model.DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PREFS_SUMMARY_QUOTA = "med_mastery_summary_quota"

class SummaryQuotaStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_SUMMARY_QUOTA,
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
        return (DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC - used).coerceIn(0, DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC)
    }

    fun recordRequestUsed(
        documentId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val key = quotaKey(documentId, nowMillis)
        val next = getUsedToday(documentId, nowMillis) + 1
        prefs.edit().putInt(key, next).commit()
        return (DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC - next).coerceIn(0, DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC)
    }
}
