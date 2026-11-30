package com.rookjpg.roomsweep.alert

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Short audible and haptic feedback. A beep plus a buzz is far easier to notice
 * while you are sweeping a room than anything on the screen.
 */
class Alerts(context: Context) {

    private val appContext: Context = context.applicationContext
    private var tone: ToneGenerator? = null

    private fun toneGenerator(): ToneGenerator? {
        if (tone == null) {
            tone = try {
                ToneGenerator(AudioManager.STREAM_MUSIC, 90)
            } catch (t: Throwable) {
                null
            }
        }
        return tone
    }

    /** Rising confidence: a short beep. */
    fun beep() {
        toneGenerator()?.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
        vibrate(30L)
    }

    /** A stronger hit, used for the closest matches. */
    fun pulse() {
        toneGenerator()?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 140)
        vibrate(70L)
    }

    fun doubleBeep() {
        toneGenerator()?.startTone(ToneGenerator.TONE_PROP_BEEP2, 160)
        vibrate(40L)
    }

    private fun vibrate(millis: Long) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(millis)
        }
    }

    fun release() {
        try {
            tone?.release()
        } catch (t: Throwable) {
            // nothing useful to do here
        }
        tone = null
    }
}
