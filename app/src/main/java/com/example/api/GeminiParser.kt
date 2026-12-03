package com.example.api

import android.graphics.Bitmap
import android.util.Log
import com.example.database.Transaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ParsedReceiptItem(
    val name: String,
    val amount: Double,
    val category: String = ""
)

data class ParsedReceipt(
    val transaction: Transaction,
    val items: List<ParsedReceiptItem> = emptyList()
)

object GeminiParser {
    private const val TAG = "GeminiParser"

    // Pinned GA Gemini models
    private val MODELS = listOf(
        "gemini-2.5-flash-lite",
        "gemini-2.5-flash"
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun scaleBitmapForReceipt(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val targetWidth = 1024

        if (width > targetWidth) {
            val ratio = height.toFloat() / width.toFloat()
            val newHeight = (targetWidth * ratio).toInt().coerceAtMost(3200)
            return Bitmap.createScaledBitmap(bitmap, targetWidth, newHeight, true)
        } else if (width < 500 && width > 0) {
            val ratio = height.toFloat() / width.toFloat()
            val newWidth = 800
            val newHeight = (newWidth * ratio).toInt().coerceAtMost(2800)
            return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
        }
        return bitmap
    }

    /**
     * Extracts the non-thought text from a Gemini candidate and normalizes it into a JSONObject,
     * automatically unwrapping JSON arrays (`[{...}]`) or markdown code fences (` ```json ... ``` `).
     */
    fun extractResultJsonObject(rawResponse: String): JSONObject? {
        val root = JSONObject(rawResponse)
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null

        val parts = candidates.getJSONObject(0)
            .optJSONObject("content")
            ?.optJSONArray("parts") ?: return null
        if (parts.length() == 0) return null

        var chosenText = ""
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val isThought = part.optBoolean("thought", false)
            val txt = part.optString("text", "").trim()
            if (!isThought && txt.isNotEmpty()) {
                chosenText = txt
            }
        }
        if (chosenText.isEmpty()) {
            chosenText = parts.optJSONObject(parts.length() - 1)?.optString("text", "")?.trim() ?: ""
        }
        if (chosenText.isEmpty()) return null

        var text = chosenText
        if (text.startsWith("```json", ignoreCase = true)) {
            text = text.substring(7).trim()
        } else if (text.startsWith("```")) {
            text = text.substring(3).trim()
        }
        if (text.endsWith("```")) {
            text = text.removeSuffix("```").trim()
        }

        // If wrapped in a JSON array [ { ... } ], unwrap first object
        if (text.startsWith("[")) {
            val arr = JSONArray(text)
            if (arr.length() > 0) {
                return arr.optJSONObject(0)
            }
        }

        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        if (firstBrace != -1 && lastBrace > firstBrace) {
            text = text.substring(firstBrace, lastBrace + 1)
        }

        return JSONObject(text)
    }

    private fun JSONObject.optNonNullString(key: String, default: String = ""): String {
        if (isNull(key)) return default
        val v = optString(key, default).trim()
        return if (v.isEmpty() || v.equals("null", ignoreCase = true)) default else v
    }

    private fun JSONObject.optFlexibleDouble(key: String, default: Double = 0.0): Double {
        if (isNull(key)) return default
        val num = optDouble(key, Double.NaN)
        if (!num.isNaN()) return num
        val rawStr = optString(key, "").replace("[^0-9.,]".toRegex(), "").replace(",", ".").trim()
        return rawStr.toDoubleOrNull() ?: default
    }

