package com.netav.safelauncher

import com.netav.safelauncher.util.PinParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PinParserTest {

    @Test
    fun parsesDmsCoordinatesFromOrganicMaps() {
        val pin = PinParser.parseSharedText("My Condo\n13°45'22.79\"N 100°30'06.34\"E")
        assertNotNull(pin)
        assertEquals("My Condo", pin!!.name)
        assertEquals(13.756331, pin.latitude, 0.0001)
        assertEquals(100.501762, pin.longitude, 0.0001)
    }

    @Test
    fun parsesGeoUriWithLabel() {
        val pin = PinParser.parseSharedText("geo:13.756331,100.501762?q=13.756331,100.501762(Sample Place)")
        assertNotNull(pin)
        assertEquals("Sample Place", pin!!.name)
        assertEquals(13.756331, pin.latitude, 0.0001)
    }

    @Test
    fun rejectsPlainTextWithoutCoordinates() {
        assertNull(PinParser.parseSharedText("สวัสดีครับไม่มีพิกัด"))
    }
}
