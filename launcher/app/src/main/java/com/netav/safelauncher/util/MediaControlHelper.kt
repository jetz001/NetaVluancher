package com.netav.safelauncher.util

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Lightweight standard media control helper (Prev / Play-Pause / Next).
 * Uses AudioManager.dispatchMediaKeyEvent — requires zero NotificationListenerService
 * or special OEM permissions on Neta V (Android 10).
 */
object MediaControlHelper {

    fun sendPrevious(context: Context): Boolean = dispatch(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    fun sendPlayPause(context: Context): Boolean = dispatch(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    fun sendNext(context: Context): Boolean = dispatch(context, KeyEvent.KEYCODE_MEDIA_NEXT)

    private fun dispatch(context: Context, keyCode: Int): Boolean {
        return try {
            val audioManager = context.applicationContext
                .getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            val now = SystemClock.uptimeMillis()
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
            true
        } catch (e: Exception) {
            CrashLogger.warn(context, "Media key dispatch failed: $keyCode", e)
            false
        }
    }
}
