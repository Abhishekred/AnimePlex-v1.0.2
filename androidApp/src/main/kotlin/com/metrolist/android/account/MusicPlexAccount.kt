package com.metrolist.android.account

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.util.AtomicFile
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** MusicPlex cloud account; independent of YouTube credentials. */
object MusicPlexAccount {
    private const val BASE = "https://iiunofupryvbdnktpiya.supabase.co"
    private const val API_KEY = "sb_publishable_BRHqfFlra6uFZNWcini_Kg_g3IXQoWh"
    private const val KEY_ALIAS = "musicplex.cloud.account.v1"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutex = Mutex()
    private class ApiError(val status: Int) : Exception("Request failed (HTTP " + status + ")")

    private fun store(context: Context) = AtomicFile(File(context.noBackupFilesDir, "musicplex_account.enc"))
    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    private fun read(context: Context): JSONObject? = runCatching {
        val data = store(context).readFully()
        require(data.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, data, 0, 12))
        JSONObject(cipher.doFinal(data, 12, data.size - 12).decodeToString())
    }.getOrNull()

    private fun save(context: Context, session: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val bytes = cipher.iv + cipher.doFinal(session.toString().encodeToByteArray())
        val file = store(context)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    private fun request(path: String, payload: JSONObject? = null, accessToken: String? = null, prefer: String? = null): JSONObject {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = if (payload != null) "POST" else "GET"
            conn.connectTimeout = 12000
            conn.readTimeout = 12000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("apikey", API_KEY)
            conn.setRequestProperty("Accept", "application/json")
            accessToken?.let { conn.setRequestProperty("Authorization", "Bearer " + it) }
            prefer?.let { conn.setRequestProperty("Prefer", it) }
            if (payload != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(payload.toString().encodeToByteArray()) }
            }
            val status = conn.responseCode
            if (status !in 200..299) throw ApiError(status)
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return if (body.startsWith("{")) JSONObject(body) else JSONObject()
        } finally {
            conn.disconnect()
        }
    }

    private fun persist(context: Context, response: JSONObject): JSONObject {
        val access = response.getString("access_token")
        val refresh = response.getString("refresh_token")
        val user = response.getJSONObject("user")
        val session = JSONObject()
            .put("access_token", access)
            .put("refresh_token", refresh)
            .put("expires_at", System.currentTimeMillis() / 1000L + response.optLong("expires_in", 3600L))
            .put("user_id", user.getString("id"))
            .put("email", user.optString("email"))
            .put("display_name", user.optJSONObject("user_metadata")?.optString("display_name").orEmpty())
        save(context, session)
        return session
    }

    private fun activeSession(context: Context): JSONObject? {
        val old = read(context) ?: return null
        if (old.optLong("expires_at") > System.currentTimeMillis() / 1000L + 60) return old
        return try {
            persist(context, request("/auth/v1/token?grant_type=refresh_token",
                JSONObject().put("refresh_token", old.getString("refresh_token"))))
        } catch (e: ApiError) {
            if (e.status == 400 || e.status == 401) {
                store(context).delete()
                null
            } else throw e
        }
    }

    private fun ensureProfile(session: JSONObject) {
        request("/rest/v1/profiles?on_conflict=user_id",
            JSONObject().put("user_id", session.getString("user_id"))
                .put("display_name", session.optString("display_name").take(80)),
            session.getString("access_token"), "resolution=ignore-duplicates,return=minimal")
    }

    private fun alive(activity: Activity) = !activity.isFinishing && !activity.isDestroyed
    private fun message(activity: Activity, text: String) {
        if (alive(activity)) Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }

    fun show(activity: Activity) {
        scope.launch {
            try {
                val session = withContext(Dispatchers.IO) { mutex.withLock { activeSession(activity.applicationContext) } }
                if (!alive(activity)) return@launch
                if (session == null) form(activity, false) else accountDialog(activity, session)
            } catch (_: Exception) {
                message(activity, "Could not connect to MusicPlex. Try again.")
            }
        }
    }

    private fun accountDialog(activity: Activity, session: JSONObject) {
        AlertDialog.Builder(activity)
            .setTitle("MusicPlex account")
            .setMessage(session.optString("email") + "\n\nSigned in. Your YouTube account is separate. Library sync is not enabled in this build.")
            .setPositiveButton("Close", null)
            .setNegativeButton("Sign out") { _, _ ->
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            mutex.withLock {
                                val context = activity.applicationContext
                                val active = activeSession(context)
                                if (active != null) request("/auth/v1/logout?scope=local", JSONObject(), active.getString("access_token"))
                                store(context).delete()
                            }
                        }
                        message(activity, "Signed out of MusicPlex")
                    } catch (_: Exception) {
                        message(activity, "Sign out could not be completed. Please try again.")
                    }
                }
            }.show()
    }

    private fun form(activity: Activity, register: Boolean) {
        if (!alive(activity)) return
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
        }
        val name = EditText(activity).apply { hint = "Display name"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS }
        val email = EditText(activity).apply { hint = "Email address"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        val password = EditText(activity).apply { hint = "Password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        if (register) content.addView(name)
        content.addView(email)
        content.addView(password)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (register) "Create MusicPlex account" else "Sign in to MusicPlex")
            .setMessage(if (register) "Create an independent account. Your library stays private; cloud sync will be added separately." else "Use your MusicPlex email and password, not your YouTube credentials.")
            .setView(content)
            .setPositiveButton(if (register) "Create account" else "Sign in", null)
            .setNeutralButton(if (register) "Sign in" else "Create account") { _, _ -> form(activity, !register) }
            .setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            val submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            submit.setOnClickListener {
                val address = email.text.toString().trim()
                val pass = password.text.toString()
                val display = name.text.toString().trim().take(80)
                if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches() || pass.length < 8) {
                    message(activity, "Enter a valid email and at least 8 password characters.")
                    return@setOnClickListener
                }
                submit.isEnabled = false
                scope.launch {
                    try {
                        val session = withContext(Dispatchers.IO) {
                            mutex.withLock {
                                val payload = JSONObject().put("email", address).put("password", pass)
                                if (register) payload.put("data", JSONObject().put("display_name", display))
                                val response = request(if (register) "/auth/v1/signup" else "/auth/v1/token?grant_type=password", payload)
                                if (response.optString("access_token").isBlank()) null
                                else persist(activity.applicationContext, response).also { ensureProfile(it) }
                            }
                        }
                        if (!alive(activity)) return@launch
                        dialog.dismiss()
                        if (session == null) message(activity, "Check your email, confirm your account, then sign in.")
                        else accountDialog(activity, session)
                    } catch (e: ApiError) {
                        message(activity, if (e.status == 429) "Too many attempts. Try again later." else "Could not sign in. Check credentials or email confirmation.")
                    } catch (_: Exception) {
                        message(activity, "MusicPlex account service unavailable.")
                    } finally {
                        submit.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }
}
