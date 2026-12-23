package com.netav.safelauncher

import com.netav.safelauncher.util.VoiceAction
import com.netav.safelauncher.util.VoiceCommandRouter
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandRouterTest {
    @Test
    fun parsesThaiAndEnglishDrivingCommands() {
        assertEquals(VoiceAction.OPEN_MAPS, VoiceCommandRouter.parse("เปิดแผนที่หน่อย"))
        assertEquals(VoiceAction.OPEN_BATTERY, VoiceCommandRouter.parse("เช็คแบต 112 เซลล์"))
        assertEquals(VoiceAction.OPEN_EFFICIENCY, VoiceCommandRouter.parse("ดูค่าไฟวันนี้"))
        assertEquals(VoiceAction.OPEN_GPS_CHECK, VoiceCommandRouter.parse("เช็ค gps"))
        assertEquals(VoiceAction.OPEN_DIM, VoiceCommandRouter.parse("หรี่แสงลงหน่อย"))
        assertEquals(VoiceAction.MEDIA_NEXT, VoiceCommandRouter.parse("เพลงถัดไป"))
        assertEquals(VoiceAction.MEDIA_PLAY_PAUSE, VoiceCommandRouter.parse("เล่นเพลง"))
        assertEquals(VoiceAction.OPEN_SPORT_REGEN, VoiceCommandRouter.parse("sport mode"))
        assertEquals(VoiceAction.OPEN_YOUTUBE, VoiceCommandRouter.parse("เปิดยูทูปหน่อย"))
        assertEquals(VoiceAction.OPEN_BROWSER, VoiceCommandRouter.parse("เปิดเบราว์เซอร์"))
        assertEquals(VoiceAction.OPEN_BROWSER, VoiceCommandRouter.parse("เปิดเบรฟ"))
        assertEquals(VoiceAction.OPEN_BROWSER, VoiceCommandRouter.parse("open kiwi"))
        assertEquals(VoiceAction.OPEN_MAINTENANCE, VoiceCommandRouter.parse("เช็คระยะสลับยาง"))
        assertEquals(VoiceAction.OPEN_CHARGER, VoiceCommandRouter.parse("หาตู้ชาร์จหน่อย"))
        assertEquals(VoiceAction.OPEN_CHARGER, VoiceCommandRouter.parse("เปิด pugev"))
        assertEquals(VoiceAction.OPEN_LINE, VoiceCommandRouter.parse("เปิดไลน์"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandRouter.parse("วันนี้อากาศดีไหม"))
    }
}
