package com.metrolist.android.analytics

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Build
import com.metrolist.android.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object InstallAnalytics {
    private const val ENDPOINT = "https://musicplex-admin-preview.vercel.app/api/analytics"
    private const val PREF = "musicplex_analytics"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var dialog: AlertDialog? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun onForeground(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed || !BuildConfig.UPDATER_ENABLED) return
        val p = prefs(activity)
        if (!p.contains("consent")) showConsent(activity)
        else report(activity.applicationContext)
    }

    fun showConsent(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed || dialog?.isShowing == true) return
        val p = prefs(activity)
        dialog = AlertDialog.Builder(activity)
            .setTitle("Optional usage analytics")
            .setMessage("Allow Music plex to send a random installation ID, phone brand/model, Android version, app version and activity time to its admin service? No contacts, music history or hardware identifiers are collected. You can change this in Settings > Privacy. Declining will not affect playback.")
            .setPositiveButton("Allow") { _, _ ->
                p.edit().putBoolean("consent", true).apply()
                report(activity.applicationContext)
            }
            .setNegativeButton("Decline / opt out") { _, _ ->
                p.edit().putBoolean("consent", false).apply()
                report(activity.applicationContext)
            }
            .setOnDismissListener { dialog = null }
            .create()
        dialog?.show()
    }

    private fun report(context: Context) {
        scope.launch {
            mutex.withLock {
                val p = prefs(context)
                val enabled = p.getBoolean("consent", false)
                val existing = p.getString("id", null)
                if (!enabled && existing == null) return@withLock
                val id = existing ?: UUID.randomUUID().toString().also {
                    p.edit().putString("id", it).apply()
                }
                val now = System.currentTimeMillis()
                val version = BuildConfig.VERSION_NAME
                if (enabled && now - p.getLong("lastSent", 0L) in 0 until 3_600_000L &&
                    p.getString("lastVersion", null) == version
                ) return@withLock
                val data = JSONObject().put("id", id)
                if (enabled) {
                    data.put("brand", Build.MANUFACTURER)
                        .put("model", Build.MODEL)
                        .put("android", Build.VERSION.RELEASE)
                        .put("version", version)
                        .put("package", context.packageName)
                } else {
                    data.put("optOut", true)
                }
                runCatching {
                    val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
                    try {
                        connection.requestMethod = "POST"
                        connection.connectTimeout = 10000
                        connection.readTimeout = 10000
                        connection.instanceFollowRedirects = false
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/json")
                        connection.outputStream.use { it.write(data.toString().toByteArray(Charsets.UTF_8)) }
                        if (connection.responseCode in 200..299) {
                            if (enabled) {
                                p.edit().putLong("lastSent", now).putString("lastVersion", version).apply()
                            } else {
                                p.edit().remove("id").remove("lastSent").remove("lastVersion").apply()
                            }
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
            }
        }
    }
}
