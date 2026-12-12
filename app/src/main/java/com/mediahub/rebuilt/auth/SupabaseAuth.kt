package com.mediahub.rebuilt.auth

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small Android REST client for Supabase Auth + the app's own profile/ban tables.
 * Only the publishable key is embedded in the client; privileged keys never ship in the APK.
 */
object SupabaseAuth {
    private const val BASE_URL = "https://grdiscsxmmhlyoaxjnko.supabase.co"
    private const val PUBLISHABLE_KEY = "sb_publishable_54Sme7i-L4s-m6wVwa0XCA_Se_XeUoI"
    private const val PREFS = "mediahub_supabase_session"
    private const val KEY_ALIAS = "mediahub_supabase_session_v1"
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    data class Session(
        val userId: String,
        val email: String,
        val displayName: String,
        val accessToken: String,
        val refreshToken: String,
        val expiresAt: Long
    )

    data class SignUpResult(val session: Session?, val confirmationRequired: Boolean)

    fun signIn(context: Context, email: String, password: String, callback: (Result<Session>) -> Unit) {
        runAsync(callback) {
            val json = request("POST", "/auth/v1/token?grant_type=password",
                JSONObject().put("email", email).put("password", password)) as? JSONObject
                ?: throw IOException("Invalid sign-in response.")
            val session = parseSession(json)
            save(context, session)
            session
        }
    }

    fun signUp(context: Context, email: String, password: String, displayName: String,
               callback: (Result<SignUpResult>) -> Unit) {
        runAsync(callback) {
            val body = JSONObject().put("email", email).put("password", password)
                .put("data", JSONObject().put("display_name", displayName))
            val json = request("POST", "/auth/v1/signup", body) as? JSONObject
                ?: throw IOException("Invalid registration response.")
            val token = json.optString("access_token")
            if (token.isBlank()) {
                SignUpResult(null, true)
            } else {
                val session = parseSession(json)
                save(context, session)
                SignUpResult(session, false)
            }
        }
    }

    fun resetPassword(email: String, callback: (Result<Unit>) -> Unit) {
        runAsync(callback) {
            request("POST", "/auth/v1/recover", JSONObject().put("email", email))
            Unit
        }
    }

    fun currentSession(context: Context): Session? {
        return try {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val id = p.getString("user_id", null) ?: return null
            Session(
                userId = id,
                email = p.getString("email", "").orEmpty(),
                displayName = p.getString("display_name", "").orEmpty(),
                accessToken = decrypt(p.getString("access_token", null) ?: return null),
                refreshToken = decrypt(p.getString("refresh_token", null) ?: return null),
                expiresAt = p.getLong("expires_at", 0L)
            )
        } catch (_: Exception) { null }
    }

    fun signOut(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun checkAccount(context: Context, session: Session, callback: (Result<String?>) -> Unit) {
        runAsync(callback) {
            val fresh = refreshIfNeeded(context, session)
            val profile = JSONObject()
                .put("id", fresh.userId)
                .put("display_name", fresh.displayName.ifBlank { fresh.email.substringBefore("@") })
                .put("last_seen", java.time.Instant.now().toString())
            request("POST", "/rest/v1/profiles?on_conflict=id", profile, fresh.accessToken,
                "resolution=merge-duplicates,return=minimal")
            val bans = request("GET",
                "/rest/v1/user_bans?select=reason&user_id=eq.${fresh.userId}", null, fresh.accessToken)
            val reason = if (bans is JSONArray && bans.length() > 0)
                bans.optJSONObject(0)?.optString("reason").orEmpty().ifBlank { "Account suspended" }
            else null
            reason
        }
    }

    private fun refreshIfNeeded(context: Context, session: Session): Session {
        if (session.expiresAt > System.currentTimeMillis() / 1000L + 90L) return session
        val json = request("POST", "/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", session.refreshToken)) as? JSONObject
            ?: throw IOException("Invalid session refresh response.")
        val fresh = parseSession(json)
        save(context, fresh)
        return fresh
    }

