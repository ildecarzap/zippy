package com.cobrix.pocket.service.parser

import com.cobrix.pocket.data.model.BankCode
import com.cobrix.pocket.data.model.ParsedPayment
import java.util.Locale

/**
 * Parser oficial para notificaciones de Nequi (Colombia).
 * Soporta formatos: "Recibiste $45.000,00 de JUAN PEREZ", "¡Te enviaron plata! Recibiste $ 25.000"
 */
class NequiParser : BankParser {
    override val bankCode = BankCode.CO_NEQUI

    override fun canHandle(packageName: String, title: String?, text: String): Boolean {
        val pkg = packageName.lowercase(Locale.ROOT)
        if (ParserUtils.isProhibitedMessagingPackage(pkg)) return false
        val combined = "${title.orEmpty()} $text".lowercase(Locale.ROOT)
        val isNequiOrigin = pkg == "com.nequi.mobileapp" ||
                BankCode.CO_NEQUI.knownPackageNames.any { pkg.equals(it, ignoreCase = true) } ||
                ((ParserUtils.isSmsPackage(pkg) && ParserUtils.isLegitimateBankSmsSender(title) || ParserUtils.isEmailPackage(pkg)) && combined.contains("nequi"))
        val isIncoming = combined.contains("recibiste") ||
                combined.contains("te envió") ||
                combined.contains("te envio") ||
                combined.contains("te enviaron")
        val isOutgoing = ParserUtils.isOutgoingTransaction(combined)
        return isNequiOrigin &&
                (isIncoming || isOutgoing) &&
                !ParserUtils.isPromotionalOrNonPaymentNotification(combined)
    }

    override fun parse(packageName: String, title: String?, text: String, postTimeMillis: Long): ParsedPayment? {
        val combined = "${title.orEmpty()} $text"
        val isOutgoing = ParserUtils.isOutgoingTransaction(combined)
        val (amount, rawAmount) = ParserUtils.extractAmount(combined) ?: return null
        val ref = ParserUtils.extractReference(combined) ?: (postTimeMillis % 10000).toString().padStart(4, '0')
        return ParsedPayment(
            monto = amount,
            montoRaw = rawAmount,
            moneda = "COP",
            bancoEmisor = "Nequi",
            bancoCodigo = BankCode.CO_NEQUI,
            referencia = ref,
            referenciaUltimos4 = ref.takeLast(4),
            paqueteOrigen = packageName,
            textoCrudo = combined,
            timestampMillis = postTimeMillis,
            isOutgoing = isOutgoing
        )
    }
}

/**
 * Parser oficial para notificaciones de DaviPlata y entradas Bre-B por Llaves (Colombia).
 * - DaviPlata -> DaviPlata (con monto): registro automático con monto.
 * - Bre-B -> DaviPlata (sin monto, ej. "Transaccion exitosa: Recibiste Plata de otra entidad usando Llaves..."):
 *   marca isAmountPending = true para que el usuario ingrese el monto rápidamente en caja.
 * - Salidas de DaviPlata (con monto, ej. "Pasaste $...", "Enviaste $...", "Pagaste $..."):
 *   marca isOutgoing = true para registrar el egreso automáticamente.
 */
class DaviPlataParser : BankParser {
    override val bankCode = BankCode.CO_DAVIPLATA

    private fun isDaviOutgoing(lower: String): Boolean {
        if (ParserUtils.isOutgoingTransaction(lower)) return true
        return lower.contains("pasaste") ||
                lower.contains("enviaste") ||
                lower.contains("pagaste") ||
                lower.contains("retiraste") ||
                lower.contains("sacaste") ||
                lower.contains("envio de plata") ||
                lower.contains("envío de plata") ||
                lower.contains("pago exitoso") ||
                lower.contains("compra aprobada") ||
                lower.contains("compra por")
    }

    private fun isBreBOrNoAmountIncoming(lower: String): Boolean {
        return lower.contains("usando llaves") ||
                lower.contains("de otra entidad") ||
                lower.contains("bre-b") ||
                lower.contains("breb") ||
                lower.contains("recibiste plata")
    }

    override fun canHandle(packageName: String, title: String?, text: String): Boolean {
        val pkg = packageName.lowercase(Locale.ROOT)
        if (ParserUtils.isProhibitedMessagingPackage(pkg)) return false
        val combined = "${title.orEmpty()} $text".lowercase(Locale.ROOT)
        val isDaviOrigin = pkg == "com.davivienda.daviplataapp" ||
                BankCode.CO_DAVIPLATA.knownPackageNames.any { pkg.equals(it, ignoreCase = true) } ||
                ((ParserUtils.isSmsPackage(pkg) && ParserUtils.isLegitimateBankSmsSender(title) || ParserUtils.isEmailPackage(pkg)) && combined.contains("daviplata"))
        val isIncoming = combined.contains("recibio") ||
                combined.contains("recibió") ||
                combined.contains("recibiste") ||
                combined.contains("te pasaron plata") ||
                isBreBOrNoAmountIncoming(combined)
        val isOutgoing = isDaviOutgoing(combined)
        return isDaviOrigin &&
                (isIncoming || isOutgoing) &&
                !ParserUtils.isPromotionalOrNonPaymentNotification(combined)
    }

