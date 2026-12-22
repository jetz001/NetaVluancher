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
}
