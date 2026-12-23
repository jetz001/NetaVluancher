package com.netav.safelauncher.util

import android.content.Context
import android.media.MediaRecorder
import java.io.File

/**
 * Lightweight short push-to-talk recorder (.m4a AAC, max 10s).
 * Prefers VOICE_RECOGNITION audio source for hardware noise suppression / AGC in EV cabins
 * (falls back to MIC cleanly if unsupported on the head unit ROM).
 * Writes only to app cacheDir and exposes maxAmplitude for live waveform + VAD.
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

        val mr = try {
            createAndStart(file, MediaRecorder.AudioSource.VOICE_RECOGNITION)
        } catch (_: Exception) {
            createAndStart(file, MediaRecorder.AudioSource.MIC)
        }
        recorder = mr
        outputFile = file
        return file
    }

    @Suppress("DEPRECATION")
    private fun createAndStart(file: File, audioSource: Int): MediaRecorder {
        return MediaRecorder().apply {
            setAudioSource(audioSource)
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
    }

    fun getMaxAmplitude(): Int {
        val mr = recorder ?: return 0
        return try {
            mr.maxAmplitude.coerceAtLeast(0)
        } catch (_: Exception) {
            0
        }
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
