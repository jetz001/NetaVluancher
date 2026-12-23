package com.netav.safelauncher.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Base64
import java.io.File

/**
 * Lightweight MediaPlayer helper for playing short Thai TTS replies streamed from the MCP Hub.
 * Zero local TTS engine/model needed on the Neta V AC8257 head unit.
 * Temp file in cacheDir is overwritten and deleted immediately after playback completes.
 */
object TtsPlayerHelper {

    private var player: MediaPlayer? = null
    private var currentFile: File? = null

    fun playBase64Mp3(
        context: Context,
        audioBase64: String,
        onDone: (() -> Unit)? = null
    ) {
        stop()
        if (audioBase64.isBlank()) {
            onDone?.invoke()
            return
        }
        val appCtx = context.applicationContext
        val tempFile = File(appCtx.cacheDir, "netav_tts_reply.mp3")
        try {
            val bytes = Base64.decode(audioBase64, Base64.DEFAULT)
            if (bytes.isEmpty()) {
                onDone?.invoke()
                return
            }
            tempFile.writeBytes(bytes)
            currentFile = tempFile

            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener {
                    stop()
                    onDone?.invoke()
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    onDone?.invoke()
                    true
                }
                prepare()
                start()
            }
        } catch (_: Exception) {
            stop()
            onDone?.invoke()
        }
    }

    fun stop() {
        try {
            player?.let {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            player = null
            try {
                currentFile?.delete()
            } catch (_: Exception) {
            }
            currentFile = null
        }
    }
}
