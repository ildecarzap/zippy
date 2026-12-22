package com.cobrix.pocket.utils

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.cobrix.pocket.data.model.BankCatalog
import com.cobrix.pocket.data.model.CountryCode
import com.cobrix.pocket.data.model.UserProfile

object PreferencesHelper {

    private const val PREFS_NAME = "cobrix_pocket_user_prefs"
    private const val KEY_MERCHANT_NAME = "merchant_name"
    private const val KEY_BUSINESS_CATEGORY = "business_category"
    private const val KEY_BANK_CODE = "bank_code"
    private const val KEY_BANK_NAME = "bank_name"
    private const val KEY_PHONE = "phone_number"
    private const val KEY_ID_CARD = "id_card"
    private const val KEY_EMAIL = "merchant_email"
    private const val KEY_QR_URI = "qr_image_uri"
    private const val KEY_BCV_RATE = "bcv_rate"
    private const val KEY_SOUND_ENABLED = "sound_enabled"
    private const val KEY_VOICE_ENABLED = "voice_enabled"
    private const val KEY_SOUNDBOX_MODE = "soundbox_mode" // "VOICE", "CHIME", "MUTED"
    private const val KEY_ENABLED_BANKS = "enabled_banks"
    private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
    private const val KEY_SHIFT_ACTIVE = "shift_active"
    private const val KEY_THEME_MODE = "theme_mode" // "SYSTEM", "LIGHT", "DARK"
    private const val KEY_CELEBRATION_SCREEN_ENABLED = "celebration_screen_enabled"

    // Billeteras Digitales y Cripto (Exclusivo Plan PRO)
    private const val KEY_BINANCE_PAY_ID = "wallet_binance_pay_id"
    private const val KEY_BINANCE_QR_URI = "wallet_binance_qr_uri"
    private const val KEY_BINANCE_ENABLED = "wallet_binance_enabled"
    private const val KEY_ZINLI_EMAIL = "wallet_zinli_email"
    private const val KEY_ZINLI_QR_URI = "wallet_zinli_qr_uri"
    private const val KEY_ZINLI_ENABLED = "wallet_zinli_enabled"

    // Paquetes y Precios Dinámicos de Zippy PRO
    private const val KEY_PRICE_1M = "pricing_pro_1m"
    private const val KEY_PRICE_3M = "pricing_pro_3m"
    private const val KEY_PRICE_12M = "pricing_pro_12m"
    private const val KEY_DETECT_SMS = "pref_detect_sms_enabled"
    private const val KEY_FIRST_LAUNCH = "pref_is_first_launch"
    private const val KEY_LAST_BCV_SYNC_TIME = "last_bcv_sync_timestamp"

    val DEFAULT_ENABLED_BANKS = emptySet<String>()

    private const val KEY_SECURITY_PIN = "app_security_pin"
    const val DEFAULT_SECURITY_PIN = "1234"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getLastBcvSyncTime(context: Context): Long = getPrefs(context).getLong(KEY_LAST_BCV_SYNC_TIME, 0L)

    fun setLastBcvSyncTime(context: Context, timestamp: Long) {
        getPrefs(context).edit().putLong(KEY_LAST_BCV_SYNC_TIME, timestamp).apply()
    }

    fun getPrice1m(context: Context): Double = getPrefs(context).getFloat(KEY_PRICE_1M, 2.99f).toDouble()
    fun getPrice3m(context: Context): Double = getPrefs(context).getFloat(KEY_PRICE_3M, 7.99f).toDouble()
    fun getPrice12m(context: Context): Double = getPrefs(context).getFloat(KEY_PRICE_12M, 29.99f).toDouble()

    fun savePricing(context: Context, price1m: Double, price3m: Double, price12m: Double) {
        getPrefs(context).edit()
            .putFloat(KEY_PRICE_1M, price1m.toFloat())
            .putFloat(KEY_PRICE_3M, price3m.toFloat())
            .putFloat(KEY_PRICE_12M, price12m.toFloat())
            .apply()
    }

