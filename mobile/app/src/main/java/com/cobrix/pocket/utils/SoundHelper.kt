package com.cobrix.pocket.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import com.cobrix.pocket.R
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Gestor unificado de alertas sonoras, vibración háptica y Text-To-Speech (Soundbox).
 * Diseñado como Singleton para que el Servicio en segundo plano y la Interfaz compartan
 * el mismo motor TTS pre-calentado, evitando colisiones de binders y demoras.
 */
class SoundHelper private constructor(private val context: Context) : TextToSpeech.OnInitListener {

    private data class QueuedVoicePhrase(
        val phrase: String,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private var tts: TextToSpeech? = null
    @Volatile
    private var isTtsInitialized = false
    private val pendingPhrasesQueue = ConcurrentLinkedQueue<QueuedVoicePhrase>()
    private var ttsWakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val TAG = "SoundHelper"
        private const val MAX_FRESH_VOICE_AGE_MS = 45_000L // 45 segundos máximo para anunciar voz encolada

        @Volatile
        private var instance: SoundHelper? = null

        fun getInstance(context: Context): SoundHelper {
            return instance ?: synchronized(this) {
                instance ?: SoundHelper(context.applicationContext).also { instance = it }
            }
        }
    }

    init {
        initTtsEngine()
    }

    private fun initTtsEngine() {
        try {
            tts = TextToSpeech(context.applicationContext, this)
        } catch (e: Exception) {
            Log.e(TAG, "Error inicializando TextToSpeech", e)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            try {
                // USAGE_ASSISTANCE_SONIFICATION asegura que la voz suene como alerta del sistema/soundbox
                // incluso con pantalla apagada o en segundo plano
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                tts?.setAudioAttributes(audioAttrs)
            } catch (_: Exception) {}

            val countryProfile = PreferencesHelper.getCountryProfile(context)
            val result = tts?.setLanguage(countryProfile.ttsLocale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                // Fallback a español general
                tts?.setLanguage(Locale("es", "ES"))
            }
            isTtsInitialized = true
            Log.i(TAG, "✅ Motor TextToSpeech inicializado con éxito.")

            // Si llegó un pago justo mientras el motor TTS despertaba, anunciarlo de inmediato
            flushPendingPhrases()
        } else {
            Log.e(TAG, "Fallo al inicializar TTS: status $status")
        }
    }

