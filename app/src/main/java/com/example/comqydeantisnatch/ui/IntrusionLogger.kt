package com.example.comqydeantisnatch.ui

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object IntrusionLogger {
    private const val PREF_NAME = "antisnatch_intrusion_prefs"
    private const val KEY_IS_ACTIVE = "is_intrusion_active"
    private const val KEY_LOGS = "intrusion_logs"

    data class IntrusionEvent(
        val timestamp: String,
        val packageName: String,
        val description: String
    )

    private fun prefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun setIntrusionActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(KEY_IS_ACTIVE, active).apply()
        if (active) {
            logEvent(context, "SYSTEM", "Intrusion session started - unauthorized access detected.")
        }
    }

    fun isIntrusionActive(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_IS_ACTIVE, false)
    }

    fun logEvent(context: Context, packageName: String, description: String) {
        try {
            val p = prefs(context)
            val jsonStr = p.getString(KEY_LOGS, "[]") ?: "[]"
            val jsonArray = JSONArray(jsonStr)

            val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val obj = JSONObject().apply {
                put("timestamp", timeStr)
                put("packageName", packageName)
                put("description", description)
            }

            // Keep last 100 events max
            val newList = JSONArray()
            newList.put(obj)
            for (i in 0 until minOf(jsonArray.length(), 99)) {
                newList.put(jsonArray.getJSONObject(i))
            }

            p.edit().putString(KEY_LOGS, newList.toString()).apply()

            // Also record event to AntiSnatchSender cloud if active
            AntiSnatchSender.recordEvent(context, "intrusion_activity: $packageName - $description")
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getLogs(context: Context): List<IntrusionEvent> {
        val list = mutableListOf<IntrusionEvent>()
        try {
            val jsonStr = prefs(context).getString(KEY_LOGS, "[]") ?: "[]"
            val jsonArray = JSONArray(jsonStr)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    IntrusionEvent(
                        timestamp = obj.optString("timestamp", ""),
                        packageName = obj.optString("packageName", ""),
                        description = obj.optString("description", "")
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    fun clearLogs(context: Context) {
        prefs(context).edit().remove(KEY_LOGS).putBoolean(KEY_IS_ACTIVE, false).apply()
    }
}
