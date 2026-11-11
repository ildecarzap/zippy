package com.cobrix.pocket.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import com.cobrix.pocket.data.model.CountryProfile
import com.cobrix.pocket.data.model.CountryProfileCatalog
import com.cobrix.pocket.data.model.UserProfile
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generador de comprobantes digitales tipo ticket PNG listos para compartir por WhatsApp.
 */
object ReceiptHelper {

    data class ReceiptData(
        val amountLocal: Double,
        val amountUsd: Double,
        val isCrypto: Boolean,
        val bankName: String,
        val reference: String,
        val senderOrClient: String = "",
        val timestampMillis: Long = System.currentTimeMillis(),
        val debtorName: String? = null,
        val remainingDebtUsd: Double? = null
    )

    private val DATETIME_FMT = SimpleDateFormat("dd/MM/yyyy • hh:mm a", Locale.US)

    fun generateReceiptImageUri(
        context: Context,
        profile: UserProfile,
        countryProfile: CountryProfile,
        data: ReceiptData
    ): Uri? {
        return try {
            val width = 760
            val hasDebtorInfo = !data.debtorName.isNullOrBlank()
            val hasSender = data.senderOrClient.isNotBlank() && !hasDebtorInfo
            val hasRef = data.reference.isNotBlank()
            val height = 840 +
                (if (hasRef) 52 else 0) +
                (if (hasSender) 52 else 0) +
                (if (hasDebtorInfo) 140 else 0)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            // Fondo general gris suave fintech
            canvas.drawColor(Color.parseColor("#F1F5F9"))

            // Tarjeta blanca del ticket
            val cardMargin = 28f
            val cardRect = RectF(cardMargin, cardMargin, width - cardMargin, height - cardMargin)
            val paintCard = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
                setShadowLayer(16f, 0f, 6f, Color.argb(28, 15, 23, 42))
            }
            canvas.drawRoundRect(cardRect, 32f, 32f, paintCard)

            // Header degradado Deep Teal -> Esmeralda
            val headerHeight = 178f
            val headerRect = RectF(cardMargin, cardMargin, width - cardMargin, cardMargin + headerHeight)
            val paintHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    cardMargin, cardMargin, width - cardMargin, cardMargin + headerHeight,
                    Color.parseColor("#0A2540"),
                    Color.parseColor("#0F766E"),
                    Shader.TileMode.CLAMP
                )
            }
            // Dibujar header redondeado arriba y recto abajo
            canvas.save()
            val clipPath = android.graphics.Path().apply {
                addRoundRect(
                    headerRect,
                    floatArrayOf(32f, 32f, 32f, 32f, 0f, 0f, 0f, 0f),
                    android.graphics.Path.Direction.CW
                )
            }
            canvas.clipPath(clipPath)
            canvas.drawRect(headerRect, paintHeader)
            canvas.restore()

            val paintBrand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 26f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val paintHeaderSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CCFBF1")
                textSize = 19f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val merchant = profile.merchantName.ifBlank { "Comercio Zeasy" }
            canvas.drawText("ZEASY • COMPROBANTE DE PAGO", cardMargin + 36f, cardMargin + 58f, paintBrand)
            canvas.drawText(merchant, cardMargin + 36f, cardMargin + 96f, paintHeaderSub)

            // Badge "✅ PAGO CONFIRMADO"
            val badgeRect = RectF(cardMargin + 36f, cardMargin + 114f, cardMargin + 320f, cardMargin + 154f)
            val paintBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#10B981")
            }
            canvas.drawRoundRect(badgeRect, 20f, 20f, paintBadgeBg)
            val paintBadgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 19f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText("✓  PAGO CONFIRMADO", cardMargin + 58f, cardMargin + 141f, paintBadgeText)

            var y = cardMargin + headerHeight + 52f

            // Caja destacada de monto
            val amountBox = RectF(cardMargin + 36f, y - 16f, width - cardMargin - 36f, y + 132f)
            val paintAmountBox = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F0FDF4")
                style = Paint.Style.FILL
            }
            val paintAmountStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#BBF7D0")
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            canvas.drawRoundRect(amountBox, 20f, 20f, paintAmountBox)
            canvas.drawRoundRect(amountBox, 20f, 20f, paintAmountStroke)

            val paintLabelCenter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 19f
                textAlign = Paint.Align.CENTER
            }
            val paintBigAmount = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 48f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val paintSubAmount = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#047857")
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }

            val centerX = width / 2f
            val mainAmountStr: String
            val subAmountStr: String
            val isBiCurrency = countryProfile.supportsExchangeRate

            if (data.isCrypto && data.amountUsd > 0.0) {
                mainAmountStr = String.format(Locale.US, "$%.2f USDT", data.amountUsd)
                subAmountStr = if (isBiCurrency && data.amountLocal > 0.0) {
                    String.format(Locale.US, "Equivalente: Bs. %.2f", data.amountLocal)
                } else {
                    "Binance Pay • Cripto Confirmado"
                }
            } else if (isBiCurrency) {
                mainAmountStr = String.format(Locale.US, "Bs. %.2f", data.amountLocal)
                val usdEq = if (data.amountUsd > 0.0) data.amountUsd else if (profile.bcvRate > 0) data.amountLocal / profile.bcvRate else 0.0
                subAmountStr = if (usdEq > 0.0) String.format(Locale.US, "≈ $%.2f USD", usdEq) else "Bolívares (VES)"
            } else {
                mainAmountStr = String.format(Locale.US, "%s %.2f", countryProfile.localCurrencySymbol, data.amountLocal)
                subAmountStr = "${countryProfile.flagEmoji} ${countryProfile.displayName} (${countryProfile.localCurrencyCode})"
            }

            canvas.drawText("MONTO RECIBIDO", centerX, y + 18f, paintLabelCenter)
            canvas.drawText(mainAmountStr, centerX, y + 74f, paintBigAmount)
            canvas.drawText(subAmountStr, centerX, y + 110f, paintSubAmount)

            y += 172f

            // Línea punteada tipo ticket
            val paintDash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1")
                strokeWidth = 2f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
            }
            canvas.drawLine(cardMargin + 36f, y, width - cardMargin - 36f, y, paintDash)
            y += 46f

            val paintRowLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 22f
                textAlign = Paint.Align.LEFT
            }
            val paintRowValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }

            fun drawDetailRow(label: String, value: String) {
                canvas.drawText(label, cardMargin + 40f, y, paintRowLabel)
                canvas.drawText(value, width - cardMargin - 40f, y, paintRowValue)
                y += 50f
            }

            drawDetailRow("Fecha y hora:", DATETIME_FMT.format(Date(data.timestampMillis)))
            drawDetailRow("Método / Entidad:", data.bankName.ifBlank { "Pago Registrado" })
            if (hasRef) {
                drawDetailRow("Referencia:", "•••• ${data.reference}")
            }
            if (hasSender) {
                val safeSender = if (data.senderOrClient.length > 26) data.senderOrClient.take(23) + "..." else data.senderOrClient
                drawDetailRow("Origen / Cliente:", safeSender)
            }

            // Bloque especial para Libreta de Fiados
            if (hasDebtorInfo) {
                y += 6f
                val fiadoBox = RectF(cardMargin + 36f, y - 22f, width - cardMargin - 36f, y + 92f)
                val paintFiadoBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#EFF6FF")
                }
                canvas.drawRoundRect(fiadoBox, 16f, 16f, paintFiadoBg)
                canvas.drawText("Cliente en Libreta:", cardMargin + 54f, y + 14f, paintRowLabel)
                canvas.drawText(data.debtorName ?: "", width - cardMargin - 54f, y + 14f, paintRowValue)

                val rem = data.remainingDebtUsd ?: 0.0
                val statusLabel = if (rem <= 0.01) "Estado de cuenta:" else "Saldo restante:"
                val statusVal = if (rem <= 0.01) {
                    "✅ ¡Cuenta al día!"
                } else if (isBiCurrency) {
                    val remVes = if (profile.bcvRate > 0) rem * profile.bcvRate else 0.0
                    String.format(Locale.US, "$%.2f USD (Bs. %.2f)", rem, remVes)
                } else {
                    String.format(Locale.US, "%s %.2f", countryProfile.localCurrencySymbol, rem)
                }
                canvas.drawText(statusLabel, cardMargin + 54f, y + 60f, paintRowLabel)
                canvas.drawText(statusVal, width - cardMargin - 54f, y + 60f, paintRowValue)
                y += 120f
            }

            // Footer
            y += 14f
            canvas.drawLine(cardMargin + 36f, y, width - cardMargin - 36f, y, paintDash)
            y += 42f
            val paintFooter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#94A3B8")
                textSize = 18f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Comprobante digital verificado con Zeasy", centerX, y, paintFooter)

            val receiptsDir = File(context.cacheDir, "receipts")
            if (!receiptsDir.exists()) receiptsDir.mkdirs()
            // Limpiar recibos temporales antiguos (> 1 hora)
            receiptsDir.listFiles()?.forEach { oldFile ->
                if (System.currentTimeMillis() - oldFile.lastModified() > 3_600_000L) {
                    oldFile.delete()
                }
            }

            val outFile = File(receiptsDir, "zeasy_recibo_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            bitmap.recycle()
            Uri.fromFile(outFile)
        } catch (e: Exception) {
            android.util.Log.e("ReceiptHelper", "Error generando recibo PNG: ${e.message}", e)
            null
        }
    }

    fun shareReceiptViaWhatsApp(
        context: Context,
        data: ReceiptData,
        customerPhone: String = "",
        countryProfile: CountryProfile = PreferencesHelper.getCountryProfile(context)
    ) {
        val profile = PreferencesHelper.getUserProfile(context)
        val uri = generateReceiptImageUri(context, profile, countryProfile, data)
        if (uri == null) {
            Toast.makeText(context, "No se pudo generar el comprobante", Toast.LENGTH_SHORT).show()
            return
        }

        val merchant = profile.merchantName.ifBlank { "nuestro comercio" }
        val amountLabel = when {
            data.isCrypto && data.amountUsd > 0.0 -> String.format(Locale.US, "$%.2f USDT", data.amountUsd)
            countryProfile.supportsExchangeRate -> String.format(Locale.US, "Bs. %.2f", data.amountLocal)
            else -> String.format(Locale.US, "%s %.2f", countryProfile.localCurrencySymbol, data.amountLocal)
        }
        val refSuffix = if (data.reference.isNotBlank()) " (Ref: ${data.reference})" else ""
        val caption = "✅ *Pago Confirmado en $merchant*\nMonto: *$amountLabel*$refSuffix\n¡Gracias por tu compra!"

        WhatsAppHelper.sendViaWhatsApp(
            context = context,
            customerPhone = customerPhone,
            message = caption,
            imageUri = uri
        )
    }
}