    fun isCelebrationScreenEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_CELEBRATION_SCREEN_ENABLED, true)
    }

    fun setCelebrationScreenEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_CELEBRATION_SCREEN_ENABLED, enabled).apply()
    }

    fun isShiftActive(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_SHIFT_ACTIVE, true)
    }

    fun setShiftActive(context: Context, active: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_SHIFT_ACTIVE, active).apply()
    }

    fun getPrimaryBankCode(context: Context): String {
        return getPrefs(context).getString(KEY_BANK_CODE, "") ?: ""
    }

    fun setPrimaryBank(context: Context, bankCode: String, bankName: String) {
        val prefs = getPrefs(context)
        val editor = prefs.edit()
            .putString(KEY_BANK_CODE, bankCode)
            .putString(KEY_BANK_NAME, bankName)

        val qr = prefs.getString("qr_image_uri_$bankCode", null)
        if (qr != null) {
            editor.putString(KEY_QR_URI, qr)
        } else {
            editor.remove(KEY_QR_URI)
        }

        // En Plan Básico, mantener sólo este banco activo
        if (!PlanCapabilityManager.canUseMultibank(context)) {
            editor.putStringSet(KEY_ENABLED_BANKS, setOf(bankCode))
        } else {
            val current = getEnabledBankCodes(context).toMutableSet()
            current.add(bankCode)
            editor.putStringSet(KEY_ENABLED_BANKS, current)
        }
        editor.apply()
    }

    fun getEnabledBankCodes(context: Context): Set<String> {
        val prefs = getPrefs(context)
        val primary = prefs.getString(KEY_BANK_CODE, "") ?: ""

        // Si el usuario está en el Plan Básico (gratis), solo tiene acceso a 1 banco activo (el que elija libremente)
        if (!PlanCapabilityManager.canUseMultibank(context)) {
            return if (primary.isNotEmpty()) setOf(primary) else emptySet()
        }

        val saved = prefs.getStringSet(KEY_ENABLED_BANKS, null)
        return saved ?: (if (primary.isNotEmpty()) setOf(primary) else DEFAULT_ENABLED_BANKS)
    }

    fun setEnabledBankCodes(context: Context, banks: Set<String>) {
        getPrefs(context).edit().putStringSet(KEY_ENABLED_BANKS, banks).apply()
    }

    fun isBankDetectionEnabled(context: Context, bankCode: String): Boolean {
        return getEnabledBankCodes(context).contains(bankCode)
    }

    fun setBankDetectionEnabled(context: Context, bankCode: String, enabled: Boolean) {
        val current = getEnabledBankCodes(context).toMutableSet()
        if (enabled) {
            current.add(bankCode)
        } else {
            current.remove(bankCode)
        }
        setEnabledBankCodes(context, current)
    }

    fun isSmsDetectionEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_DETECT_SMS, true)
    }

    fun setSmsDetectionEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_DETECT_SMS, enabled).apply()
        setBankDetectionEnabled(context, "0000", enabled)
    }

    fun isFirstLaunch(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_FIRST_LAUNCH, true)
    }

    fun setFirstLaunch(context: Context, isFirst: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_FIRST_LAUNCH, isFirst).apply()
    }

    /**
     * Agrega un banco a la lista de bancos configurados del usuario.
     */
    fun addConfiguredBank(context: Context, bankCode: String, bankName: String) {
        val prefs = getPrefs(context)
        val current = getEnabledBankCodes(context).toMutableSet()
        current.add(bankCode)
        prefs.edit().putStringSet(KEY_ENABLED_BANKS, current).apply()
        // Si no había banco principal o estaba en default sin QR, asegurar que sea utilizable
        if (prefs.getString(KEY_BANK_CODE, null).isNullOrEmpty()) {
            setPrimaryBank(context, bankCode, bankName)
        }
    }

    /**
     * Remueve un banco de la lista y borra su código QR asociado.
     */
    fun removeConfiguredBank(context: Context, bankCode: String) {
        val prefs = getPrefs(context)
        clearBankQr(context, bankCode)
        val current = getEnabledBankCodes(context).toMutableSet()
        current.remove(bankCode)
        val editor = prefs.edit()
            .putStringSet(KEY_ENABLED_BANKS, current)
            .remove("bank_account_id_$bankCode")
        // Si se removió el banco principal, asignar el siguiente banco disponible si existe
        val primary = prefs.getString(KEY_BANK_CODE, "")
        if (primary == bankCode) {
            val remaining = current.filter { it != "0000" && BankCatalog.findByCode(it) != null }
            val nextCode = remaining.firstOrNull() ?: ""
            val nextName = if (nextCode.isNotEmpty()) BankCatalog.findByCode(nextCode)?.name ?: "" else ""
            editor.putString(KEY_BANK_CODE, nextCode)
            editor.putString(KEY_BANK_NAME, nextName)
            val nextQr = if (nextCode.isNotEmpty()) getBankQrUri(context, nextCode) else null
            if (nextQr != null) {
                editor.putString(KEY_QR_URI, nextQr)
            } else {
                editor.remove(KEY_QR_URI)
            }
        }
        editor.apply()
    }

    /**
     * Obtiene el identificador de cuenta/alias/llave personalizado guardado para un banco específico.
     */
    fun getRawBankAccountIdentifier(context: Context, bankCode: String): String {
        if (bankCode.isBlank()) return ""
        return getPrefs(context).getString("bank_account_id_$bankCode", "")?.trim() ?: ""
    }

    /**
     * Obtiene el identificador de cobro efectivo para el banco indicado según las reglas del país:
     * - Venezuela (VE): Usa siempre el teléfono global afiliado a Pago Móvil (mismo teléfono y cédula para todos los bancos).
     * - Argentina (AR): Cada banco/billetera tiene su propio Alias o CBU/CVU único. Si aún no se le asignó uno propio
     *   y es el banco principal (o el único configurado), usa el Alias/CVU global del perfil como respaldo.
     * - Colombia (CO): Usa la Cuenta / Llave Bre-B / Celular específico asignado a ese banco; si no tiene uno personalizado,
     *   usa el número de celular principal del perfil (estándar en Nequi y DaviPlata).
     */
    fun getBankAccountIdentifier(context: Context, bankCode: String): String {
        val country = getCountryCode(context)
        val profilePhone = getUserProfile(context).phoneNumber.trim()
        if (country == CountryCode.VE || bankCode.isBlank()) {
            return profilePhone
        }
        val specific = getRawBankAccountIdentifier(context, bankCode)
        if (specific.isNotBlank()) {
            return specific
        }
        return when (country) {
            CountryCode.CO -> profilePhone
            CountryCode.AR -> {
                val primary = getPrimaryBankCode(context)
                val configuredCount = getConfiguredBankCodes(context).size
                if (bankCode == primary || configuredCount <= 1) profilePhone else ""
            }
            else -> profilePhone
        }
    }

    /**
     * Guarda el Alias / CBU / CVU (Argentina) o Número de Cuenta / Llave Bre-B / Celular (Colombia)
     * exclusivo de un banco o billetera.
     */
    fun setBankAccountIdentifier(context: Context, bankCode: String, identifier: String?) {
        if (bankCode.isBlank()) return
        val prefs = getPrefs(context)
        val clean = identifier?.trim() ?: ""
        val editor = prefs.edit()
        if (clean.isNotEmpty()) {
            editor.putString("bank_account_id_$bankCode", clean)
            // Si el perfil global aún no tenía teléfono/alias o este es el banco principal en AR, sincronizar respaldo
            val currentGlobal = prefs.getString(KEY_PHONE, "")?.trim() ?: ""
            val primary = prefs.getString(KEY_BANK_CODE, "") ?: ""
            if (currentGlobal.isEmpty() || (getCountryCode(context) == CountryCode.AR && bankCode == primary)) {
                editor.putString(KEY_PHONE, clean)
            }
        } else {
            editor.remove("bank_account_id_$bankCode")
        }
        editor.apply()
    }

    fun getBankAccountFieldLabel(country: CountryCode, bankCode: String): String {
        return when (country) {
            CountryCode.AR -> "Alias o CBU / CVU de esta entidad"
            CountryCode.CO -> when (bankCode) {
                "CO_NEQUI" -> "Celular Nequi o Llave Bre-B"
                "CO_DAVI" -> "Celular DaviPlata o Llave Bre-B"
                "CO_BREB" -> "Llave Bre-B (@usuario, correo o celular)"
                "CO_BCOL" -> "Nº Cuenta Bancolombia o Llave Bre-B"
                else -> "Celular, Nº de Cuenta o Llave Bre-B"
            }
            CountryCode.VE -> "Teléfono Pago Móvil"
        }
    }

    fun getBankAccountFieldHint(country: CountryCode, bankCode: String): String {
        return when (country) {
            CountryCode.AR -> when (bankCode) {
                "AR_MP" -> "Ej: mi.negocio.mp o CVU"
                "AR_CDNI" -> "Ej: mi.negocio.dni o CBU"
                "AR_BNA" -> "Ej: mi.negocio.bna o CBU"
                "AR_UALA" -> "Ej: mi.negocio.uala o CVU"
                else -> "Ej: mi.alias.cobro o CBU/CVU"
            }
            CountryCode.CO -> when (bankCode) {
                "CO_NEQUI", "CO_DAVI" -> "Ej: 3001234567, @llave o correo@mail.com"
                "CO_BREB" -> "Ej: @tunegocio, correo@mail.com o 3001234567"
                "CO_BCOL" -> "Ej: Ahorros 12345678901 o @llave"
                else -> "Ej: @tunegocio, correo o 3001234567"
            }
            CountryCode.VE -> "Ej: 04141234567"
        }
    }

    /**
     * Obtiene la lista de códigos de bancos actualmente activos y configurados por el usuario.
     * Solo retorna bancos habilitados en getEnabledBankCodes() y que existan en BankCatalog.ALL_BANKS.
     */
    fun getConfiguredBankCodes(context: Context): List<String> {
        val currentCountry = getCountryCode(context)
        val validCatalogCodes = BankCatalog.getBanksForCountry(currentCountry).map { it.code }.toSet()
        val enabled = getEnabledBankCodes(context).filter { it in validCatalogCodes }

        if (enabled.isNotEmpty()) {
            return enabled
        }

        // Fallback de emergencia: banco principal configurado si existe para el país actual
        val prefs = getPrefs(context)
        val primary = prefs.getString(KEY_BANK_CODE, "") ?: ""
        if (primary.isNotEmpty() && primary in validCatalogCodes) {
            return listOf(primary)
        }
        return emptyList()
    }

    /**
     * Obtiene los códigos bancarios y de billeteras que deben ser escuchados activamente por el servicio de notificaciones.
     * Escucha exclusivamente los bancos que el usuario tenga registrados en su lista (con o sin QR)
     * y que pertenezcan al catálogo oficial verificado de su país activo.
     * Más Binance Pay sólo si fue activado explícitamente en Ajustes.
     */
    fun getActiveListeningBankCodes(context: Context): Set<String> {
        val isMultibank = PlanCapabilityManager.canUseMultibank(context)
        val profile = getUserProfile(context)
        val currentCountry = getCountryCode(context)
        val validCatalogCodes = BankCatalog.getBanksForCountry(currentCountry).map { it.code }.toSet()
        val result = mutableSetOf<String>()

        if (profile.bankCode.isNotEmpty() && profile.bankCode in validCatalogCodes) {
            result.add(profile.bankCode)
        }

        if (isMultibank) {
            val configured = getConfiguredBankCodes(context)
            result.addAll(configured.filter { it in validCatalogCodes })

            if (isBinanceEnabled(context) && PlanCapabilityManager.canUseWallets(context)) {
                result.add("BINANCE")
            }
        }

        if (result.isEmpty()) {
            val defaultBank = BankCatalog.getDefaultBankForCountry(currentCountry)
            result.add(defaultBank.code)
        }

        return result
    }

    /**
     * Obtiene el URI del código QR exclusivo asignado al código bancario o billetera especificada.
     */
    fun getBankQrUri(context: Context, bankCode: String): String? {
        if (bankCode.equals("BINANCE", ignoreCase = true)) {
            val uri = getBinanceQrUri(context) ?: return null
            val file = java.io.File(Uri.parse(uri).path ?: uri)
            return if (file.exists()) uri else null
        }
        if (bankCode.equals("ZINLI", ignoreCase = true)) {
            val uri = getZinliQrUri(context) ?: return null
            val file = java.io.File(Uri.parse(uri).path ?: uri)
            return if (file.exists()) uri else null
        }
        val prefs = getPrefs(context)
        val specific = prefs.getString("qr_image_uri_$bankCode", null)
        if (!specific.isNullOrEmpty()) {
            val file = java.io.File(Uri.parse(specific).path ?: specific)
            if (file.exists()) return specific
        }
        return null
    }

    /**
     * Guarda el URI del código QR exclusivo para un banco determinado.
     */
    fun setBankQrUri(context: Context, bankCode: String, uri: String?) {
        val prefs = getPrefs(context)
        val editor = prefs.edit()
        if (uri != null) {
            editor.putString("qr_image_uri_$bankCode", uri)
            val currentEnabled = getEnabledBankCodes(context).toMutableSet()
            currentEnabled.add(bankCode)
            editor.putStringSet(KEY_ENABLED_BANKS, currentEnabled)
        } else {
            editor.remove("qr_image_uri_$bankCode")
        }
        val activeBank = prefs.getString(KEY_BANK_CODE, "")
        if (bankCode == activeBank && !activeBank.isNullOrEmpty()) {
            if (uri != null) {
                editor.putString(KEY_QR_URI, uri)
            } else {
                editor.remove(KEY_QR_URI)
            }
        }
        editor.apply()
    }

    /**
     * Devuelve los códigos de todos los bancos que tienen un QR cargado actualmente.
     */
    fun getBanksWithQr(context: Context): List<String> {
        return BankCatalog.ALL_BANKS.map { it.code }.filter { code ->
            !getBankQrUri(context, code).isNullOrEmpty()
        }
    }

    /**
     * En Plan Básico solo se permite 1 banco activo con QR.
     * Retorna true si puede subir QR para este banco directamente, o false si ya tiene otro banco con QR.
     */
    fun canUploadQrForBank(context: Context, bankCode: String): Boolean {
        if (PlanCapabilityManager.canUseMultibank(context)) return true
        val banksWithQr = getBanksWithQr(context)
        if (banksWithQr.isEmpty()) return true
        if (banksWithQr.size == 1 && banksWithQr.contains(bankCode)) return true
        return false
    }

    /**
     * Reemplaza el banco del Plan Básico eliminando el QR previo y configurando el nuevo banco.
     */
    fun replaceBasicPlanBank(context: Context, newBankCode: String, newBankName: String) {
        val prefs = getPrefs(context)
        val editor = prefs.edit()

        // Si el nuevo banco no tiene QR propio aún, verificar si existía un QR cargado en otro banco nacional
        val binanceQr = prefs.getString(KEY_BINANCE_QR_URI, null)
        var existingQr = prefs.getString("qr_image_uri_$newBankCode", null)
        if (existingQr == null) {
            val candidate = prefs.getString(KEY_QR_URI, null)
            if (candidate != null && candidate != binanceQr) {
                existingQr = candidate
            } else {
                existingQr = BankCatalog.ALL_BANKS.firstNotNullOfOrNull { b ->
                    val q = prefs.getString("qr_image_uri_${b.code}", null)
                    if (q != null && q != binanceQr) q else null
                }
            }
        }

        // Limpiar QRs de otros bancos para garantizar que solo exista 1 en Plan Básico
        BankCatalog.ALL_BANKS.forEach { bank ->
            if (bank.code != newBankCode) {
                editor.remove("qr_image_uri_${bank.code}")
            }
        }

        if (existingQr != null) {
            editor.putString("qr_image_uri_$newBankCode", existingQr)
            editor.putString(KEY_QR_URI, existingQr)
        } else {
            editor.remove(KEY_QR_URI)
        }

        editor.putString(KEY_BANK_CODE, newBankCode)
        editor.putString(KEY_BANK_NAME, newBankName)
        editor.putStringSet(KEY_ENABLED_BANKS, setOf(newBankCode))
        editor.apply()
    }

    /**
     * Sanitiza el estado del banco principal y billeteras para corregir automáticamente
     * desincronizaciones previas (ej. código QR de Binance Pay asignado erróneamente a Ubii App u otro banco).
     */
    fun sanitizeBasicPlanBank(context: Context) {
        val prefs = getPrefs(context)

        // 0. Migración automática de código legado de Ubii App (0178 -> 0104 BVC)
        val editorMig = prefs.edit()
        var migDirty = false
        if (prefs.getString(KEY_BANK_CODE, null) == "0178") {
            editorMig.putString(KEY_BANK_CODE, "0104")
            editorMig.putString(KEY_BANK_NAME, "Ubii App (BVC)")
            migDirty = true
        }
        val legacyEnabled = prefs.getStringSet(KEY_ENABLED_BANKS, null)
        if (legacyEnabled != null && legacyEnabled.contains("0178")) {
            val updatedSet = legacyEnabled.toMutableSet()
            updatedSet.remove("0178")
            updatedSet.add("0104")
            editorMig.putStringSet(KEY_ENABLED_BANKS, updatedSet)
            migDirty = true
        }
        val legacyUbiiQr = prefs.getString("qr_image_uri_0178", null)
        if (!legacyUbiiQr.isNullOrEmpty()) {
            if (prefs.getString("qr_image_uri_0104", null).isNullOrEmpty()) {
                editorMig.putString("qr_image_uri_0104", legacyUbiiQr)
            }
            editorMig.remove("qr_image_uri_0178")
            migDirty = true
        }
        val legacyUbiiAcc = prefs.getString("bank_account_id_0178", null)
        if (!legacyUbiiAcc.isNullOrEmpty()) {
            if (prefs.getString("bank_account_id_0104", null).isNullOrEmpty()) {
                editorMig.putString("bank_account_id_0104", legacyUbiiAcc)
            }
            editorMig.remove("bank_account_id_0178")
            migDirty = true
        }
        if (migDirty) {
            editorMig.apply()
        }

        var binanceQr = prefs.getString(KEY_BINANCE_QR_URI, null)

        // 1. Revisar si el QR genérico legacy (KEY_QR_URI) contiene un QR de cripto
        val legacyQr = prefs.getString(KEY_QR_URI, null)
        if (!legacyQr.isNullOrEmpty()) {
            val isCrypto = try {
                val uri = Uri.parse(legacyQr)
                val content = QrValidator.decodeQrContent(context, uri)
                content != null && QrValidator.isCryptoWalletPayload(content)
            } catch (_: Exception) {
                false
            }
            if (isCrypto || legacyQr == binanceQr) {
                if (binanceQr.isNullOrEmpty()) {
                    setBinanceQrUri(context, legacyQr)
                    setBinanceEnabled(context, true)
                    binanceQr = legacyQr
                }
                prefs.edit().remove(KEY_QR_URI).apply()
            }
        }

        // 2. Revisar si alguna ranura de banco tradicional (incluyendo Ubii 0178) contiene un QR de Binance
        BankCatalog.ALL_BANKS.forEach { bank ->
            val bQr = prefs.getString("qr_image_uri_${bank.code}", null)
            if (!bQr.isNullOrEmpty()) {
                val isCrypto = try {
                    val uri = Uri.parse(bQr)
                    val content = QrValidator.decodeQrContent(context, uri)
                    content != null && QrValidator.isCryptoWalletPayload(content)
                } catch (_: Exception) {
                    false
                }

                if (isCrypto || (!binanceQr.isNullOrEmpty() && bQr == binanceQr)) {
                    // Mover el QR a la ranura de Binance Pay si aún no está asignado
                    if (binanceQr.isNullOrEmpty()) {
                        setBinanceQrUri(context, bQr)
                        setBinanceEnabled(context, true)
                        binanceQr = bQr
                    }
                    // Eliminarlo de la ranura bancaria
                    val editor = prefs.edit()
                    editor.remove("qr_image_uri_${bank.code}")
                    if (prefs.getString(KEY_QR_URI, null) == bQr) {
                        editor.remove(KEY_QR_URI)
                    }
                    editor.apply()
                }
            }
        }

        // 3. Garantizar que el banco principal pertenezca al país de operación actual (solo si ya se configuró un banco)
        val currentCountry = getCountryCode(context)
        val countryBanks = BankCatalog.getBanksForCountry(currentCountry)
        val currentBankCode = prefs.getString(KEY_BANK_CODE, null)
        if (!currentBankCode.isNullOrEmpty() && countryBanks.none { it.code.equals(currentBankCode, ignoreCase = true) }) {
            // El banco configurado pertenece a otro país (ej. BDV de Venezuela mientras opera en Argentina).
            // Se limpia para no forzar bancos cruzados en pantalla principal ni en Ajustes.
            prefs.edit()
                .remove(KEY_BANK_CODE)
                .remove(KEY_BANK_NAME)
                .remove(KEY_QR_URI)
                .putStringSet(KEY_ENABLED_BANKS, emptySet())
                .apply()
        }

        if (PlanCapabilityManager.canUseMultibank(context)) return

        val banescoQr = prefs.getString("qr_image_uri_0134", null)
        val activeBank = prefs.getString(KEY_BANK_CODE, null)

        // Si se subió el QR de Ubii App pero el banco activo quedó como Banesco (o Banesco tiene el QR de Ubii)
        val refreshedUbii = prefs.getString("qr_image_uri_0104", null)
        if (!refreshedUbii.isNullOrEmpty() && (activeBank == "0134" || banescoQr == refreshedUbii)) {
            replaceBasicPlanBank(context, "0104", "Ubii App (BVC)")
        }
    }

    fun clearBankQr(context: Context, bankCode: String) {
        setBankQrUri(context, bankCode, null)
    }

    fun getUserProfile(context: Context): UserProfile {
        val prefs = getPrefs(context)
        val enabledBanks = getEnabledBankCodes(context)
        val rawSoundboxMode = prefs.getString(KEY_SOUNDBOX_MODE, "CHIME") ?: "CHIME"
        val soundboxMode = if (rawSoundboxMode == "VOICE" && !PlanCapabilityManager.canUseVoiceSoundbox(context)) {
            "CHIME"
        } else {
            rawSoundboxMode
        }
        val bankCode = prefs.getString(KEY_BANK_CODE, "") ?: ""
        val bankEntry = if (bankCode.isNotEmpty()) BankCatalog.findByCode(bankCode) else null
        val defaultBankName = bankEntry?.name ?: ""
        val bankName = prefs.getString(KEY_BANK_NAME, defaultBankName) ?: defaultBankName
        val bankQr = if (bankCode.isNotEmpty()) getBankQrUri(context, bankCode) else null

        var merchantName = prefs.getString(KEY_MERCHANT_NAME, "") ?: ""
        if (merchantName == "Mi Negocio / Taxi" || merchantName == "Mi Negocio") {
            merchantName = ""
        }

        var phoneNumber = prefs.getString(KEY_PHONE, "") ?: ""
        if (phoneNumber == "04141234567") {
            phoneNumber = ""
        }

        var idCard = prefs.getString(KEY_ID_CARD, "") ?: ""
        if (idCard == "V-18456789") {
            idCard = ""
        }

        return UserProfile(
            merchantName = merchantName,
            businessCategory = prefs.getString(KEY_BUSINESS_CATEGORY, "Transporte / Taxi") ?: "Transporte / Taxi",
            bankCode = bankCode,
            bankName = bankName,
            phoneNumber = phoneNumber,
            idCard = idCard,
            email = prefs.getString(KEY_EMAIL, "") ?: "",
            qrImageUri = bankQr,
            bcvRate = prefs.getFloat(KEY_BCV_RATE, 45.0f).toDouble(),
            soundNotificationEnabled = soundboxMode != "MUTED",
            voiceAnnouncementEnabled = soundboxMode == "VOICE",
            soundboxMode = soundboxMode,
            enabledBankCodes = enabledBanks,
            biometricSecurityEnabled = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)
        )
    }

    fun saveUserProfile(context: Context, profile: UserProfile) {
        val editor = getPrefs(context).edit()
            .putString(KEY_MERCHANT_NAME, profile.merchantName)
            .putString(KEY_BUSINESS_CATEGORY, profile.businessCategory)
            .putString(KEY_BANK_CODE, profile.bankCode)
            .putString(KEY_BANK_NAME, profile.bankName)
            .putString(KEY_PHONE, profile.phoneNumber)
            .putString(KEY_ID_CARD, profile.idCard)
            .putString(KEY_EMAIL, profile.email)
            .putFloat(KEY_BCV_RATE, profile.bcvRate.toFloat())
            .putBoolean(KEY_SOUND_ENABLED, profile.soundboxMode != "MUTED")
            .putBoolean(KEY_VOICE_ENABLED, profile.soundboxMode == "VOICE")
            .putString(KEY_SOUNDBOX_MODE, profile.soundboxMode)
            .putStringSet(KEY_ENABLED_BANKS, profile.enabledBankCodes)
            .putBoolean(KEY_BIOMETRIC_ENABLED, profile.biometricSecurityEnabled)

        // Sincronizar el QR activo únicamente con el QR que le pertenezca a este banco específico si existe
        val bankQr = if (profile.bankCode.isNotEmpty()) getBankQrUri(context, profile.bankCode) else null
        if (bankQr != null) {
            editor.putString(KEY_QR_URI, bankQr)
        } else {
            editor.remove(KEY_QR_URI)
        }
        editor.apply()
    }

    fun getThemeMode(context: Context): String {
        return getPrefs(context).getString(KEY_THEME_MODE, "SYSTEM") ?: "SYSTEM"
    }

    fun setThemeMode(context: Context, mode: String) {
        getPrefs(context).edit().putString(KEY_THEME_MODE, mode).apply()
    }

    data class CelebrationData(
        val amount: Double,
        val ref: String,
        val bank: String,
        val phone: String,
        val timestamp: Long,
        val amountUsd: Double = 0.0,
        val isCrypto: Boolean = false,
        val expectedAmount: Double = 0.0,
        val missingAmount: Double = 0.0
    )

    fun savePendingCelebration(
        context: Context,
        amount: Double,
        ref: String,
        bank: String,
        phone: String,
        amountUsd: Double = 0.0,
        isCrypto: Boolean = false,
        expectedAmount: Double = 0.0,
        missingAmount: Double = 0.0
    ) {
        getPrefs(context).edit()
            .putFloat("pending_celeb_amount", amount.toFloat())
            .putFloat("pending_celeb_amount_usd", amountUsd.toFloat())
            .putBoolean("pending_celeb_is_crypto", isCrypto)
            .putFloat("pending_celeb_expected", expectedAmount.toFloat())
            .putFloat("pending_celeb_missing", missingAmount.toFloat())
            .putString("pending_celeb_ref", ref)
            .putString("pending_celeb_bank", bank)
            .putString("pending_celeb_phone", phone)
            .putLong("pending_celeb_time", System.currentTimeMillis())
            .apply()
    }

    fun getAndClearPendingCelebration(context: Context): CelebrationData? {
        val prefs = getPrefs(context)
        val time = prefs.getLong("pending_celeb_time", 0L)
        if (time == 0L || (System.currentTimeMillis() - time) > 60000L) {
            prefs.edit().remove("pending_celeb_time").apply()
            return null
        }
        val amount = prefs.getFloat("pending_celeb_amount", 0f).toDouble()
        val amountUsd = prefs.getFloat("pending_celeb_amount_usd", 0f).toDouble()
        val isCrypto = prefs.getBoolean("pending_celeb_is_crypto", false)
        val expectedAmount = prefs.getFloat("pending_celeb_expected", 0f).toDouble()
        val missingAmount = prefs.getFloat("pending_celeb_missing", 0f).toDouble()
        val ref = prefs.getString("pending_celeb_ref", "") ?: ""
        val bank = prefs.getString("pending_celeb_bank", "") ?: ""
        val phone = prefs.getString("pending_celeb_phone", "") ?: ""

        prefs.edit().remove("pending_celeb_time").apply()
        return CelebrationData(amount, ref, bank, phone, time, amountUsd, isCrypto, expectedAmount, missingAmount)
    }

    // --- BILLETERAS DIGITALES Y CRIPTO (EXCLUSIVO PLAN PRO) ---

    fun getBinancePayId(context: Context): String {
        return getPrefs(context).getString(KEY_BINANCE_PAY_ID, "") ?: ""
    }

    fun setBinancePayId(context: Context, payId: String) {
        getPrefs(context).edit().putString(KEY_BINANCE_PAY_ID, payId.trim()).apply()
    }

    fun getBinanceQrUri(context: Context): String? {
        return getPrefs(context).getString(KEY_BINANCE_QR_URI, null)
    }

    fun setBinanceQrUri(context: Context, uri: String?) {
        val editor = getPrefs(context).edit()
        if (uri != null) {
            editor.putString(KEY_BINANCE_QR_URI, uri)
        } else {
            editor.remove(KEY_BINANCE_QR_URI)
        }
        editor.apply()
    }

    fun clearBinanceQr(context: Context) {
        setBinanceQrUri(context, null)
    }

    fun isBinanceEnabled(context: Context): Boolean {
        // En Plan Básico Gratuito, las billeteras no se activan
        if (!PlanCapabilityManager.canUseWallets(context)) return false
        return getPrefs(context).getBoolean(KEY_BINANCE_ENABLED, false)
    }

    fun setBinanceEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BINANCE_ENABLED, enabled).apply()
    }

    fun hasConfiguredBinance(context: Context): Boolean {
        val qr = getBinanceQrUri(context)
        val payId = getBinancePayId(context)
        return !qr.isNullOrEmpty() || payId.isNotEmpty()
    }

    fun removeBinancePay(context: Context) {
        val editor = getPrefs(context).edit()
        editor.remove(KEY_BINANCE_QR_URI)
        editor.remove(KEY_BINANCE_PAY_ID)
        editor.putBoolean(KEY_BINANCE_ENABLED, false)
        editor.apply()
    }

    fun getZinliEmail(context: Context): String {
        return getPrefs(context).getString(KEY_ZINLI_EMAIL, "") ?: ""
    }

    fun setZinliEmail(context: Context, email: String) {
        getPrefs(context).edit().putString(KEY_ZINLI_EMAIL, email.trim()).apply()
    }

    fun getZinliQrUri(context: Context): String? {
        return getPrefs(context).getString(KEY_ZINLI_QR_URI, null)
    }

    fun setZinliQrUri(context: Context, uri: String?) {
        val editor = getPrefs(context).edit()
        if (uri != null) {
            editor.putString(KEY_ZINLI_QR_URI, uri)
        } else {
            editor.remove(KEY_ZINLI_QR_URI)
        }
        editor.apply()
    }

    fun isZinliEnabled(context: Context): Boolean {
        if (!PlanCapabilityManager.canUseWallets(context)) return false
        return getPrefs(context).getBoolean(KEY_ZINLI_ENABLED, false)
    }

    fun setZinliEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ZINLI_ENABLED, enabled).apply()
    }

    // Borrador temporal de Ajustes (evita pérdida de datos cuando el usuario sale a dar permisos)
    private const val KEY_DRAFT_MERCHANT_NAME = "draft_merchant_name"
    private const val KEY_DRAFT_BUSINESS_CATEGORY = "draft_business_category"
    private const val KEY_DRAFT_PHONE = "draft_phone"
    private const val KEY_DRAFT_ID_CARD = "draft_id_card"
    private const val KEY_DRAFT_EMAIL = "draft_email"
    private const val KEY_DRAFT_BCV_RATE = "draft_bcv_rate"

    fun saveSettingsDraft(
        context: Context,
        merchantName: String,
        category: String,
        phone: String,
        idCard: String,
        email: String,
        bcvRate: String
    ) {
        getPrefs(context).edit()
            .putString(KEY_DRAFT_MERCHANT_NAME, merchantName)
            .putString(KEY_DRAFT_BUSINESS_CATEGORY, category)
            .putString(KEY_DRAFT_PHONE, phone)
            .putString(KEY_DRAFT_ID_CARD, idCard)
            .putString(KEY_DRAFT_EMAIL, email)
            .putString(KEY_DRAFT_BCV_RATE, bcvRate)
            .apply()
    }

    fun clearSettingsDraft(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_DRAFT_MERCHANT_NAME)
            .remove(KEY_DRAFT_BUSINESS_CATEGORY)
            .remove(KEY_DRAFT_PHONE)
            .remove(KEY_DRAFT_ID_CARD)
            .remove(KEY_DRAFT_EMAIL)
            .remove(KEY_DRAFT_BCV_RATE)
            .apply()
    }

    /**
     * Restablece la app a su estado inicial de fábrica (eliminando configuración, perfil, bancos y QRs).
     */
    fun resetToFactorySettings(context: Context) {
        val prefs = getPrefs(context)
        prefs.edit().clear().apply()
        // Establecer primer lanzamiento en true y onboarding incompleto
        prefs.edit()
            .putBoolean(KEY_FIRST_LAUNCH, true)
            .putBoolean(KEY_ONBOARDING_COMPLETED, false)
            .putInt(KEY_ONBOARDING_STEP, 1)
            .apply()

        // Eliminar archivos locales de QRs si existen
        try {
            val qrDir = java.io.File(context.filesDir, "bank_qrs")
            if (qrDir.exists()) qrDir.deleteRecursively()
        } catch (_: Exception) {}
    }

    fun hasSettingsDraft(context: Context): Boolean {
        val prefs = getPrefs(context)
        return prefs.contains(KEY_DRAFT_PHONE) || prefs.contains(KEY_DRAFT_ID_CARD) || prefs.contains(KEY_DRAFT_MERCHANT_NAME)
    }

    fun getSettingsDraft(context: Context): Map<String, String> {
        val prefs = getPrefs(context)
        return mapOf(
            KEY_DRAFT_MERCHANT_NAME to (prefs.getString(KEY_DRAFT_MERCHANT_NAME, "") ?: ""),
            KEY_DRAFT_BUSINESS_CATEGORY to (prefs.getString(KEY_DRAFT_BUSINESS_CATEGORY, "") ?: ""),
            KEY_DRAFT_PHONE to (prefs.getString(KEY_DRAFT_PHONE, "") ?: ""),
            KEY_DRAFT_ID_CARD to (prefs.getString(KEY_DRAFT_ID_CARD, "") ?: ""),
            KEY_DRAFT_EMAIL to (prefs.getString(KEY_DRAFT_EMAIL, "") ?: ""),
            KEY_DRAFT_BCV_RATE to (prefs.getString(KEY_DRAFT_BCV_RATE, "") ?: "")
        )
    }

    fun getSecurityPin(context: Context): String {
        return getPrefs(context).getString(KEY_SECURITY_PIN, DEFAULT_SECURITY_PIN) ?: DEFAULT_SECURITY_PIN
    }

    fun setSecurityPin(context: Context, pin: String) {
        getPrefs(context).edit().putString(KEY_SECURITY_PIN, pin.trim()).apply()
    }

    fun hasCustomSecurityPin(context: Context): Boolean {
        return getPrefs(context).contains(KEY_SECURITY_PIN)
    }

    /**
     * Guarda un acuerdo de cobro (total o abono parcial) con céntimos de conciliación para un deudor,
     * válido por 48 horas, para que cuando llegue el Pago Móvil exacto se descuente automáticamente.
     */
    fun savePendingDebtorConciliation(
        context: Context,
        debtorId: Long,
        exactAmountVes: Double,
        discountAmountUsd: Double
    ) {
        val prefs = getPrefs(context)
        prefs.edit()
            .putString("pending_concil_${debtorId}", "$exactAmountVes|$discountAmountUsd|${System.currentTimeMillis()}")
            .apply()
    }

    fun getPendingDebtorConciliation(context: Context, debtorId: Long): Pair<Double, Double>? {
        val raw = getPrefs(context).getString("pending_concil_${debtorId}", null) ?: return null
        val parts = raw.split("|")
        if (parts.size < 3) return null
        val ves = parts[0].toDoubleOrNull() ?: return null
        val usd = parts[1].toDoubleOrNull() ?: return null
        val ts = parts[2].toLongOrNull() ?: return null
        // Vigencia de 48 horas para el acuerdo de cobro
        if (System.currentTimeMillis() - ts > 48L * 60 * 60 * 1000L) {
            clearPendingDebtorConciliation(context, debtorId)
            return null
        }
        return Pair(ves, usd)
    }

    fun clearPendingDebtorConciliation(context: Context, debtorId: Long) {
        getPrefs(context).edit().remove("pending_concil_${debtorId}").apply()
    }

    data class PendingAmbiguousConciliation(
        val txId: Long,
        val amountLocal: Double,
        val amountUsd: Double,
        val bankName: String,
        val reference: String,
        val debtorIds: List<Long>
    )

    /**
     * Guarda una conciliación ambigua (cuando varios deudores en Colombia deben el mismo monto exacto)
     * para preguntarle al usuario en cuanto abra Zeasy a cuál cliente asignarle el abono.
     */
    fun savePendingAmbiguousConciliation(
        context: Context,
        txId: Long,
        amountLocal: Double,
        amountUsd: Double,
        bankName: String,
        reference: String,
        debtorIds: List<Long>
    ) {
        if (debtorIds.isEmpty()) return
        val idsStr = debtorIds.joinToString(",")
        getPrefs(context).edit()
            .putString("pending_ambiguous_concil", "$txId|$amountLocal|$amountUsd|${bankName.replace("|", "")}|${reference.replace("|", "")}|$idsStr|${System.currentTimeMillis()}")
            .apply()
    }

    fun getAndClearPendingAmbiguousConciliation(context: Context): PendingAmbiguousConciliation? {
        val prefs = getPrefs(context)
        val raw = prefs.getString("pending_ambiguous_concil", null) ?: return null
        prefs.edit().remove("pending_ambiguous_concil").apply()
        val parts = raw.split("|")
        if (parts.size < 7) return null
        val txId = parts[0].toLongOrNull() ?: return null
        val amountLocal = parts[1].toDoubleOrNull() ?: return null
        val amountUsd = parts[2].toDoubleOrNull() ?: return null
        val bankName = parts[3]
        val reference = parts[4]
        val debtorIds = parts[5].split(",").mapNotNull { it.toLongOrNull() }
        val ts = parts[6].toLongOrNull() ?: return null
        if (debtorIds.isEmpty() || (System.currentTimeMillis() - ts) > 24L * 60 * 60 * 1000L) return null
        return PendingAmbiguousConciliation(txId, amountLocal, amountUsd, bankName, reference, debtorIds)
    }

    // --- GESTIÓN MULTIPAÍS (VENEZUELA, COLOMBIA, ARGENTINA) Y ASISTENTE PASO A PASO ---
    private const val KEY_COUNTRY_CODE = "pref_country_code"
    private const val KEY_COUNTRY_SELECTED_INITIAL = "pref_country_selected_initial"
    private const val KEY_ONBOARDING_COMPLETED = "pref_onboarding_completed"
    private const val KEY_ONBOARDING_STEP = "pref_onboarding_step"

    fun isOnboardingCompleted(context: Context): Boolean {
        val prefs = getPrefs(context)
        if (prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)) {
            return true
        }
        // Si es un usuario existente que ya tenía configurados teléfono y documento válidos, no bloquearlo
        val profile = getUserProfile(context)
        val hasValidData = profile.phoneNumber.length >= 7 && profile.idCard.length >= 4 && hasSelectedCountryOnFirstLaunch(context)
        if (hasValidData && !isFirstLaunch(context)) {
            prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, true).apply()
            return true
        }
        return false
    }

    fun setOnboardingCompleted(context: Context, completed: Boolean) {
        getPrefs(context).edit()
            .putBoolean(KEY_ONBOARDING_COMPLETED, completed)
            .putBoolean(KEY_FIRST_LAUNCH, false)
            .apply()
    }

    fun getOnboardingStep(context: Context): Int {
        return getPrefs(context).getInt(KEY_ONBOARDING_STEP, 1).coerceIn(1, 6)
    }

    fun setOnboardingStep(context: Context, step: Int) {
        getPrefs(context).edit().putInt(KEY_ONBOARDING_STEP, step.coerceIn(1, 6)).apply()
    }

    /**
     * Guarda progresivamente en tiempo real cada dato ingresado en el asistente paso a paso,
     * asegurando que nunca se pierda información aunque el usuario salga a otorgar permisos o cierre la app.
     */
    fun saveProgressiveOnboardingData(
        context: Context,
        merchantName: String? = null,
        category: String? = null,
        phone: String? = null,
        idCard: String? = null,
        bcvRate: Double? = null
    ) {
        val editor = getPrefs(context).edit()
        if (merchantName != null) {
            editor.putString(KEY_MERCHANT_NAME, merchantName.trim())
            editor.putString(KEY_DRAFT_MERCHANT_NAME, merchantName.trim())
        }
        if (!category.isNullOrBlank()) {
            editor.putString(KEY_BUSINESS_CATEGORY, category.trim())
            editor.putString(KEY_DRAFT_BUSINESS_CATEGORY, category.trim())
        }
        if (phone != null) {
            editor.putString(KEY_PHONE, phone.trim())
            editor.putString(KEY_DRAFT_PHONE, phone.trim())
        }
        if (idCard != null) {
            editor.putString(KEY_ID_CARD, idCard.trim())
            editor.putString(KEY_DRAFT_ID_CARD, idCard.trim())
        }
        if (bcvRate != null && bcvRate > 0.0) {
            editor.putFloat(KEY_BCV_RATE, bcvRate.toFloat())
        }
        editor.apply()
    }

    fun getCountryCode(context: Context): CountryCode {
        val raw = getPrefs(context).getString(KEY_COUNTRY_CODE, "VE")
        return CountryCode.fromIso(raw)
    }

    fun getCountryProfile(context: Context): com.cobrix.pocket.data.model.CountryProfile {
        return com.cobrix.pocket.data.model.CountryProfileCatalog.getProfile(getCountryCode(context))
    }

    fun hasSelectedCountryOnFirstLaunch(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_COUNTRY_SELECTED_INITIAL, false)
    }

    fun setCountryCode(context: Context, country: CountryCode) {
        val prefs = getPrefs(context)
        val previous = getCountryCode(context)
        prefs.edit()
            .putString(KEY_COUNTRY_CODE, country.isoCode)
            .putBoolean(KEY_COUNTRY_SELECTED_INITIAL, true)
            .apply()

        // Si el usuario ya tenía un banco configurado y no pertenece al nuevo país seleccionado, adaptar al banco de ese país
        val currentBankCode = getPrimaryBankCode(context)
        val countryBanks = BankCatalog.getBanksForCountry(country)
        if (currentBankCode.isNotEmpty() && countryBanks.none { it.code.equals(currentBankCode, ignoreCase = true) }) {
            val defaultBank = BankCatalog.getDefaultBankForCountry(country)
            setPrimaryBank(context, defaultBank.code, defaultBank.name)
            // Filtrar bancos habilitados para mantener solo los del país activo y respetar restricciones de plan
            val allowedCodes = countryBanks.map { it.code }.toSet()
            val filtered = getEnabledBankCodes(context).filter { it in allowedCodes }.toMutableSet()
            if (filtered.isEmpty()) {
                filtered.add(defaultBank.code)
            }
            if (!PlanCapabilityManager.canUseMultibank(context)) {
                prefs.edit().putStringSet(KEY_ENABLED_BANKS, setOf(defaultBank.code)).apply()
            } else {
                prefs.edit().putStringSet(KEY_ENABLED_BANKS, filtered).apply()
            }
        } else if (previous != country && currentBankCode.isNotEmpty()) {
            sanitizeBasicPlanBank(context)
        }
    }

    // =========================================================================
    // VERIFICADOR DE PAGO INCOMPLETO (MONTO ESPERADO EN CAJA)
    // =========================================================================
    private const val KEY_EXPECTED_LOCAL = "expected_charge_local"
    private const val KEY_EXPECTED_USD = "expected_charge_usd"
    private const val KEY_EXPECTED_CRYPTO = "expected_charge_is_crypto"
    private const val KEY_EXPECTED_TS = "expected_charge_ts"

    data class ExpectedChargeMismatch(
        val expectedAmount: Double,
        val receivedAmount: Double,
        val missingAmount: Double,
        val isCrypto: Boolean
    )

    fun saveExpectedCharge(
        context: Context,
        expectedLocal: Double,
        expectedUsd: Double,
        isCrypto: Boolean = false
    ) {
        if (expectedLocal <= 0.0 && expectedUsd <= 0.0) return
        getPrefs(context).edit()
            .putFloat(KEY_EXPECTED_LOCAL, expectedLocal.toFloat())
            .putFloat(KEY_EXPECTED_USD, expectedUsd.toFloat())
            .putBoolean(KEY_EXPECTED_CRYPTO, isCrypto)
            .putLong(KEY_EXPECTED_TS, System.currentTimeMillis())
            .apply()
    }

    fun clearExpectedCharge(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_EXPECTED_LOCAL)
            .remove(KEY_EXPECTED_USD)
            .remove(KEY_EXPECTED_CRYPTO)
            .remove(KEY_EXPECTED_TS)
            .apply()
    }

    fun evaluateAndConsumeExpectedCharge(
        context: Context,
        receivedLocal: Double,
        receivedUsd: Double,
        isCrypto: Boolean
    ): ExpectedChargeMismatch? {
        val prefs = getPrefs(context)
        val ts = prefs.getLong(KEY_EXPECTED_TS, 0L)
        if (ts == 0L || (System.currentTimeMillis() - ts) > 600_000L) {
            if (ts != 0L) clearExpectedCharge(context)
            return null
        }

        val expIsCrypto = prefs.getBoolean(KEY_EXPECTED_CRYPTO, false)
        if (expIsCrypto != isCrypto) return null

        val expected = if (isCrypto) {
            prefs.getFloat(KEY_EXPECTED_USD, 0f).toDouble()
        } else {
            prefs.getFloat(KEY_EXPECTED_LOCAL, 0f).toDouble()
        }
        val received = if (isCrypto) receivedUsd else receivedLocal

        if (expected <= 0.05 || received <= 0.0) return null

        return if (received < expected - 0.05) {
            val missing = expected - received
            // Actualizar el monto restante esperado por si el cliente envía un segundo pago con la diferencia
            if (isCrypto) {
                prefs.edit().putFloat(KEY_EXPECTED_USD, missing.toFloat()).putLong(KEY_EXPECTED_TS, System.currentTimeMillis()).apply()
            } else {
                prefs.edit().putFloat(KEY_EXPECTED_LOCAL, missing.toFloat()).putLong(KEY_EXPECTED_TS, System.currentTimeMillis()).apply()
            }
            ExpectedChargeMismatch(expected, received, missing, isCrypto)
        } else {
            clearExpectedCharge(context)
            null
        }
    }

    // =========================================================================
    // ESTADO DE MODO CAJA ESPEJO (ADMINISTRADO DESDE PORTAL WEB)
    // =========================================================================
    private const val KEY_MIRROR_ROLE = "mirror_role" // "NONE", "OWNER", "CASHIER"
    private const val KEY_MIRROR_READ_ONLY = "mirror_read_only"
    private const val KEY_MIRROR_PEER_LABEL = "mirror_peer_label"
    private const val KEY_MIRROR_OWNER_ONLINE = "mirror_owner_online"
    private const val KEY_MIRROR_OWNER_LAST_SEEN = "mirror_owner_last_seen"
    private const val KEY_MIRROR_LAST_EVENT_ID = "mirror_last_event_id"

    fun setMirrorConfig(
        context: Context,
        role: String,
        readOnly: Boolean,
        peerLabel: String,
        ownerOnline: Boolean = false,
        ownerLastSeenText: String = ""
    ) {
        getPrefs(context).edit()
            .putString(KEY_MIRROR_ROLE, role.uppercase())
            .putBoolean(KEY_MIRROR_READ_ONLY, readOnly)
            .putString(KEY_MIRROR_PEER_LABEL, peerLabel)
            .putBoolean(KEY_MIRROR_OWNER_ONLINE, ownerOnline)
            .putString(KEY_MIRROR_OWNER_LAST_SEEN, ownerLastSeenText)
            .apply()
    }

    fun getMirrorRole(context: Context): String =
        getPrefs(context).getString(KEY_MIRROR_ROLE, "NONE") ?: "NONE"

    fun isMirrorOwner(context: Context): Boolean = getMirrorRole(context) == "OWNER"
    fun isMirrorCashier(context: Context): Boolean = getMirrorRole(context) == "CASHIER"
    fun isMirrorReadOnlyCashier(context: Context): Boolean =
        isMirrorCashier(context) && getPrefs(context).getBoolean(KEY_MIRROR_READ_ONLY, true)

    fun getMirrorPeerLabel(context: Context): String =
        getPrefs(context).getString(KEY_MIRROR_PEER_LABEL, "") ?: ""

    fun isMirrorOwnerOnline(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_MIRROR_OWNER_ONLINE, false)

    fun getMirrorOwnerLastSeen(context: Context): String =
        getPrefs(context).getString(KEY_MIRROR_OWNER_LAST_SEEN, "") ?: ""

    fun getMirrorLastEventId(context: Context): Long =
        getPrefs(context).getLong(KEY_MIRROR_LAST_EVENT_ID, 0L)

    fun setMirrorLastEventId(context: Context, eventId: Long) {
        val current = getMirrorLastEventId(context)
        if (eventId > current) {
            getPrefs(context).edit().putLong(KEY_MIRROR_LAST_EVENT_ID, eventId).apply()
        }
    }
}