    private fun acquireWakeLock(durationMs: Long = 6_000L) {
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (ttsWakeLock == null) {
                ttsWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Zeasy:TtsSpeechWakeLock")
            }
            ttsWakeLock?.acquire(durationMs)
        } catch (e: Exception) {
            Log.w(TAG, "Aviso al adquirir WakeLock de voz: ${e.message}")
        }
    }

    private fun flushPendingPhrases() {
        if (!isTtsInitialized || tts == null) return
        val now = System.currentTimeMillis()

        // Filtrar y descartar cobros viejos (>45s) para NUNCA "cantar todos los encolados" al abrir la app
        val freshPhrases = mutableListOf<String>()
        while (pendingPhrasesQueue.isNotEmpty()) {
            val item = pendingPhrasesQueue.poll() ?: break
            if ((now - item.timestampMs) <= MAX_FRESH_VOICE_AGE_MS) {
                freshPhrases.add(item.phrase)
            } else {
                Log.d(TAG, "Descartada frase TTS antigua acumulada: ${item.phrase}")
            }
        }

        if (freshPhrases.isEmpty()) return

        // Si se acumularon múltiples pagos frescos en ráfaga, solo cantar el último para no aturdir al comercio
        val phraseToAnnounce = freshPhrases.last()
        try {
            acquireWakeLock()
            tts?.speak(phraseToAnnounce, TextToSpeech.QUEUE_FLUSH, null, "PAYMENT_ANNOUNCE_${System.currentTimeMillis()}")
        } catch (e: Exception) {
            Log.e(TAG, "Error vaciando frase TTS", e)
        }
    }

    /**
     * Limpia la cola de frases en espera para evitar repeticiones
     */
    fun clearPendingQueue() {
        pendingPhrasesQueue.clear()
    }

    /**
     * Verifica el estado del timbre del teléfono:
     * - RINGER_MODE_VIBRATE: Solo vibración distintiva (no habla ni suena).
     * - RINGER_MODE_SILENT: Silencio total.
     * - RINGER_MODE_NORMAL: Voz / Sonido + vibración distintiva.
     */
    private fun getRingerMode(): Int {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
    }

    /**
     * Ejecuta un patrón de vibración rítmico único (3 pulsos cortos + 1 pulso largo potente: "ta-ta-ta — TAAA")
     * para diferenciar claramente un Pago Recibido de cualquier notificación común cuando el teléfono está en vibrador.
     */
    fun vibrateDistinctPaymentPattern() {
        try {
            val timings = longArrayOf(0L, 110L, 70L, 110L, 70L, 110L, 110L, 480L)
            val amplitudes = intArrayOf(0, 255, 0, 255, 0, 255, 0, 255)

            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(timings, -1)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error ejecutando vibración distintiva de pago", e)
        }
    }

    /**
     * Reproduce el sonido de caja registradora 'Ka-ching' de alta fidelidad,
     * o cae elegantemente al timbre de notificación nativo si falla el MediaPlayer.
     */
    fun playCashRegisterSound() {
        val ringerMode = getRingerMode()
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) return
        if (ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
            vibrateDistinctPaymentPattern()
            return
        }

        vibrateDistinctPaymentPattern()
        try {
            val mediaPlayer = MediaPlayer.create(context, R.raw.cash_register)
            if (mediaPlayer != null) {
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                mediaPlayer.setAudioAttributes(audioAttrs)
                mediaPlayer.setOnCompletionListener { mp ->
                    mp.reset()
                    mp.release()
                }
                mediaPlayer.start()
            } else {
                playFallbackNotificationSound()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reproduciendo sonido de caja", e)
            playFallbackNotificationSound()
        }
    }

    /**
     * Fallback con el sonido predeterminado de notificación de Android.
     */
    private fun playFallbackNotificationSound() {
        try {
            val notificationUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(context, notificationUri)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            ringtone.audioAttributes = audioAttrs
            ringtone.play()
        } catch (e: Exception) {
            Log.e(TAG, "Error reproduciendo chime fallback", e)
        }
    }

    private fun speakOrQueue(phrase: String, utteranceId: String) {
        val ringerMode = getRingerMode()
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) return
        if (ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
            vibrateDistinctPaymentPattern()
            return
        }

        vibrateDistinctPaymentPattern()
        if (!isTtsInitialized || tts == null) {
            pendingPhrasesQueue.offer(QueuedVoicePhrase(phrase))
            if (tts == null) {
                initTtsEngine()
            }
            return
        }

        try {
            acquireWakeLock()
            val res = tts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (res == TextToSpeech.ERROR) {
                // Si el servicio TTS del sistema se desconectó en segundo plano, reconectar y encolar
                isTtsInitialized = false
                pendingPhrasesQueue.offer(QueuedVoicePhrase(phrase))
                initTtsEngine()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error anunciando voz", e)
        }
    }

    /**
     * Anuncia el pago recibido mediante voz sintética clara adaptada a la moneda del país activo.
     */
    fun announcePayment(amount: Double) {
        val currencyWord = PreferencesHelper.getCountryProfile(context).localCurrencyVoiceName
        val formatted = String.format(Locale.US, "%.0f", amount)
        val phrase = "Pago recibido. $formatted $currencyWord."
        speakOrQueue(phrase, "PAYMENT_ANNOUNCE")
    }

    /**
     * Anuncia un pago que concilió automáticamente la deuda de un cliente en la Libreta.
     */
    fun announceReconciledPayment(amount: Double, debtorName: String) {
        val currencyWord = PreferencesHelper.getCountryProfile(context).localCurrencyVoiceName
        val formatted = String.format(Locale.US, "%.0f", amount)
        val phrase = "Pago recibido de $formatted $currencyWord. Abonado a la cuenta de $debtorName."
        speakOrQueue(phrase, "PAYMENT_RECONCILED_ANNOUNCE")
    }

    /**
     * Anuncia el pago recibido en cripto / USDT por voz sintética.
     */
    fun announceCryptoPayment(amount: Double, currency: String = "dólares") {
        val formatted = if (amount % 1.0 == 0.0) String.format(Locale.US, "%.0f", amount) else String.format(Locale.US, "%.2f", amount)
        val phrase = "Pago recibido por Binance Pay. $formatted $currency."
        speakOrQueue(phrase, "PAYMENT_ANNOUNCE")
    }

    /**
     * Advierte por voz si el monto recibido es inferior al monto solicitado en caja.
     */
    fun announceIncompletePayment(received: Double, missing: Double, isCrypto: Boolean = false) {
        val currencyWord = if (isCrypto) "dólares" else PreferencesHelper.getCountryProfile(context).localCurrencyVoiceName
        val recStr = if (received % 1.0 == 0.0) String.format(Locale.US, "%.0f", received) else String.format(Locale.US, "%.2f", received)
        val missStr = if (missing % 1.0 == 0.0) String.format(Locale.US, "%.0f", missing) else String.format(Locale.US, "%.2f", missing)
        val phrase = "Atención. Pago incompleto de $recStr $currencyWord. Faltan $missStr."
        speakOrQueue(phrase, "PAYMENT_INCOMPLETE_ANNOUNCE")
    }

    /**
     * Anuncia el egreso o gasto registrado por voz.
     */
    fun announceExpense(amount: Double) {
        val currencyWord = PreferencesHelper.getCountryProfile(context).localCurrencyVoiceName
        val formatted = String.format(Locale.US, "%.0f", amount)
        val phrase = "Gasto registrado. $formatted $currencyWord."
        speakOrQueue(phrase, "EXPENSE_ANNOUNCE")
    }

    /**
     * Anuncia un pago recibido sin monto en la notificación (ej. Bre-B hacia DaviPlata)
     * invitando al usuario a ingresar el valor manualmente.
     */
    fun announcePendingAmountPayment(bankName: String = "DaviPlata") {
        val phrase = "Recibiste plata por llaves en $bankName. Abre Zeasy para ingresar el monto."
        speakOrQueue(phrase, "PAYMENT_PENDING_AMOUNT_ANNOUNCE")
    }

    fun shutdown() {
        pendingPhrasesQueue.clear()
        try {
            if (ttsWakeLock?.isHeld == true) {
                ttsWakeLock?.release()
            }
        } catch (_: Exception) {}
        tts?.stop()
        tts?.shutdown()
    }
}
