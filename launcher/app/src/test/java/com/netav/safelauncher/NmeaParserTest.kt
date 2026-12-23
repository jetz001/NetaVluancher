package com.netav.safelauncher

import com.netav.safelauncher.util.NmeaParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NmeaParserTest {

    @Test
    fun parsesValidRmcAndGgaSentences() {
        val rmc = NmeaParser.parseLine("\$GPRMC,083000.00,A,1345.3799,N,10030.1057,E,32.4,180.0,231226,,,A")
        assertNotNull(rmc)
        assertTrue(rmc!!.valid)
        assertEquals(13.7563, rmc.latitude!!, 0.001)
        assertEquals(100.5018, rmc.longitude!!, 0.001)
        assertEquals(60.0f, rmc.speedKmh!!, 0.2f)

        val gga = NmeaParser.parseLine("\$GNGGA,083000.00,1345.3799,N,10030.1057,E,1,12,0.9,10.0,M,0.0,M,,")
        assertNotNull(gga)
        assertTrue(gga!!.valid)
        assertEquals(12, gga.satellites)
        assertEquals(0.9f, gga.hdop!!, 0.01f)
    }

    @Test
    fun rejectsVoidOrBadChecksumLines() {
        val voidRmc = NmeaParser.parseLine("\$GPRMC,083000.00,V,,,,,0.0,0.0,231226,,,N")
        assertNotNull(voidRmc)
        assertFalse(voidRmc!!.valid)

        val badChecksum = NmeaParser.parseLine("\$GPRMC,083000.00,A,1345.3799,N,10030.1057,E,0.0,0.0,231226,,,A*00")
        assertNull(badChecksum)
    }
}
