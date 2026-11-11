package com.cobrix.pocket.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.cobrix.pocket.R
import com.cobrix.pocket.databinding.DialogPaymentCelebrationBinding
import com.cobrix.pocket.utils.PreferencesHelper
import com.cobrix.pocket.utils.ReceiptHelper
import java.util.Locale

/**
 * Helper compartido para mostrar la pantalla de celebración de cobro recibido,
 * alerta de pago incompleto y botón 1-toque para enviar recibo por WhatsApp.
 */
object CelebrationDialogHelper {

    fun show(
        activity: Activity,
        handler: Handler = Handler(Looper.getMainLooper()),
        previousDialog: AlertDialog?,
        amount: Double,
        ref: String,
        bank: String,
        phone: String,
        amountUsd: Double = 0.0,
        isCrypto: Boolean = false,
        expectedAmount: Double = 0.0,
        missingAmount: Double = 0.0,
        onFinished: (() -> Unit)? = null
    ): AlertDialog {
        previousDialog?.dismiss()
        handler.removeCallbacksAndMessages(null)

        val dialogBinding = DialogPaymentCelebrationBinding.inflate(activity.layoutInflater)
        val profile = PreferencesHelper.getUserProfile(activity)
        val countryProfile = PreferencesHelper.getCountryProfile(activity)

        val isCryptoPayment = isCrypto || bank.contains("Binance", ignoreCase = true) || bank.contains("Cripto", ignoreCase = true)
        val isIncomplete = missingAmount > 0.05 && expectedAmount > 0.05

        if (isIncomplete) {
            dialogBinding.tvCelebrationTitle.text = "⚠️ PAGO INCOMPLETO"
            dialogBinding.tvCelebrationTitle.setTextColor(Color.parseColor("#B45309"))
            dialogBinding.tvCelebrationSubtitle.text = "El monto recibido es menor al cobro en caja"
            dialogBinding.tvCelebrationIncompleteWarning.visibility = View.VISIBLE

            val sym = when {
                isCryptoPayment -> "$"
                countryProfile.supportsExchangeRate -> "Bs."
                else -> countryProfile.localCurrencySymbol
            }
            val unitSuffix = if (isCryptoPayment) " USDT" else ""
            dialogBinding.tvCelebrationIncompleteWarning.text = String.format(
                Locale.US,
                "⚠️ Solicitado: %s %.2f%s  •  Faltan: %s %.2f%s",
                sym, expectedAmount, unitSuffix,
                sym, missingAmount, unitSuffix
            )
        } else {
            dialogBinding.tvCelebrationTitle.text = "¡PAGO RECIBIDO!"
            dialogBinding.tvCelebrationTitle.setTextColor(ContextCompat.getColor(activity, R.color.income_green))
            dialogBinding.tvCelebrationSubtitle.text = "Confirmado automáticamente ⚡"
            dialogBinding.tvCelebrationIncompleteWarning.visibility = View.GONE
        }

        if (isCryptoPayment && amountUsd > 0.0) {
            dialogBinding.tvCelebrationAmountVes.text = String.format(Locale.US, "$%.2f USDT", amountUsd)
            dialogBinding.tvCelebrationAmountUsd.text = if (countryProfile.supportsExchangeRate) {
                String.format(Locale.US, "≈ Bs. %.2f (Tasa %.2f)", amount, profile.bcvRate)
            } else {
                "🟡 Binance Pay (Cripto USDT)"
            }
        } else if (countryProfile.supportsExchangeRate) {
            val calcUsd = if (profile.bcvRate > 0) amount / profile.bcvRate else 0.0
            dialogBinding.tvCelebrationAmountVes.text = String.format(Locale.US, "Bs. %.2f", amount)
            dialogBinding.tvCelebrationAmountUsd.text = String.format(Locale.US, "≈ $%.2f USD (Tasa %.2f)", calcUsd, profile.bcvRate)
        } else {
            dialogBinding.tvCelebrationAmountVes.text = String.format(Locale.US, "%s %.2f", countryProfile.localCurrencySymbol, amount)
            dialogBinding.tvCelebrationAmountUsd.text = "${countryProfile.flagEmoji} Pago verificado en ${countryProfile.localCurrencyCode}"
        }

        val resolvedBank = bank.ifEmpty { profile.bankName }
        dialogBinding.tvCelebrationBank.text = resolvedBank
        dialogBinding.tvCelebrationRef.text = if (ref.isNotEmpty()) "Ref: •••• $ref" else "Ref confirmada"

        if (phone.isNotBlank()) {
            dialogBinding.layoutCelebrationPhone.visibility = View.VISIBLE
            dialogBinding.tvCelebrationPhone.text = phone
        } else {
            dialogBinding.layoutCelebrationPhone.visibility = View.GONE
        }

        val dialog = AlertDialog.Builder(activity)
            .setView(dialogBinding.root)
            .setCancelable(true)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialogBinding.btnCelebrationSendReceipt.setOnClickListener {
            handler.removeCallbacksAndMessages(null)
            dialog.dismiss()
            val extractedPhone = phone.replace(Regex("[^0-9+]"), "").let {
                if (it.length >= 10) it else ""
            }
            ReceiptHelper.shareReceiptViaWhatsApp(
                context = activity,
                data = ReceiptHelper.ReceiptData(
                    amountLocal = amount,
                    amountUsd = amountUsd,
                    isCrypto = isCryptoPayment,
                    bankName = resolvedBank,
                    reference = ref,
                    senderOrClient = phone
                ),
                customerPhone = extractedPhone,
                countryProfile = countryProfile
            )
        }

        dialogBinding.layoutCelebrationRoot.setOnClickListener {
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            dialogBinding.confettiView.stopConfetti()
            handler.removeCallbacksAndMessages(null)
            onFinished?.invoke()
        }

        dialog.show()
        if (!isIncomplete) {
            dialogBinding.confettiView.startConfetti()
        }

        val dismissDelay = if (isIncomplete) 7000L else 4500L
        handler.postDelayed({
            if (!activity.isFinishing && !activity.isDestroyed && dialog.isShowing) {
                dialog.dismiss()
            }
        }, dismissDelay)

        return dialog
    }
}

