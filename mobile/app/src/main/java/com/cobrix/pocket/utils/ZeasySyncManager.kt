package com.cobrix.pocket.utils

import android.content.Context
import android.util.Log
import com.cobrix.pocket.data.model.CountryCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Gestor de sincronización entre la aplicación móvil Zeasy y el backend Zeasy Hub (CIEM).
 * Maneja el registro automático del dispositivo y la validación en tiempo real de licencias PRO.
 */
object ZeasySyncManager {

    private const val TAG = "ZeasySyncManager"
    private const val PREFS_NAME = "zeasy_backend_prefs"
    private const val KEY_SERVER_URL = "custom_server_url"

    // URL oficial de producción en GCP Cloud Run
    const val PRODUCTION_SERVER_URL = "https://zeasy-app-902301530733.europe-west1.run.app"
    const val LOCAL_DEV_LAN_URL = "http://192.168.0.191:8088"
    const val LOCAL_DEV_EMULATOR_URL = "http://10.0.2.2:8088"

    fun getServerUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SERVER_URL, PRODUCTION_SERVER_URL) ?: PRODUCTION_SERVER_URL
    }

    fun setServerUrl(context: Context, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SERVER_URL, url.trim().removeSuffix("/")).apply()
    }

    /**
     * Sincroniza el dispositivo con el backend CIEM:
     * 1. Registra o actualiza el dispositivo (device_id, nombre de negocio, teléfono)
     * 2. Consulta si la licencia PRO está activa o fue extendida en el panel
     * 3. Retorna true si el estado PRO fue actualizado
     */
    suspend fun syncWithBackend(context: Context): Boolean = withContext(Dispatchers.IO) {
        val deviceId = PlanCapabilityManager.getDeviceId(context)
        val profile = PreferencesHelper.getUserProfile(context)
        val baseUrl = getServerUrl(context)

        try {
            // 1. Registro / Actualización silenciosa de dispositivo
            val registerUrl = URL("$baseUrl/api/v1/license/register")
            val regConn = registerUrl.openConnection() as HttpURLConnection
            regConn.requestMethod = "POST"
            regConn.setRequestProperty("Content-Type", "application/json")
            regConn.setRequestProperty("Accept", "application/json")
            regConn.connectTimeout = 4000
            regConn.readTimeout = 4000
            regConn.doOutput = true

            val regPayload = JSONObject().apply {
                put("device_id", deviceId)
                put("merchant_name", profile.merchantName.ifEmpty { "Comercio Zeasy" })
                put("phone", profile.phoneNumber)
                put("doc_id", profile.idCard)
                put("email", profile.email)
                put("country_code", PreferencesHelper.getCountryCode(context).isoCode)
                put("app_version", com.cobrix.pocket.BuildConfig.VERSION_NAME)
            }

            val writer = OutputStreamWriter(regConn.outputStream)
            writer.write(regPayload.toString())
            writer.flush()
            writer.close()

            val regCode = regConn.responseCode
            regConn.disconnect()
            Log.d(TAG, "Registro de dispositivo $deviceId en Zeasy Hub: código $regCode")

            // 2. Consulta y validación remota de estado de licencia y país asignado
            val checkUrl = URL("$baseUrl/api/v1/license/check?device_id=$deviceId")
            val checkConn = checkUrl.openConnection() as HttpURLConnection
            checkConn.requestMethod = "GET"
            checkConn.setRequestProperty("Accept", "application/json")
            checkConn.connectTimeout = 4000
            checkConn.readTimeout = 4000

            if (checkConn.responseCode == HttpURLConnection.HTTP_OK) {
                val reader = BufferedReader(InputStreamReader(checkConn.inputStream))
                val sb = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    sb.append(line)
                }
                reader.close()
                checkConn.disconnect()

                val json = JSONObject(sb.toString())
                syncMirrorPrefsFromJson(context, json)

                // Sincronizar País de Operación si fue modificado desde el Panel Web Admin
                var countryChangedByServer = false
                if (!PreferencesHelper.isFirstLaunch(context) && json.has("country_code")) {
                    val serverCountryIso = json.optString("country_code", "").trim().uppercase(Locale.ROOT)
                    if (serverCountryIso in setOf("VE", "CO", "AR")) {
                        val remoteCountry = CountryCode.fromIso(serverCountryIso)
                        val localCountry = PreferencesHelper.getCountryCode(context)
                        if (remoteCountry != localCountry) {
                            PreferencesHelper.setCountryCode(context, remoteCountry)
                            countryChangedByServer = true
                            Log.i(TAG, "🌎 País actualizado remotamente desde el Panel Web Admin: ${localCountry.isoCode} -> ${remoteCountry.isoCode}")
                        }
                    }
                }

                // Sincronizar precios y paquetes remotos de Zippy PRO configurados en el panel admin
                val pricingJson = json.optJSONObject("pricing")
                if (pricingJson != null) {
                    val p1 = pricingJson.optDouble("price_1m", 2.99)
                    val p3 = pricingJson.optDouble("price_3m", 7.99)
                    val p12 = pricingJson.optDouble("price_12m", 29.99)
                    PreferencesHelper.savePricing(context, p1, p3, p12)
                    Log.d(TAG, "💰 Precios remotos Zippy actualizados: 1m=\$$p1, 3m=\$$p3, 12m=\$$p12")
                }

                // Sincronizar modo revisión / edición abierta desde el portal admin si está presente
                if (json.has("play_store_review_mode")) {
                    val remoteReview = json.optBoolean("play_store_review_mode", false)
                    PlanCapabilityManager.setServerReviewMode(context, remoteReview)
                }

                // En modo revisión de Google Play, no permitir degradación a plan básico ni marcar vencimiento
                if (PlanCapabilityManager.isReviewMode(context)) {
                    Log.i(TAG, "⭐ Modo Revisión Google Play activo: Conservando estado PRO ilimitado sin degradación.")
                    return@withContext countryChangedByServer
                }

                // Si tiene una suscripción oficial activa de Google Play Store, preservarla sin degradar por backend
                if (PlanCapabilityManager.isGooglePlaySubscription(context) && PlanCapabilityManager.isPro(context)) {
                    Log.i(TAG, "⭐ Suscripción Google Play Store activa localmente: conservando estado PRO.")
                    return@withContext countryChangedByServer
                }

                val isPro = json.optBoolean("is_pro", false)
                val remainingDays = json.optInt("remaining_days", 0)
                val proExpiresAt = json.optString("pro_expires_at", "")
                val trialEndsAt = json.optString("trial_ends_at", "")
                val planType = json.optString("plan_type", "BASIC")
                val trialUsed = json.optBoolean("trial_used", false) || trialEndsAt.isNotEmpty()

                if (trialUsed && !isPro) {
                    val expirationMs = parseIsoDateOrAddDays(trialEndsAt, 0)
                    PlanCapabilityManager.markTrialUsed(context, expirationMs)
                }

                val wasPro = PlanCapabilityManager.isPro(context)

                if (isPro && remainingDays > 0) {
                    if (planType.equals("TRIAL", ignoreCase = true)) {
                        val expirationMs = parseIsoDateOrAddDays(trialEndsAt, remainingDays)
                        PlanCapabilityManager.setServerTrialExpiration(context, expirationMs)
                        Log.i(TAG, "⏳ Zippy TRIAL verificado en el servidor: $remainingDays días restantes")
                    } else {
                        val expirationMs = parseIsoDateOrAddDays(proExpiresAt, remainingDays)
                        PlanCapabilityManager.setServerProExpiration(context, expirationMs)
                        Log.i(TAG, "⭐ Zippy PRO verificado en el servidor: $remainingDays días restantes")
                    }
                    return@withContext (!wasPro) || countryChangedByServer
                } else if (!isPro) {
                    // Si el dispositivo tiene una prueba local activa no sincronizada aún con el backend, intentamos reportarla
                    if (PlanCapabilityManager.isTrial(context)) {
                        val trialSynced = activateTrialOnServer(context)
                        if (trialSynced) {
                            Log.i(TAG, "⏳ Prueba local de 7 días sincronizada exitosamente con Zippy Hub")
                            return@withContext true
                        }
                    } else if (planType.equals("BASIC", ignoreCase = true) && wasPro) {
                        PlanCapabilityManager.resetToFree(context)
                        Log.i(TAG, "⬇️ Dispositivo degradado a Plan Básico por el servidor de Zippy Hub")
                        return@withContext true
                    } else if (wasPro) {
                        PlanCapabilityManager.clearProExpiration(context)
                        return@withContext true
                    }
                }
                return@withContext countryChangedByServer
            } else {
                checkConn.disconnect()
            }
        } catch (e: Exception) {
            // Falla de conexión silenciosa: Modo offline-first garantizado
            Log.w(TAG, "Backend Zippy Hub no disponible en $baseUrl (${e.localizedMessage}). Continuando en modo local.")
        }
        return@withContext false
    }

    /**
     * Registra en el servidor el país seleccionado por el usuario en la primera instalación.
     */
    suspend fun updateInitialCountryOnServer(context: Context, countryCode: CountryCode): Boolean = withContext(Dispatchers.IO) {
        val deviceId = PlanCapabilityManager.getDeviceId(context)
        val profile = PreferencesHelper.getUserProfile(context)
        val baseUrl = getServerUrl(context)

        try {
            val registerUrl = URL("$baseUrl/api/v1/license/register")
            val regConn = registerUrl.openConnection() as HttpURLConnection
            regConn.requestMethod = "POST"
            regConn.setRequestProperty("Content-Type", "application/json")
            regConn.setRequestProperty("Accept", "application/json")
            regConn.connectTimeout = 5000
            regConn.readTimeout = 5000
            regConn.doOutput = true

            val regPayload = JSONObject().apply {
                put("device_id", deviceId)
                put("merchant_name", profile.merchantName.ifEmpty { "Comercio Zeasy" })
                put("phone", profile.phoneNumber)
                put("doc_id", profile.idCard)
                put("email", profile.email)
                put("country_code", countryCode.isoCode)
                put("force_country", true)
                put("app_version", com.cobrix.pocket.BuildConfig.VERSION_NAME)
            }

            val writer = OutputStreamWriter(regConn.outputStream)
            writer.write(regPayload.toString())
            writer.flush()
            writer.close()

            val code = regConn.responseCode
            regConn.disconnect()
            code in 200..299
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo sincronizar país inicial con servidor: ${e.message}")
            false
        }
    }

    data class PaymentLinkResult(
        val success: Boolean,
        val paymentUrl: String?,
        val isReused: Boolean,
        val expiresAt: String?,
        val message: String
    )

    /**
     * Solicita o recupera el enlace oficial de pago de CobrixPay para este dispositivo.
     * Si ya existe un enlace activo no vencido, retorna el existente (anti-spam / protección contra ataques masivos).
     */
    suspend fun requestPaymentLink(context: Context, months: Int = 1): PaymentLinkResult = withContext(Dispatchers.IO) {
        val deviceId = PlanCapabilityManager.getDeviceId(context)
        val baseUrl = getServerUrl(context)

        try {
            val url = URL("$baseUrl/api/v1/license/request-payment-link")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.doOutput = true

            val payload = JSONObject().apply {
                put("device_id", deviceId)
                put("months", months)
            }

            val writer = OutputStreamWriter(conn.outputStream)
            writer.write(payload.toString())
            writer.flush()
            writer.close()

            val code = conn.responseCode
            val inputStream = if (code in 200..299) conn.inputStream else conn.errorStream
            val reader = BufferedReader(InputStreamReader(inputStream))
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line)
            }
            reader.close()
            conn.disconnect()

            val json = JSONObject(sb.toString())
            if (code in 200..299 && json.optString("status") == "success") {
                return@withContext PaymentLinkResult(
                    success = true,
                    paymentUrl = json.optString("payment_url"),
                    isReused = json.optBoolean("is_reused", false),
                    expiresAt = json.optString("expires_at"),
                    message = json.optString("message", "Enlace listo")
                )
            } else {
                val detail = json.optString("detail", json.optString("message", "Error al generar enlace"))
                return@withContext PaymentLinkResult(
                    success = false,
                    paymentUrl = null,
                    isReused = false,
                    expiresAt = null,
                    message = detail
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error solicitando link de pago: ${e.message}")
            return@withContext PaymentLinkResult(
                success = false,
                paymentUrl = null,
                isReused = false,
                expiresAt = null,
                message = "No se pudo conectar con el servidor Zippy Hub: ${e.localizedMessage}"
            )
        }
    }

    data class RedeemResult(
        val success: Boolean,
        val message: String,
        val remainingDays: Int = 0
    )

    /**
     * Canjea un código de activación manual con el servidor de Zippy Hub.
     * Si no hay internet, valida con las claves locales de soporte como respaldo.
     */
    suspend fun redeemActivationCode(context: Context, rawCode: String): RedeemResult = withContext(Dispatchers.IO) {
        val code = rawCode.trim().uppercase(Locale.US)
        if (code.isEmpty()) {
            return@withContext RedeemResult(success = false, message = "Por favor ingresa un código de activación")
        }

        val deviceId = PlanCapabilityManager.getDeviceId(context)
        val masterKeys = setOf(
            "ZEASYPRO2026",
            "ZIPPYPRO2026",
            "ZEASY-PRO-30-CIEM",
            "ZEASY-PRO-90-CIEM",
            "ZEASY-PRO-365-CIEM"
        )

        // Bloquear si ingresan el propio ID del dispositivo o un código incompleto (< 10 caracteres)
        if (code.equals(deviceId, ignoreCase = true) ||
            code.equals(deviceId.replace("-", ""), ignoreCase = true) ||
            (code !in masterKeys && code.length < 10)
        ) {
            return@withContext RedeemResult(
                success = false,
                message = "Código inválido. El ID del terminal no es un código de activación. Solicita tu código PRO a soporte por WhatsApp o Correo."
            )
        }

        val baseUrl = getServerUrl(context)

        try {
            // Verificar primero el código asignado al dispositivo en el servidor para impedir coincidencias parciales
            if (code !in masterKeys) {
                val checkUrl = URL("$baseUrl/api/v1/license/check?device_id=$deviceId")
                val checkConn = checkUrl.openConnection() as HttpURLConnection
                checkConn.requestMethod = "GET"
                checkConn.setRequestProperty("Accept", "application/json")
                checkConn.connectTimeout = 6000
                checkConn.readTimeout = 6000
                if (checkConn.responseCode == 200) {
                    val checkReader = BufferedReader(InputStreamReader(checkConn.inputStream))
                    val checkSb = StringBuilder()
                    var checkLine: String?
                    while (checkReader.readLine().also { checkLine = it } != null) {
                        checkSb.append(checkLine)
                    }
                    checkReader.close()
                    checkConn.disconnect()

                    val checkJson = JSONObject(checkSb.toString())
                    val expectedServerCode = checkJson.optString("activation_code", "").trim().uppercase(Locale.US)
                    if (expectedServerCode.isEmpty() || code != expectedServerCode) {
                        return@withContext RedeemResult(
                            success = false,
                            message = "Código de activación inválido o no corresponde a este dispositivo. Solicita tu código vigente por WhatsApp."
                        )
                    }
                } else {
                    checkConn.disconnect()
                }
            }

            val url = URL("$baseUrl/api/v1/license/redeem")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.doOutput = true

            val payload = JSONObject().apply {
                put("device_id", deviceId)
                put("code", code)
            }

            val writer = OutputStreamWriter(conn.outputStream)
            writer.write(payload.toString())
            writer.flush()
            writer.close()

            val responseCode = conn.responseCode
            val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
            val reader = BufferedReader(InputStreamReader(stream))
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line)
            }
            reader.close()
            conn.disconnect()

            val json = JSONObject(sb.toString())
            if (responseCode in 200..299 && json.optString("status") == "success") {
                val remainingDays = json.optInt("remaining_days", 30)
                val proExpiresAt = json.optString("pro_expires_at", "")
                val expirationMs = parseIsoDateOrAddDays(proExpiresAt, remainingDays)
                PlanCapabilityManager.setServerProExpiration(context, expirationMs)
                return@withContext RedeemResult(
                    success = true,
                    message = json.optString("message", "¡Plan Zeasy PRO activado!"),
                    remainingDays = remainingDays
                )
            } else {
                val detail = json.optString("detail", json.optString("message", "Código inválido o ya utilizado"))
                return@withContext RedeemResult(success = false, message = detail)
            }
        } catch (e: Exception) {
            // Respaldo offline inmediato
            val localOk = PlanCapabilityManager.activateWithLicenseKey(context, code)
            if (localOk) {
                return@withContext RedeemResult(
                    success = true,
                    message = "¡Plan Zeasy PRO activado localmente!",
                    remainingDays = PlanCapabilityManager.getDaysRemaining(context)
                )
            }
            return@withContext RedeemResult(
                success = false,
                message = "No se pudo validar el código: ${e.localizedMessage}"
            )
        }
    }

    /**
     * Activa o sincroniza la prueba gratuita de 7 días (Plan TRIAL) en Zippy Hub.
     */
    suspend fun activateTrialOnServer(context: Context): Boolean = withContext(Dispatchers.IO) {
        val deviceId = PlanCapabilityManager.getDeviceId(context)
        val profile = PreferencesHelper.getUserProfile(context)
        val baseUrl = getServerUrl(context)

        try {
            val url = URL("$baseUrl/api/v1/license/activate-trial")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.doOutput = true

            val payload = JSONObject().apply {
                put("device_id", deviceId)
                put("merchant_name", profile.merchantName.ifEmpty { "Comercio Zeasy" })
                put("phone", profile.phoneNumber)
                put("doc_id", profile.idCard)
                put("email", profile.email)
            }

            val writer = OutputStreamWriter(conn.outputStream)
            writer.write(payload.toString())
            writer.flush()
            writer.close()

            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream))
                val sb = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    sb.append(line)
                }
                reader.close()
                conn.disconnect()

                val json = JSONObject(sb.toString())
                val isPro = json.optBoolean("is_pro", false)
                val remainingDays = json.optInt("remaining_days", 7)
                val trialEndsAt = json.optString("trial_ends_at", "")
                val status = json.optString("status")

                if (status == "trial_expired" || (!isPro && remainingDays <= 0)) {
                    PlanCapabilityManager.markTrialUsed(context)
                    PlanCapabilityManager.resetToFree(context)
                    Log.w(TAG, "⛔ Prueba de 7 días ya expiró o fue utilizada previamente en este dispositivo")
                    return@withContext false
                }

                if (isPro && remainingDays > 0) {
                    val expirationMs = parseIsoDateOrAddDays(trialEndsAt, remainingDays)
                    PlanCapabilityManager.setServerTrialExpiration(context, expirationMs)
                    Log.i(TAG, "🎉 Prueba de 7 días sincronizada en Zippy Hub: $remainingDays días restantes")
                    return@withContext true
                }
            } else {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo sincronizar activación de prueba con Zippy Hub (${e.localizedMessage})")
        }
        return@withContext false
    }

    private fun parseIsoDateOrAddDays(isoString: String, remainingDays: Int): Long {
        if (isoString.isNotEmpty()) {
            try {
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val date = sdf.parse(isoString)
                if (date != null) return date.time
            } catch (_: Exception) {}
        }
        return System.currentTimeMillis() + (remainingDays.toLong() * 24 * 60 * 60 * 1000)
    }

    /**
     * Solicita al backend un código PIN de 6 dígitos para autorizar el acceso
     * al Dashboard PC desde una computadora.
     */
    suspend fun generateDashboardPin(context: Context): Result<Pair<String, Int>> = withContext(Dispatchers.IO) {
        val deviceId = PlanCapabilityManager.getDeviceId(context)
        val profile = PreferencesHelper.getUserProfile(context)
        val baseUrl = getServerUrl(context)

        try {
            val url = URL("$baseUrl/api/v1/dashboard/generate-pin")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.doOutput = true

            val payload = JSONObject().apply {
                put("device_id", deviceId)
                put("phone", profile.phoneNumber)
            }

            val writer = OutputStreamWriter(conn.outputStream)
            writer.write(payload.toString())
            writer.flush()
            writer.close()

            val responseCode = conn.responseCode
            val reader = BufferedReader(InputStreamReader(if (responseCode == HttpURLConnection.HTTP_OK) conn.inputStream else conn.errorStream))
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line)
            }
            reader.close()
            conn.disconnect()

            val json = JSONObject(sb.toString())
            if (responseCode == HttpURLConnection.HTTP_OK && json.optBoolean("success", false)) {
                val pin = json.optString("pin")
                val expiresSeconds = json.optInt("expires_in_seconds", 600)
                return@withContext Result.success(Pair(pin, expiresSeconds))
            } else {
                val errorMsg = json.optString("detail", "No se pudo generar el código PIN")
                return@withContext Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            return@withContext Result.failure(Exception(e.localizedMessage ?: "Error de conexión"))
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // MODO CAJA ESPEJO (Dueño Emisor -> Caja Receptora A Demanda)
    // ═══════════════════════════════════════════════════════════════════

    data class MirrorEventDto(
        val id: Long,
        val amountLocal: Double,
        val amountUsd: Double,
        val isCrypto: Boolean,
        val bankCode: String,
        val bankName: String,
        val reference: String,
        val senderName: String,
        val note: String,
        val timestampMs: Long
    )

    data class MirrorPollResponse(
        val mirrorRole: String,
        val ownerOnline: Boolean,
        val ownerLastSeenText: String,
        val readOnly: Boolean,
        val peerLabel: String,
        val events: List<MirrorEventDto>
    )

    private fun syncMirrorPrefsFromJson(context: Context, json: JSONObject) {
        if (!json.has("mirror_role")) return
        val role = json.optString("mirror_role", "NONE").trim().uppercase(Locale.ROOT)
        val readOnly = json.optBoolean("mirror_read_only", true)
        val peerLabel = json.optString("mirror_peer_label", "")
        val ownerOnline = json.optBoolean("mirror_owner_online", false)
        val lastSeenText = json.optString("mirror_owner_last_seen_text", "")
        PreferencesHelper.setMirrorConfig(
            context = context,
            role = role,
            readOnly = readOnly,
            peerLabel = peerLabel,
            ownerOnline = ownerOnline,
            ownerLastSeenText = lastSeenText
        )
    }

    private fun postJson(urlString: String, payload: JSONObject): JSONObject? {
        val url = URL(urlString)
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.doOutput = true

            OutputStreamWriter(conn.outputStream).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }
            if (conn.responseCode in 200..299) {
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun pushMirrorEvent(
        context: Context,
        amountLocal: Double,
        amountUsd: Double,
        isCrypto: Boolean,
        bankCode: String,
        bankName: String,
        reference: String,
        senderName: String,
        note: String,
        timestampMs: Long
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val deviceId = PlanCapabilityManager.getDeviceId(context)
            val baseUrl = getServerUrl(context)
            val payload = JSONObject().apply {
                put("device_id", deviceId)
                put("amount_local", amountLocal)
                put("amount_usd", amountUsd)
                put("is_crypto", isCrypto)
                put("bank_code", bankCode)
                put("bank_name", bankName)
                put("reference", reference)
                put("sender_name", senderName)
                put("note", note)
                put("event_timestamp_ms", timestampMs)
            }
            val resp = postJson("$baseUrl/api/v1/mirror/push-event", payload)
            resp?.optBoolean("accepted", false) == true
        } catch (e: Exception) {
            Log.w(TAG, "Mirror push fallido: ${e.localizedMessage}")
            false
        }
    }

    suspend fun sendMirrorHeartbeat(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val deviceId = PlanCapabilityManager.getDeviceId(context)
            val baseUrl = getServerUrl(context)
            val payload = JSONObject().apply {
                put("device_id", deviceId)
            }
            val resp = postJson("$baseUrl/api/v1/mirror/heartbeat", payload) ?: return@withContext false
            syncMirrorPrefsFromJson(context, resp)
            true
        } catch (e: Exception) {
            false
        }
    }

    suspend fun fetchMirrorEvents(context: Context, afterId: Long): MirrorPollResponse? = withContext(Dispatchers.IO) {
        val deviceId = PlanCapabilityManager.getDeviceId(context)
        val baseUrl = getServerUrl(context)
        var conn: HttpURLConnection? = null
        try {
            val url = URL("$baseUrl/api/v1/mirror/events?device_id=$deviceId&after_id=$afterId")
            conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 4000
            conn.readTimeout = 4000

            if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(raw)
            syncMirrorPrefsFromJson(context, json)

            val role = json.optString("mirror_role", "NONE").trim().uppercase(Locale.ROOT)
            val ownerOnline = json.optBoolean("mirror_owner_online", false)
            val lastSeen = json.optString("mirror_owner_last_seen_text", "")
            val readOnly = json.optBoolean("mirror_read_only", true)
            val peerLabel = json.optString("mirror_peer_label", "")
            val arr = json.optJSONArray("events")
            val events = mutableListOf<MirrorEventDto>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    events.add(
                        MirrorEventDto(
                            id = obj.optLong("id", 0L),
                            amountLocal = obj.optDouble("amount_local", 0.0),
                            amountUsd = obj.optDouble("amount_usd", 0.0),
                            isCrypto = obj.optBoolean("is_crypto", false),
                            bankCode = obj.optString("bank_code", ""),
                            bankName = obj.optString("bank_name", ""),
                            reference = obj.optString("reference", ""),
                            senderName = obj.optString("sender_name", ""),
                            note = obj.optString("note", ""),
                            timestampMs = obj.optLong("event_timestamp_ms", System.currentTimeMillis())
                        )
                    )
                }
            }
            MirrorPollResponse(role, ownerOnline, lastSeen, readOnly, peerLabel, events)
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
