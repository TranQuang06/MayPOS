package vn.maypos.kitchen.ui

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Short local cue only; no notification channel, player loop, service, or audio-focus request. */
internal class KitchenNotificationCue(context: Context) {
    private var tone: ToneGenerator? = null
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
    }

    fun play() {
        try {
            val player = tone ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).also { tone = it }
            player.startTone(ToneGenerator.TONE_PROP_ACK, 250)
        } catch (_: RuntimeException) {
            // Device sound availability never prevents the visible notification.
        }
        try {
            if (vibrator?.hasVibrator() == true) {
                vibrator.vibrate(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: RuntimeException) {
            // Hardware/policy may suppress vibration; the in-app notice remains available.
        }
    }

    fun close() {
        tone?.stopTone()
        tone?.release()
        tone = null
        vibrator?.cancel()
    }
}
