package com.example.currency

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory + JSON-serializable persistent currency exchange rate snapshot (units per 1 USD).
 * Enables seamless offline-first operation without stale hardcoded country assumptions.
 */
object CurrencyRateStore {
    private val ratesPerUsd = ConcurrentHashMap<String, Double>().apply {
        put("USD", 1.0)
        put("USDT", 1.0)
    }

    @Volatile
    var lastUpdatedAtMs: Long = 0L
        private set

    fun hydrateFromJson(rawJson: String, updatedAtMs: Long = 0L) {
        if (updatedAtMs > lastUpdatedAtMs) {
            lastUpdatedAtMs = updatedAtMs
        }
        if (rawJson.isBlank()) return
        runCatching {
            val obj = JSONObject(rawJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val code = CountryCurrencyConfig.normalizeCurrencyCode(rawKey)
                val value = obj.optDouble(rawKey, 0.0)
                if (code.isNotBlank() && value > 0.0 && !value.isNaN() && !value.isInfinite()) {
                    ratesPerUsd[code] = value
                }
            }
        }
    }

    fun putRate(currencyCode: String, ratePerUsd: Double, timestampMs: Long = System.currentTimeMillis()) {
        val code = CountryCurrencyConfig.normalizeCurrencyCode(currencyCode)
        if (code == "NONE" || code.isBlank()) return
        if (code == "USD" || code == "USDT") {
            ratesPerUsd[code] = 1.0
            return
        }
        if (ratePerUsd > 0.0 && !ratePerUsd.isNaN() && !ratePerUsd.isInfinite()) {
            ratesPerUsd[code] = ratePerUsd
            if (timestampMs > lastUpdatedAtMs) {
                lastUpdatedAtMs = timestampMs
            }
        }
    }

    fun getRate(currencyCode: String): Double? {
        val code = CountryCurrencyConfig.normalizeCurrencyCode(currencyCode)
        if (code == "USD" || code == "USDT") return 1.0
        return ratesPerUsd[code]?.takeIf { it > 0.0 }
    }

    fun exportToJson(): String {
        val obj = JSONObject()
        ratesPerUsd.forEach { (k, v) ->
            if (v > 0.0 && !v.isNaN() && !v.isInfinite()) {
                obj.put(k, v)
            }
        }
        return obj.toString()
    }

    fun snapshotMap(): Map<String, Double> = HashMap(ratesPerUsd)
}
