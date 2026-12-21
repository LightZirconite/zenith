package zenith.app

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import zenith.core.Buzz
import zenith.core.BuzzPattern
import zenith.core.BuzzStrength

/**
 * The driving-test practice's vibrations ([Buzz]): one, two or three short pulses of the motor at
 * the strength chosen ([BuzzPattern]). Given as an alarm's vibration, the one kind Android still
 * plays with the phone on silent, in "Ne pas déranger" (which lets the alarms through, see
 * [PracticeSilence]) and with the battery saver on; the touch-feedback setting does not mute it.
 * Any thread.
 */
object Buzzer {
    fun play(context: Context, buzz: Buzz, strength: BuzzStrength) {
        val vibrator = vibrator(context) ?: return
        runCatching {
            if (!vibrator.hasVibrator()) return
            val timings = BuzzPattern.timingsMs(buzz, strength)
            // Without amplitude control (older or cheaper motors) only the length tells the strength.
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, BuzzPattern.amplitudes(buzz, strength), -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(
                    effect,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
            }
        }.onFailure { Log.w("Zenith", "buzz", it) }
    }

    /** Whether the phone can vibrate at all (a head unit cannot). */
    fun available(context: Context): Boolean = runCatching { vibrator(context)?.hasVibrator() == true }.getOrDefault(false)

    private fun vibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    }.getOrNull()
}
