package com.netav.safelauncher.util

import android.content.Context
import android.media.MediaRecorder
import java.io.File

/**
 * Lightweight short push-to-talk recorder (.m4a AAC, max 10s).
 * Writes only to app cacheDir and never streams audio before user taps the mic button.
 */
class VoiceRecorderHelper(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    val isRecording: Boolean
        get() = recorder != null

    fun start(): File {
        stopAndDiscard()
        val file = File(context.cacheDir, "netav_ptt.m4a")
        if (file.exists()) file.delete()

        @Suppress("DEPRECATION")
        val mr = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16000)
            setAudioChannels(1)
            setAudioEncodingBitRate(32000)
            setMaxDuration(10_000)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        outputFile = file
        return file
    }

    fun stopAndGetFile(): File? {
        val mr = recorder ?: return null
        val file = outputFile
        recorder = null
        return try {
            mr.stop()
            mr.release()
            if (file != null && file.exists() && file.length() > 0L) file else null
        } catch (_: Exception) {
            try { mr.release() } catch (_: Exception) {}
            file?.delete()
            null
        }
    }

    fun stopAndDiscard() {
        val mr = recorder
        recorder = null
        if (mr != null) {
            try { mr.stop() } catch (_: Exception) {}
            try { mr.release() } catch (_: Exception) {}
        }
        outputFile?.delete()
        outputFile = null
    }
}