    private fun parseSession(json: JSONObject): Session {
        val user = json.optJSONObject("user") ?: throw IOException("Supabase did not return a user.")
        val metadata = user.optJSONObject("user_metadata") ?: JSONObject()
        val email = user.optString("email")
        return Session(
            userId = user.optString("id").takeIf { it.isNotBlank() } ?: throw IOException("Missing user ID."),
            email = email,
            displayName = metadata.optString("display_name").ifBlank { email.substringBefore("@") },
            accessToken = json.optString("access_token").takeIf { it.isNotBlank() } ?: throw IOException("Missing access token."),
            refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() } ?: throw IOException("Missing refresh token."),
            expiresAt = System.currentTimeMillis() / 1000L + json.optLong("expires_in", 3600L)
        )
    }

    private fun save(context: Context, session: Session) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("user_id", session.userId)
            .putString("email", session.email)
            .putString("display_name", session.displayName)
            .putString("access_token", encrypt(session.accessToken))
            .putString("refresh_token", encrypt(session.refreshToken))
            .putLong("expires_at", session.expiresAt)
            .apply()
    }

    private fun request(method: String, path: String, body: JSONObject?, accessToken: String? = null,
                        prefer: String? = null): Any {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("apikey", PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer ${accessToken ?: PUBLISHABLE_KEY}")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            if (prefer != null) setRequestProperty("Prefer", prefer)
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = try { JSONObject(text).optString("message").ifBlank { JSONObject(text).optString("msg") } }
                    catch (_: Exception) { "" }
                throw IOException(message.ifBlank { "Supabase request failed (HTTP $code)." })
            }
            if (text.isBlank()) return JSONObject()
            return if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun <T> runAsync(callback: (Result<T>) -> Unit, block: () -> T) {
        executor.execute {
            val result = runCatching(block)
            main.post { callback(result) }
        }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val iv = bytes.copyOfRange(0, 12)
        val encrypted = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    /** Authenticated GRIMI AI call. The provider secret stays on the server. */
    fun askGrimiAi(context: Context, messages: JSONArray, callback: (Result<JSONObject>) -> Unit) {
        runAsync(callback) {
            val session = currentSession(context) ?: throw IOException("Sign in to use GRIMI AI.")
            val fresh = refreshIfNeeded(context, session)
            val payload = JSONObject().put("device_id", installationId(context)).put("messages", messages)
            request("POST", "/functions/v1/grimi-ai", payload, fresh.accessToken) as? JSONObject
                ?: throw IOException("Invalid GRIMI AI response.")
        }
    }


    /** Owner-only device directory request; authorization is enforced by the Edge Function. */
    fun loadPrivateDeviceDirectory(context: Context, callback: (Result<JSONObject>) -> Unit) {
        runAsync(callback) {
            val session = currentSession(context) ?: throw IOException("Sign in first.")
            val fresh = refreshIfNeeded(context, session)
            request("POST", "/functions/v1/grimy-device-community",
                JSONObject().put("action", "admin_list"), fresh.accessToken) as? JSONObject
                ?: throw IOException("Invalid device directory response.")
        }
    }

    /** Deletes one installation only after the Edge Function verifies the owner JWT. */
    fun deletePrivateDevice(context: Context, installationId: String, callback: (Result<JSONObject>) -> Unit) {
        runAsync(callback) {
            val session = currentSession(context) ?: throw IOException("Sign in first.")
            val fresh = refreshIfNeeded(context, session)
            request("POST", "/functions/v1/grimy-device-community",
                JSONObject().put("action", "admin_delete").put("installation_id", installationId),
                fresh.accessToken) as? JSONObject ?: throw IOException("Invalid device directory response.")
        }
    }


    private fun installationId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString("installation_id", null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("installation_id", it).apply()
        }
    }

    /** Opt-in installation registration. Device metadata is visible only to the verified owner. */
    fun registerPrivateDevice(
        context: Context, manufacturer: String, model: String, androidVersion: String,
        sdkInt: Int, appVersion: String, appVersionCode: Int, primaryAbi: String,
        callback: (Result<JSONObject>) -> Unit
    ) {
        runAsync(callback) {
            val session = currentSession(context) ?: throw IOException("Sign in first.")
            val fresh = refreshIfNeeded(context, session)
            val payload = JSONObject()
                .put("action", "register")
                .put("installation_id", installationId(context))
                .put("manufacturer", manufacturer)
                .put("model", model)
                .put("android_version", androidVersion)
                .put("sdk_int", sdkInt)
                .put("app_version", appVersion)
                .put("app_version_code", appVersionCode)
                .put("primary_abi", primaryAbi)
            request("POST", "/functions/v1/grimy-device-community", payload, fresh.accessToken) as? JSONObject
                ?: throw IOException("Invalid device registration response.")
        }
    }

    fun unregisterPrivateDevice(context: Context, callback: (Result<JSONObject>) -> Unit) {
        runAsync(callback) {
            val session = currentSession(context) ?: throw IOException("Sign in first.")
            val fresh = refreshIfNeeded(context, session)
            request("POST", "/functions/v1/grimy-device-community",
                JSONObject().put("action", "unregister").put("installation_id", installationId(context)),
                fresh.accessToken) as? JSONObject ?: throw IOException("Invalid device removal response.")
        }
    }

}
