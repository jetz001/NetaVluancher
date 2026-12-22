package com.netav.safelauncher

import com.netav.safelauncher.data.SafeLauncherPrefs
import org.junit.Assert.assertEquals
import org.junit.Test

class DimFilterTest {
    @Test
    fun clampDimPercent_clampsToZeroAndEighty() {
        assertEquals(0, SafeLauncherPrefs.clampDimPercent(-10))
        assertEquals(0, SafeLauncherPrefs.clampDimPercent(0))
        assertEquals(45, SafeLauncherPrefs.clampDimPercent(45))
        assertEquals(80, SafeLauncherPrefs.clampDimPercent(80))
        assertEquals(80, SafeLauncherPrefs.clampDimPercent(100))
    }

    @Test
    fun dimPercentToAlpha_mapsLinearly() {
        assertEquals(0f, SafeLauncherPrefs.dimPercentToAlpha(0), 0.001f)
        assertEquals(0.4f, SafeLauncherPrefs.dimPercentToAlpha(40), 0.001f)
        assertEquals(0.8f, SafeLauncherPrefs.dimPercentToAlpha(99), 0.001f)
    }
}
