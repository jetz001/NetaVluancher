package com.netav.safelauncher

import com.netav.safelauncher.obd.Elm327Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Elm327ParserTest {

    @Test
    fun readOnlyGuard_allowsSafeCommandsAndBlocksWrites() {
        assertTrue(Elm327Parser.isReadOnlyCommand("AT RV"))
        assertTrue(Elm327Parser.isReadOnlyCommand("AT E0"))
        assertTrue(Elm327Parser.isReadOnlyCommand("22 F1 90"))
        assertTrue(Elm327Parser.isReadOnlyCommand("01 0D"))

        // Must block dangerous write/clear/security services
        assertFalse(Elm327Parser.isReadOnlyCommand("2E F1 90 00"))
        assertFalse(Elm327Parser.isReadOnlyCommand("27 01"))
        assertFalse(Elm327Parser.isReadOnlyCommand("14 FF FF FF"))
        assertFalse(Elm327Parser.isReadOnlyCommand("11 01"))
        assertFalse(Elm327Parser.isReadOnlyCommand("AT X"))
    }

    @Test
    fun parseAtRvVoltage_extractsValidVoltages() {
        assertEquals(12.6, Elm327Parser.parseAtRvVoltage("12.6V\r\n>")!!, 0.001)
        assertEquals(14.12, Elm327Parser.parseAtRvVoltage(" 14.12 v ")!!, 0.001)
        assertNull(Elm327Parser.parseAtRvVoltage("NO DATA"))
        assertNull(Elm327Parser.parseAtRvVoltage("2.1V"))
    }

    @Test
    fun parseUdsMode22Bytes_returnsPayloadAfterDid() {
        val bytes = Elm327Parser.parseUdsMode22Bytes("62 F1 90 0C D4\r\n>")
        assertEquals(listOf(0x0C, 0xD4), bytes)
        assertTrue(Elm327Parser.parseUdsMode22Bytes("7F 22 31").isEmpty())
    }

    @Test
    fun netaVRealResponses_decodeAccurately() {
        assertTrue(Elm327Parser.isReadOnlyCommand("AT ST 19"))
        assertTrue(Elm327Parser.isReadOnlyCommand("AT SH 7E4"))
        assertEquals(44, Elm327Parser.parseHvSocPercent("7EA0462F0152C"))
        assertEquals(75, Elm327Parser.parseHvSocPercent("7EA0462F0154B"))
        assertEquals(180.2, Elm327Parser.parseRangeKm("7EA05620114070A")!!, 0.01)
        assertEquals(297.0, Elm327Parser.parseRangeKm("7EA056201140B9A")!!, 0.01)
        assertEquals(361.9, Elm327Parser.parseCandidatePackVoltage("7EA056201130E23")!!, 0.01)
        assertEquals(29, Elm327Parser.parseCandidateTempC("7EA046201061D"))
        assertEquals("2026-12-24 12:39:44", Elm327Parser.parseEcuClock("7EA100A62F02007EA0C 7EA21180C272C000000"))
        assertEquals("00.00.29", Elm327Parser.parseUdsAscii("7EA100B62F18030302E 7EA2130302E32390000"))
        assertEquals("S11-2108010BA", Elm327Parser.parseUdsAscii("7EA101062F187533131 7EA212D323130383031 7EA2230424100000000"))
    }
}
