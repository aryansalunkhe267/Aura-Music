package com.example.utils

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Crisp haptic ticks for sliders and scrollers.
 *
 * Uses the phone's vibrator directly (the system "tick" effect on Android 10+), which is
 * noticeably clearer on Samsung One UI than Compose's built-in feedback types.
 */
object Haptics {

    @Suppress("DEPRECATION")
    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    /** Firm tick, used for every step while sliding. Full-strength short pulse. */
    @Suppress("DEPRECATION")
    fun tick(context: Context) {
        val v = vibrator(context) ?: return
        if (!v.hasVibrator()) return
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v.hasAmplitudeControl() ->
                    v.vibrate(VibrationEffect.createOneShot(22, 255))
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ->
                    v.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
                else -> v.vibrate(25)
            }
        } catch (e: Exception) {
            // Haptics must never crash the app
        }
    }

    /** Stronger, longer click: long press, limits (min/max volume), selection. */
    @Suppress("DEPRECATION")
    fun click(context: Context) {
        val v = vibrator(context) ?: return
        if (!v.hasVibrator()) return
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v.hasAmplitudeControl() ->
                    v.vibrate(VibrationEffect.createOneShot(45, 255))
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ->
                    v.vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE))
                else -> v.vibrate(45)
            }
        } catch (e: Exception) {
        }
    }
}
