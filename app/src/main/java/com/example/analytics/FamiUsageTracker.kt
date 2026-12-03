package com.example.analytics

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Telemetría de producto first-party y anónima de Fami.
 * - Cero rastreadores publicitarios de terceros (0 ad SDKs).
 * - Cero PII, cero montos, cero descripciones ni correos.
 * - Solo incrementa contadores agregados por mes (YYYY-MM) en Firebase RTDB
 *   para medir qué funciones son más útiles, retención D1/D7 y embudo AARRR.
 * - Se activa automáticamente tras aceptar Términos y Política de Privacidad.
 */
object FamiUsageTracker {

    private const val PREFS_NAME = "fami_usage_analytics_prefs"
    private const val KEY_ENABLED = "analytics_enabled"
    private const val KEY_PENDING_EVENTS = "pending_anonymous_events"
    private const val KEY_FIRST_TX_TRACKED = "first_tx_tracked"
    private const val KEY_LAST_DAILY_PREFIX = "daily_"

    const val FEATURE_APP_OPEN = "app_open"
    const val FEATURE_TAB_INICIO = "tab_inicio"
    const val FEATURE_TAB_CUENTAS = "tab_cuentas"
    const val FEATURE_TAB_TAREAS = "tab_tareas"
    const val FEATURE_TAB_COMPRAS = "tab_compras"
    const val FEATURE_TAB_METAS = "tab_metas"
    const val FEATURE_TX_MANUAL = "tx_manual"
    const val FEATURE_TX_VOICE_NLP = "tx_voice_nlp"
    const val FEATURE_TX_RECEIPT_SCAN = "tx_receipt_scan"
    const val FEATURE_WALLET_TRANSFER = "wallet_transfer"
    const val FEATURE_WIDGET_WRITE = "widget_write"
    const val FEATURE_WIDGET_VOICE = "widget_voice"
    const val FEATURE_WIDGET_SCAN = "widget_scan"
    const val FEATURE_WIDGET_GALLERY = "widget_gallery"
    const val FEATURE_CHORE_CREATED = "chore_created"
    const val FEATURE_SHOPPING_ADDED = "shopping_added"
    const val FEATURE_GOAL_CREATED = "goal_created"
    const val FEATURE_NOTE_CREATED = "note_created"
    const val FEATURE_RECURRING_PAID = "recurring_paid"
    const val FEATURE_AI_DIAGNOSIS = "ai_diagnosis"
    const val FEATURE_CSV_EXPORT = "csv_export"
    const val FEATURE_OTA_CHECK = "ota_check"
    const val FEATURE_DARK_MODE_ON = "theme_dark_enabled"
    const val FEATURE_MODE_INDIVIDUAL = "mode_individual_active"
    const val FEATURE_MODE_FAMILIAR = "mode_familiar_active"
    const val FEATURE_FAMILY_INVITE_SHARED = "family_invite_shared"
    const val FEATURE_FAMILY_JOINED_CODE = "family_joined_by_code"

    // AARRR Funnel Events (v4.0.0+)
    const val FEATURE_ONBOARDING_STARTED = "onboarding_started"
    const val FEATURE_ONBOARDING_COMPLETED = "onboarding_completed"
    const val FEATURE_AUTH_SIGNUP_GOOGLE = "auth_signup_google"
    const val FEATURE_AUTH_SIGNUP_EMAIL = "auth_signup_email"
    const val FEATURE_FIRST_TX_LOGGED = "first_tx_logged"
    const val FEATURE_WIDGET_TX_COMPLETED = "widget_tx_completed"
    const val FEATURE_RECEIPT_SCAN_SUCCESS = "receipt_scan_success"
    const val FEATURE_AI_QUOTA_REACHED = "ai_quota_reached"

    internal fun currentMonthKey(timestampMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy-MM", Locale.US).format(Date(timestampMs))
    }

    internal fun currentDayKey(timestampMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestampMs))
    }

    internal fun sanitizeFeatureKey(raw: String): String {
        return raw.trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .take(48)
    }

    fun isEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    /**
     * Registra un incremento anónimo de uso para una función en el mes actual.
     * Si aún no hay sesión de Firebase (ej. durante Onboarding), encola localmente hasta autenticar.
     */
    fun track(context: Context, featureKey: String) {
        if (!isEnabled(context)) return
        val cleanKey = sanitizeFeatureKey(featureKey)
        if (cleanKey.isBlank()) return
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (FirebaseAuth.getInstance().currentUser == null) {
                val pending = prefs.getString(KEY_PENDING_EVENTS, "").orEmpty()
                    .split(",")
                    .filter { it.isNotBlank() }
                    .toMutableList()
                if (pending.size < 25) {
                    pending.add(cleanKey)
                    prefs.edit().putString(KEY_PENDING_EVENTS, pending.joinToString(",")).apply()
                }
                return@runCatching
            }
            pushIncrement(cleanKey)
        }
    }

    fun flushPendingEvents(context: Context) {
        if (!isEnabled(context)) return
        runCatching {
            if (FirebaseAuth.getInstance().currentUser == null) return@runCatching
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawPending = prefs.getString(KEY_PENDING_EVENTS, "").orEmpty()
            if (rawPending.isBlank()) return@runCatching
            prefs.edit().remove(KEY_PENDING_EVENTS).apply()
            rawPending.split(",")
                .map { sanitizeFeatureKey(it) }
                .filter { it.isNotBlank() }
                .forEach { pushIncrement(it) }
        }
    }

    fun trackFirstTransactionOnce(context: Context) {
        if (!isEnabled(context)) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_FIRST_TX_TRACKED, false)) return
        prefs.edit().putBoolean(KEY_FIRST_TX_TRACKED, true).apply()
        track(context, FEATURE_FIRST_TX_LOGGED)
    }

    /**
     * Registra un evento a lo sumo una vez al día por dispositivo.
     */
    fun trackOnceDaily(context: Context, featureKey: String) {
        if (!isEnabled(context)) return
        val cleanKey = sanitizeFeatureKey(featureKey)
        if (cleanKey.isBlank()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = currentDayKey()
        val prefKey = "$KEY_LAST_DAILY_PREFIX$cleanKey"
        if (prefs.getString(prefKey, null) == today) return
        prefs.edit().putString(prefKey, today).apply()
        track(context, cleanKey)
    }

    private fun pushIncrement(cleanKey: String) {
        val monthKey = currentMonthKey()
        FirebaseDatabase.getInstance().reference
            .child("analytics_monthly")
            .child(monthKey)
            .child("features")
            .child(cleanKey)
            .setValue(ServerValue.increment(1L))
    }
}