    /**
     * Executes request across available API keys and active models with fast failover.
     */
    private suspend fun executeGeminiRequest(
        jsonPayload: JSONObject,
        customUserKey: String? = null
    ): String? = withContext(Dispatchers.IO) {
        // 1. If no custom user key is overriding, try the authenticated Cloud Function proxy first
        // so the server-side Gemini API key is used without exposing any key on the client.
        if (!GeminiConfig.hasUsableCustomKey(customUserKey)) {
            for (model in MODELS) {
                try {
                    val proxyResp = GeminiConfig.executeViaAuthenticatedCloudProxy(model, jsonPayload)
                    if (!proxyResp.isNullOrEmpty()) {
                        return@withContext proxyResp
                    }
                } catch (q: GeminiConfig.AiQuotaReachedException) {
                    throw q
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Proxy unavailable or returned error; fall through to next model / direct key
                }
            }
        }

        // 2. Resolve keys from custom user key, authenticated RTDB /secure_config vault, or BuildConfig
        val apiKeys = GeminiConfig.resolveApiKeysSuspend(customUserKey)
        if (apiKeys.isEmpty()) return@withContext null

        val requestBody = jsonPayload.toString().toRequestBody("application/json".toMediaType())

        for (apiKey in apiKeys) {
            for (model in MODELS) {
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                var retries = 0
                val maxRetries = 2

                while (retries < maxRetries) {
                    try {
                        val request = Request.Builder()
                            .url(url)
                            .post(requestBody)
                            .build()

                        client.newCall(request).execute().use { response ->
                            if (response.isSuccessful) {
                                val body = response.body?.string()?.trim()
                                if (!body.isNullOrEmpty()) {
                                    return@withContext body
                                } else {
                                    Log.w(TAG, "Model $model returned empty 2xx body")
                                    break // Prevent infinite loop on empty 2xx body
                                }
                            } else if (response.code == 429 || response.code == 503) {
                                Log.w(TAG, "Model $model status ${response.code} (attempt ${retries + 1}/$maxRetries)")
                                retries++
                                if (retries < maxRetries) {
                                    delay(450L * retries)
                                }
                            } else {
                                Log.e(TAG, "Model $model HTTP ${response.code}: ${response.body?.string()?.take(200)}")
                                break // Try next model immediately
                            }
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        Log.e(TAG, "Exception calling Gemini $model", e)
                        break // Fail over to next model immediately on timeout/network error
                    }
                }
            }
        }
        return@withContext null
    }

    suspend fun parseTextToTransaction(
        userInput: String,
        user: String,
        availableCategories: List<String>,
        customUserKey: String? = null,
        appLanguage: String = "es",
        countryCode: String = "VE",
        primaryCurrency: String = "VES",
        secondaryCurrency: String = "USD"
    ): Triple<Transaction?, String?, String> = withContext(Dispatchers.IO) {
        val isEn = appLanguage.trim().lowercase().startsWith("en")
        val validCats = availableCategories.ifEmpty {
            if (isEn) listOf("Food", "Utilities", "Transport", "Home", "Other")
            else listOf("Alimentos", "Servicios", "Transporte", "Hogar", "Otros")
        }
        val categoriesStr = validCats.joinToString { "\"$it\"" }
        val defaultCurrency = com.example.currency.CountryCurrencyConfig.normalizeCurrencyCode(primaryCurrency)
            .takeIf { it != "NONE" } ?: "USD"
        val secCurr = com.example.currency.CountryCurrencyConfig.normalizeCurrencyCode(secondaryCurrency)
        val currencyHints = listOfNotNull(defaultCurrency, secCurr.takeIf { it != "NONE" }, "USD", "EUR", "USDT").distinct().joinToString(", ")

        val systemInstruction = if (isEn) {
            """
            You are a personal & family finance assistant in English (user country: $countryCode).
            Analyze the user's text describing an expense, purchase, payment or income and extract structured data as a SINGLE strict JSON object (NEVER return an array, always {...}).
            Classify it into ONE of these valid categories: [ $categoriesStr ].

            Currency detection:
            - Active currencies for this user: $currencyHints.
            - Recognize explicit symbols/words ($/USD, €/EUR, USDT/Tether, Bs/VES, COP, MXN, ARS, CLP, PEN, BRL, GBP, etc.).
            - If no currency is mentioned explicitly, default to "$defaultCurrency".
            - If the text describes receiving income, salary, refund or deposit, set "isIncome": true (default false).

            Required JSON structure:
            {
              "amount": 45.0,
              "currency": "$defaultCurrency",
              "category": "${validCats.first()}",
              "description": "Short clear description in English",
              "isIncome": false,
              "date": null
            }
            If there is no numeric amount, return: { "error": "Please include the amount (e.g. Spent $25 on groceries)" }
            """.trimIndent()
        } else {
            """
            Eres un asistente de finanzas familiares y personales (país del usuario: $countryCode).
            Analiza la frase del usuario que describe un gasto, compra, pago o ingreso y extrae los datos en un ÚNICO objeto JSON estricto (NUNCA devuelvas un array, devuelve siempre {...}).
            Clasifica el movimiento en UNA de estas categorías válidas: [ $categoriesStr ].

            Detecta la moneda:
            - Monedas configuradas del usuario: $currencyHints.
            - Reconoce cualquier divisa explícita (bs/bolívares->VES, $/USD, €/EUR, USDT, COP, MXN, ARS, CLP, PEN, BRL, DOP, CRC, GBP, etc.).
            - Si no se menciona explícitamente otra moneda, usa "$defaultCurrency" por defecto.
            - Si indica un ingreso, sueldo, pago recibido o abono, incluye "isIncome": true (por defecto false).

            Estructura JSON obligatoria (un único objeto JSON):
            {
              "amount": 45.0,
              "currency": "$defaultCurrency",
              "category": "${validCats.first()}",
              "description": "Descripción breve en español",
              "isIncome": false,
              "date": null
            }
            Si la frase no tiene ningún monto numérico, devuelve: { "error": "Por favor incluye el monto del gasto (ej: Gasté 25$ en supermercado)" }
            """.trimIndent()
        }

        val jsonRequest = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", userInput) })
                    })
                })
            })
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", systemInstruction) })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.1)
                put("maxOutputTokens", 1024)
            })
        }

        val rawResponse = try {
            executeGeminiRequest(jsonRequest, customUserKey)
        } catch (q: GeminiConfig.AiQuotaReachedException) {
            return@withContext Triple(
                null,
                if (isEn) "Monthly free AI quota reached (${q.limit} calls). You can keep logging manually or add a personal API key in Settings."
                else "Alcanzaste el límite mensual gratuito de IA (${q.limit} consultas). Puedes seguir anotando manualmente o usar tu clave en Ajustes.",
                ""
            )
        } ?: return@withContext Triple(
            null,
            if (isEn) "AI service is temporarily busy. Please try again in a few seconds."
            else "El servicio de IA está ocupado temporalmente. Intenta de nuevo en unos segundos.",
            ""
        )

        try {
            val resultJson = extractResultJsonObject(rawResponse)
                ?: return@withContext Triple(null, "No se recibió respuesta válida de la IA.", "")

            val errorField = resultJson.optNonNullString("error")
            if (errorField.isNotEmpty()) {
                return@withContext Triple(null, errorField, "")
            }

            val amount = resultJson.optFlexibleDouble("amount", 0.0)
            if (amount <= 0.0) {
                return@withContext Triple(null, "No se detectó un monto válido en tu mensaje. Ejemplo: 'Gasté 20$ en farmacia'.", "")
            }

            val rawCurrency = resultJson.optNonNullString("currency", "USD").uppercase().trim()
            val currency = resolveSupportedCurrency(rawCurrency)
            val rawCat = resultJson.optNonNullString("category", validCats.first())
            val matchedCategory = validCats.find { it.equals(rawCat, ignoreCase = true) } ?: validCats.first()
            val description = resultJson.optNonNullString("description", userInput.trim()).replace(Regex("[\\r\\n]+"), " ").trim()
            val isIncome = resultJson.optBoolean("isIncome", false)
            val dateStr = resultJson.optNonNullString("date", "")
            val parsedDate = if (dateStr.isNotBlank()) {
                try {
                    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(dateStr)?.time ?: System.currentTimeMillis()
                } catch (e: Exception) {
                    System.currentTimeMillis()
                }
            } else {
                System.currentTimeMillis()
            }

            val tx = Transaction(
                amount = amount,
                category = matchedCategory,
                description = description,
                date = parsedDate,
                registeredBy = user,
                currency = currency,
                originalAmount = amount,
                isIncome = isIncome
            )

            val symbol = com.example.currency.CountryCurrencyConfig.getCurrencySymbol(currency)
            return@withContext Triple(tx, null, "Gasto detectado: $amount $symbol ($currency) en '$description' [$matchedCategory]")
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "JSON parse error in parseTextToTransaction", e)
            return@withContext Triple(null, "No se pudo interpretar la respuesta: ${e.localizedMessage}", "")
        }
    }

    suspend fun parseReceiptImage(
        bitmap: Bitmap,
        user: String,
        availableCategories: List<String>,
        customUserKey: String? = null,
        appLanguage: String = "es",
        countryCode: String = "VE",
        primaryCurrency: String = "VES",
        secondaryCurrency: String = "USD"
    ): Triple<ParsedReceipt?, String?, String> = withContext(Dispatchers.IO) {
        val isEn = appLanguage.trim().lowercase().startsWith("en")
        val base64Image = try {
            val scaled = scaleBitmapForReceipt(bitmap)
            val outputStream = java.io.ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 80, outputStream)
            android.util.Base64.encodeToString(outputStream.toByteArray(), android.util.Base64.NO_WRAP)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Error encoding image", e)
            return@withContext Triple(null, if (isEn) "Could not process receipt photo" else "No se pudo procesar la foto del recibo", "")
        }

        val validCats = availableCategories.ifEmpty {
            if (isEn) listOf("Food", "Utilities", "Transport", "Home", "Other")
            else listOf("Alimentos", "Servicios", "Transporte", "Hogar", "Otros")
        }
        val categoriesStr = validCats.joinToString { "\"$it\"" }
        val defaultCurrency = com.example.currency.CountryCurrencyConfig.normalizeCurrencyCode(primaryCurrency)
            .takeIf { it != "NONE" } ?: "USD"
        val taxRule = if (countryCode.equals("VE", ignoreCase = true)) {
            if (isEn)
                "- TAX RULE (VE): Do NOT list IVA/IGTF as standalone lines; if an item is taxed at 16% VAT without tax included, adjust it by 1.16, otherwise keep final total accurate."
            else
                "- REGLA DE IVA / IMPUESTOS (VE): NO incluyas IVA/IGTF como líneas separadas; para productos gravados sin impuesto sumado usa precio final con IVA (16%), y para exentos mantén su precio exacto."
        } else {
            if (isEn)
                "- TAX RULE: Do NOT list sales tax/VAT as separate items; align item prices with their final receipt amounts so the sum matches the total paid."
            else
                "- REGLA DE IMPUESTOS: NO incluyas IVA/impuestos como líneas separadas; refleja los montos finales por ítem según la factura del país ($countryCode)."
        }

        val systemInstruction = if (isEn) {
            """
            You are an ultra-accurate receipt, invoice and bank transfer screenshot extractor (user country: $countryCode).
            Analyze the image and return a SINGLE strict JSON object (NEVER an array):
            - "amount": Final total paid (Double).
            - "currency": 3-4 letter ISO/crypto code detected on the receipt (USD, EUR, VES, COP, MXN, ARS, CLP, PEN, BRL, USDT, GBP, etc.). Default to "$defaultCurrency" if ambiguous.
            - "category": One category from [ $categoriesStr ].
            - "description": Store name, bank or general concept in English.
            - "date": "YYYY-MM-DD" or null.
            - "items": Line-item breakdown (if visible).
              $taxRule
              Each item has: "name", "amount" (Double), "category" from [ $categoriesStr ].

            Required JSON structure:
            {
              "amount": 0.0,
              "currency": "$defaultCurrency",
              "category": "${validCats.first()}",
              "description": "Store or concept",
              "date": null,
              "items": [
                { "name": "Item", "amount": 0.0, "category": "${validCats.first()}" }
              ]
            }
            If no readable receipt or amount is present, return: { "error": "No readable receipt or amount detected in the image" }
            """.trimIndent()
        } else {
            """
            Eres un extractor ultra-preciso de recibos, facturas y comprobantes de pago (país del usuario: $countryCode).
            Analiza la imagen proporcionada y extrae los datos en un ÚNICO objeto JSON estricto (NUNCA devuelvas un array JSON):
            - "amount": Monto total final pagado (Double).
            - "currency": Código de moneda real de la factura o comprobante (VES, USD, EUR, USDT, COP, MXN, ARS, CLP, PEN, BRL, DOP, CRC, GBP, etc.). Si es ambiguo usa "$defaultCurrency".
            - "category": Clasifica el gasto en una categoría de: [ $categoriesStr ].
            - "description": Nombre del comercio, tienda, banco o concepto general (ej. "Supermercado", "Pago Móvil", "Zelle").
            - "date": "YYYY-MM-DD" o null.
            - "items": Lista desglosada con los productos comprados (si aparecen en la imagen).
              $taxRule
              Cada ítem contiene: "name", "amount" (Double), "category" de [ $categoriesStr ].

            Estructura JSON obligatoria (un único objeto JSON):
            {
              "amount": 0.0,
              "currency": "$defaultCurrency",
              "category": "${validCats.first()}",
              "description": "Nombre tienda o concepto",
              "date": null,
              "items": [
                { "name": "Producto", "amount": 0.0, "category": "${validCats.first()}" }
              ]
            }
            Si la imagen no contiene ningún recibo, factura ni monto legible, devuelve: { "error": "No se pudo identificar un recibo o monto legible en la imagen" }
            """.trimIndent()
        }

        val jsonRequest = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply {
                            put("inlineData", JSONObject().apply {
                                put("mimeType", "image/jpeg")
                                put("data", base64Image)
                            })
                        })
                        put(JSONObject().apply {
                            put(
                                "text",
                                if (isEn) "Read this receipt or payment screenshot and return strictly the JSON object with total, currency, merchant, date and items."
                                else "Lee esta factura o comprobante y devuelve únicamente el objeto JSON con el total, moneda, comercio, fecha e ítems."
                            )
                        })
                    })
                })
            })
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", systemInstruction) })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.1)
                put("maxOutputTokens", 4096)
            })
        }

        val rawResponse = try {
            executeGeminiRequest(jsonRequest, customUserKey)
        } catch (q: GeminiConfig.AiQuotaReachedException) {
            return@withContext Triple(
                null,
                if (isEn) "Monthly free AI quota reached (${q.limit} calls). You can keep logging manually or add your key in Settings."
                else "Alcanzaste el límite mensual gratuito de IA (${q.limit} consultas). Puedes seguir anotando manualmente o configurar tu clave en Ajustes.",
                ""
            )
        } ?: return@withContext Triple(
            null,
            if (isEn) "AI receipt reader is temporarily busy. Please try again in a few seconds."
            else "El lector de facturas con IA está ocupado temporalmente. Intenta de nuevo en unos segundos.",
            ""
        )

        try {
            val resultJson = extractResultJsonObject(rawResponse)
                ?: return@withContext Triple(null, "No se recibió respuesta válida del lector de recibos.", "")

            val errorField = resultJson.optNonNullString("error")
            if (errorField.isNotEmpty()) {
                return@withContext Triple(null, errorField, "")
            }

            val rawCategory = resultJson.optNonNullString("category", validCats.first())
            val matchedCategory = validCats.find { it.equals(rawCategory, ignoreCase = true) } ?: validCats.first()

            val itemsList = mutableListOf<ParsedReceiptItem>()
            val itemsArray = resultJson.optJSONArray("items")
            if (itemsArray != null) {
                for (i in 0 until itemsArray.length()) {
                    val itemObj = itemsArray.optJSONObject(i) ?: continue
                    val name = itemObj.optNonNullString("name", "").trim()
                    val itemAmt = itemObj.optFlexibleDouble("amount", 0.0)
                    val itemCatRaw = itemObj.optNonNullString("category", matchedCategory)
                    val validCat = validCats.find { it.equals(itemCatRaw, ignoreCase = true) } ?: matchedCategory
                    if (name.isNotBlank() && itemAmt > 0.0) {
                        itemsList.add(ParsedReceiptItem(name = name, amount = itemAmt, category = validCat))
                    }
                }
            }

            var amount = resultJson.optFlexibleDouble("amount", 0.0)
            if (amount <= 0.0 && itemsList.isNotEmpty()) {
                amount = itemsList.sumOf { it.amount }
            }
            if (amount <= 0.0) {
                return@withContext Triple(null, "No se detectó un monto total legible en la imagen. Asegúrate de que la factura esté bien enfocada.", "")
            }

            val rawCurrency = resultJson.optNonNullString("currency", "USD").uppercase().trim()
            val currency = resolveSupportedCurrency(rawCurrency)
            val description = resultJson.optNonNullString("description", "Recibo escaneado")
                .replace(Regex("[\\r\\n]+"), " ")
                .trim()
                .ifBlank { "Recibo escaneado" }

            val dateStr = resultJson.optNonNullString("date", "")
            val parsedDate = if (dateStr.isNotBlank()) {
                try {
                    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(dateStr)?.time ?: System.currentTimeMillis()
                } catch (e: Exception) {
                    System.currentTimeMillis()
                }
            } else {
                System.currentTimeMillis()
            }

            val tx = Transaction(
                amount = amount,
                category = matchedCategory,
                description = description,
                date = parsedDate,
                registeredBy = user,
                currency = currency,
                originalAmount = amount
            )

            val parsedReceipt = ParsedReceipt(tx, itemsList)
            val symbol = com.example.currency.CountryCurrencyConfig.getCurrencySymbol(currency)
            val itemsDesc = if (itemsList.isNotEmpty()) " con ${itemsList.size} ítems desglosados" else ""
            val successMsg = "Factura procesada: $amount $symbol ($currency) en '$description'$itemsDesc"
            return@withContext Triple(parsedReceipt, null, successMsg)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Receipt parse exception", e)
            return@withContext Triple(null, "Error al interpretar la factura: ${e.localizedMessage}", "")
        }
    }

    internal fun resolveSupportedCurrency(rawCurrency: String): String {
        val clean = rawCurrency.uppercase().trim()
        if (clean.contains("USDT") || clean.contains("TETHER")) return "USDT"
        if (clean.contains("BS") || clean.contains("VES") || clean.contains("BOL")) return "VES"
        if (clean.contains("EUR") || clean.contains("€")) return "EUR"
        val normalized = com.example.currency.CountryCurrencyConfig.normalizeCurrencyCode(clean)
        val supportedCodes = com.example.currency.CountryCurrencyConfig.SUPPORTED_COUNTRIES.map { it.localCurrency.uppercase() }.toSet() +
            setOf("USD", "USDT", "VES", "EUR", "COP", "MXN", "ARS", "CLP", "PEN", "BRL", "UYU", "PYG", "BOB", "CRC", "DOP", "GTQ", "HNL", "NIO", "PAB", "GBP", "CAD")
        return if (normalized in supportedCodes) normalized else "USD"
    }
}
