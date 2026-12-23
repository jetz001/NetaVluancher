package com.netav.safelauncher.util

enum class VadDecision {
    CALIBRATING,
    LISTENING,
    SPEECH,
    CANCEL_NO_SPEECH,
    AUTO_SEND_SILENCE,
    AUTO_SEND_MAX_DURATION
}

/**
 * Pure Kotlin Adaptive Noise-Floor + Silence VAD controller for in-car Push-to-Talk.
 * - Calibrates ambient cabin fan/road noise during the first 300ms.
 * - Cancels automatically if no speech is detected within 5s.
 * - Auto-sends after 1.8s of silence once speech has been heard (hands-free after talking).
 * - Hard-caps recording at 10s.
 */
class VoiceVadController(
    private val startMs: Long,
    private val calibrationMs: Long = 300L,
    private val noSpeechTimeoutMs: Long = 5_000L,
    private val endSilenceMs: Long = 1_800L,
    private val maxDurationMs: Long = 10_000L,
    private val minSpeechFloor: Int = 900
) {
    private var noiseSamples = mutableListOf<Int>()
    private var noiseFloor = minSpeechFloor
    private var threshold = minSpeechFloor
    private var speechDetected = false
    private var lastSpeechMs = startMs

    fun thresholdValue(): Int = threshold

    fun update(nowMs: Long, amplitude: Int): VadDecision {
        val elapsed = (nowMs - startMs).coerceAtLeast(0L)
        if (elapsed >= maxDurationMs) {
            return if (speechDetected) VadDecision.AUTO_SEND_MAX_DURATION else VadDecision.CANCEL_NO_SPEECH
        }

        if (elapsed < calibrationMs) {
            noiseSamples.add(amplitude.coerceAtLeast(0))
            val avg = if (noiseSamples.isNotEmpty()) noiseSamples.average().toInt() else 0
            noiseFloor = avg
            // Adaptive threshold: stays safely above steady cabin AC/road hum
            threshold = (avg * 1.9 + 650.0).toInt().coerceAtLeast(minSpeechFloor)
            return VadDecision.CALIBRATING
        }

        val isVoice = amplitude >= threshold
        if (isVoice) {
            speechDetected = true
            lastSpeechMs = nowMs
            return VadDecision.SPEECH
        }

        if (!speechDetected) {
            return if (elapsed >= noSpeechTimeoutMs) {
                VadDecision.CANCEL_NO_SPEECH
            } else {
                VadDecision.LISTENING
            }
        }

        return if ((nowMs - lastSpeechMs) >= endSilenceMs) {
            VadDecision.AUTO_SEND_SILENCE
        } else {
            VadDecision.LISTENING
        }
    }
}
