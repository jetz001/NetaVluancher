package com.netav.safelauncher

import com.netav.safelauncher.util.VadDecision
import com.netav.safelauncher.util.VoiceVadController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceVadControllerTest {

    @Test
    fun cancelsWhenNoSpeechWithinFiveSeconds() {
        val vad = VoiceVadController(startMs = 0L)
        assertEquals(VadDecision.CALIBRATING, vad.update(100L, 400))
        assertEquals(VadDecision.CALIBRATING, vad.update(200L, 420))
        assertEquals(VadDecision.LISTENING, vad.update(1_000L, 450))
        assertEquals(VadDecision.CANCEL_NO_SPEECH, vad.update(5_100L, 450))
    }

    @Test
    fun adaptsNoiseFloorAboveCabinFanAndAutoSendsAfterSilence() {
        val vad = VoiceVadController(startMs = 0L)
        vad.update(100L, 1_500) // steady cabin AC fan noise
        vad.update(200L, 1_500)
        assertTrue(vad.thresholdValue() > 2_500)

        // Fan noise alone must NOT trigger speech
        assertEquals(VadDecision.LISTENING, vad.update(1_000L, 1_700))
        // Driver speaks clearly above fan noise
        assertEquals(VadDecision.SPEECH, vad.update(1_500L, 6_500))
        // Short pause -> still listening
        assertEquals(VadDecision.LISTENING, vad.update(2_600L, 1_400))
        // Silent for >= 1.8s after speech -> auto-send!
        assertEquals(VadDecision.AUTO_SEND_SILENCE, vad.update(3_400L, 1_400))
    }
}