    override fun parse(packageName: String, title: String?, text: String, postTimeMillis: Long): ParsedPayment? {
        val combined = "${title.orEmpty()} $text"
        val lower = combined.lowercase(Locale.ROOT)
        val isOutgoing = isDaviOutgoing(lower) && !lower.contains("recibiste") && !lower.contains("recibio") && !lower.contains("recibió")
        val extracted = ParserUtils.extractAmount(combined)
        val ref = ParserUtils.extractReference(combined) ?: (postTimeMillis % 10000).toString().padStart(4, '0')

        if (extracted == null) {
            // Caso Bre-B -> DaviPlata: la notificación confirma ingreso por Llaves pero no incluye el monto
            if (!isOutgoing && isBreBOrNoAmountIncoming(lower)) {
                val originLabel = if (lower.contains("llaves") || lower.contains("bre-b") || lower.contains("breb")) {
                    "Bre-B / DaviPlata"
                } else {
                    "DaviPlata"
                }
                return ParsedPayment(
                    monto = 0.0,
                    montoRaw = "PENDIENTE",
                    moneda = "COP",
                    bancoEmisor = originLabel,
                    bancoCodigo = BankCode.CO_DAVIPLATA,
                    referencia = ref,
                    referenciaUltimos4 = ref.takeLast(4),
                    paqueteOrigen = packageName,
                    textoCrudo = combined,
                    timestampMillis = postTimeMillis,
                    isOutgoing = false,
                    isAmountPending = true
                )
            }
            return null
        }

        val (amount, rawAmount) = extracted
        return ParsedPayment(
            monto = amount,
            montoRaw = rawAmount,
            moneda = "COP",
            bancoEmisor = "DaviPlata",
            bancoCodigo = BankCode.CO_DAVIPLATA,
            referencia = ref,
            referenciaUltimos4 = ref.takeLast(4),
            paqueteOrigen = packageName,
            textoCrudo = combined,
            timestampMillis = postTimeMillis,
            isOutgoing = isOutgoing,
            isAmountPending = false
        )
    }
}

/**
 * Parser oficial para notificaciones de Bancolombia (Colombia).
 */
class BancolombiaParser : BankParser {
    override val bankCode = BankCode.CO_BANCOLOMBIA

    override fun canHandle(packageName: String, title: String?, text: String): Boolean {
        val pkg = packageName.lowercase(Locale.ROOT)
        if (ParserUtils.isProhibitedMessagingPackage(pkg)) return false
        val combined = "${title.orEmpty()} $text".lowercase(Locale.ROOT)
        val isBcolOrigin = pkg == "kt.bancolombia" ||
                pkg == "com.todo1.mobile" ||
                BankCode.CO_BANCOLOMBIA.knownPackageNames.any { pkg.equals(it, ignoreCase = true) } ||
                ((ParserUtils.isSmsPackage(pkg) && ParserUtils.isLegitimateBankSmsSender(title) || ParserUtils.isEmailPackage(pkg)) && combined.contains("bancolombia"))
        val isIncoming = combined.contains("recibiste una transferencia") ||
                combined.contains("recibiste un pago") ||
                combined.contains("recibiste $") ||
                combined.contains("recibiste cop") ||
                combined.contains("transferencia recibida") ||
                combined.contains("te transfirieron") ||
                combined.contains("abono en tu cuenta")
        val isOutgoing = ParserUtils.isOutgoingTransaction(combined)
        return isBcolOrigin &&
                (isIncoming || isOutgoing) &&
                !ParserUtils.isPromotionalOrNonPaymentNotification(combined)
    }

    override fun parse(packageName: String, title: String?, text: String, postTimeMillis: Long): ParsedPayment? {
        val combined = "${title.orEmpty()} $text"
        val isOutgoing = ParserUtils.isOutgoingTransaction(combined)
        val (amount, rawAmount) = ParserUtils.extractAmount(combined) ?: return null
        val ref = ParserUtils.extractReference(combined) ?: (postTimeMillis % 10000).toString().padStart(4, '0')
        return ParsedPayment(
            monto = amount,
            montoRaw = rawAmount,
            moneda = "COP",
            bancoEmisor = "Bancolombia",
            bancoCodigo = BankCode.CO_BANCOLOMBIA,
            referencia = ref,
            referenciaUltimos4 = ref.takeLast(4),
            paqueteOrigen = packageName,
            textoCrudo = combined,
            timestampMillis = postTimeMillis,
            isOutgoing = isOutgoing
        )
    }
}

