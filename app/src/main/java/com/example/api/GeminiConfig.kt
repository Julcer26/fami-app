package com.example.api

import android.util.Base64
import com.example.BuildConfig
import com.example.security.LocalCryptoBox
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Secure Gemini API Configuration & Cloud Function Proxy Resolver.
 *
 * Security Architecture (v4.0.0):
 * 1. Cloud Proxy First (Zero API Key on Device): Requests go authenticated with the user's Firebase
 *    ID Token (`Authorization: Bearer <idToken>`) to the Cloud Function `geminiGenerate`, which enforces
 *    monthly per-UID quotas and keeps the server Gemini API key strictly in Google Secret Manager.
 * 2. Optional User/Family Custom Key: Users who explicitly configure their own Gemini API key
 *    in Settings bypass shared quotas using local Keystore AES-256-GCM storage.
 * 3. Developer `.env` BuildConfig fallback (empty in production APKs).
 */
object GeminiConfig {
    private const val DEFAULT_CLOUD_PROXY_URL =
        "https://us-central1-hogar-finanzas-2026.cloudfunctions.net/geminiGenerate"

    private const val CACHE_TTL_MS = 15 * 60 * 1000L

    class AiQuotaReachedException(val limit: Int = 300, val month: String = "") :
        Exception("AI_QUOTA_REACHED")

    @Volatile
    private var cachedProxyUrl: String? = null

    @Volatile
    private var lastRemoteFetchMs: Long = 0L

    private val proxyHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun decodeIfEncoded(raw: String): String {
        val trimmed = LocalCryptoBox.decrypt(raw.trim()).trim()
        if (trimmed.isBlank() || trimmed.equals("MY_GEMINI_API_KEY", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) {
            return ""
        }
        if (trimmed.startsWith("AIza") || trimmed.startsWith("AQ.")) {
            return trimmed
        }
        return try {
            val decoded = String(Base64.decode(trimmed, Base64.DEFAULT), Charsets.UTF_8).trim()
            if (decoded.startsWith("AIza") || decoded.startsWith("AQ.")) decoded else trimmed
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun getBuildConfigKey(): String {
        return try {
            val field = BuildConfig::class.java.getDeclaredField("GEMINI_API_KEY")
            field.isAccessible = true
            val raw = (field.get(null) as? String).orEmpty()
            decodeIfEncoded(raw)
        } catch (_: Exception) {
            ""
        }
    }

    fun hasUsableCustomKey(customUserKey: String?): Boolean {
        if (customUserKey.isNullOrBlank()) return false
        return decodeIfEncoded(customUserKey).isNotBlank()
    }

    fun getApiKeys(customUserKey: String? = null): List<String> {
        val keys = LinkedHashSet<String>()
        if (!customUserKey.isNullOrBlank()) {
            val cleanCustom = decodeIfEncoded(customUserKey)
            if (cleanCustom.isNotBlank()) keys.add(cleanCustom)
        }
        getBuildConfigKey().takeIf { it.isNotBlank() }?.let { keys.add(it) }
        return keys.toList()
    }

    suspend fun resolveApiKeysSuspend(customUserKey: String? = null): List<String> {
        refreshRemoteConfigIfNeeded()
        return getApiKeys(customUserKey)
    }

    suspend fun refreshRemoteConfigIfNeeded(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && cachedProxyUrl != null && (now - lastRemoteFetchMs) < CACHE_TTL_MS) {
            return
        }
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return
        if (currentUser.uid.isBlank()) return

        val dbRef = FirebaseDatabase.getInstance().reference
        runCatching {
            val proxyUrlRaw = dbRef.child("config").child("gemini_proxy_url")
                .get().await().getValue(String::class.java).orEmpty()
            if (proxyUrlRaw.startsWith("https://")) {
                cachedProxyUrl = proxyUrlRaw.trim()
            }
            lastRemoteFetchMs = now
        }
    }

    /**
     * Calls the authenticated Firebase Cloud Function `geminiGenerate` with the user's Firebase ID token.
     * Throws [AiQuotaReachedException] if the server enforces monthly quota limit (HTTP 429).
     */
    suspend fun executeViaAuthenticatedCloudProxy(
        model: String,
        jsonPayload: JSONObject
    ): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        val idToken = runCatching { user.getIdToken(false).await()?.token }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null

        val proxyUrl = cachedProxyUrl?.takeIf { it.startsWith("https://") } ?: DEFAULT_CLOUD_PROXY_URL
        val wrapper = JSONObject().apply {
            put("model", model)
            put("payload", jsonPayload)
        }
        val body = wrapper.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(proxyUrl)
            .addHeader("Authorization", "Bearer $idToken")
            .post(body)
            .build()

        return try {
            proxyHttpClient.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    respBody.takeIf { it.isNotBlank() }
                } else if (response.code == 429 && respBody.contains("AI_QUOTA_REACHED")) {
                    val json = runCatching { JSONObject(respBody) }.getOrNull()
                    throw AiQuotaReachedException(
                        limit = json?.optInt("limit", 300) ?: 300,
                        month = json?.optString("month", "").orEmpty()
                    )
                } else {
                    null
                }
            }
        } catch (q: AiQuotaReachedException) {
            throw q
        } catch (_: Exception) {
            null
        }
    }

    val API_KEY: String
        get() = getApiKeys().firstOrNull() ?: ""
}
