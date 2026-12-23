package com.netav.safelauncher.util

enum class VoiceAction {
    OPEN_MAPS,
    OPEN_WIFI,
    OPEN_BATTERY,
    OPEN_EFFICIENCY,
    OPEN_GPS_CHECK,
    OPEN_DIM,
    OPEN_SPORT_REGEN,
    OPEN_ANDROID_AUTO,
    OPEN_CARPLAY,
    OPEN_STOCK_HOME,
    OPEN_YOUTUBE,
    OPEN_BROWSER,
    OPEN_MAINTENANCE,
    OPEN_CHARGER,
    OPEN_LINE,
    MEDIA_PLAY_PAUSE,
    MEDIA_NEXT,
    MEDIA_PREV,
    MUTE_AI_TTS,
    UNMUTE_AI_TTS,
    READ_LINE_MESSAGES,
    SHARE_LOCATION_LINE,
    UNKNOWN
}

object VoiceCommandRouter {
    fun parse(spokenText: String?): VoiceAction {
        val t = spokenText?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return VoiceAction.UNKNOWN
        return when {
            listOf("แผนที่", "นำทาง", "maps", "map").any { t.contains(it) } -> VoiceAction.OPEN_MAPS
            listOf("ไวไฟ", "เน็ต", "wifi", "hotspot").any { t.contains(it) } -> VoiceAction.OPEN_WIFI
            listOf("ยูทูป", "youtube", "ยูทูบ").any { t.contains(it) } -> VoiceAction.OPEN_YOUTUBE
            listOf("เบราว์เซอร์", "เบราเซอร์", "เบรฟ", "brave", "กีวี", "kiwi", "เว็บ", "chrome", "browser").any { t.contains(it) } -> VoiceAction.OPEN_BROWSER
            listOf("ดูแลรถ", "เช็คระยะ", "สลับยาง", "กรองแอร์", "maintenance").any { t.contains(it) } -> VoiceAction.OPEN_MAINTENANCE
            listOf("ตู้ชาร์จ", "สถานีชาร์จ", "หาตู้", "จุดชาร์จ", "pugev", "plugshare", "charger").any { t.contains(it) } -> VoiceAction.OPEN_CHARGER
            listOf("มีไลน์", "ไลน์เข้า", "เขาไลน์ว่าอะไร", "ข้อความไลน์", "อ่านไลน์").any { t.contains(it) } -> VoiceAction.READ_LINE_MESSAGES
            listOf("ส่งพิกัด", "ส่งตำแหน่ง", "แชร์ตำแหน่ง", "แชร์พิกัด", "บอกตำแหน่ง").any { t.contains(it) } -> VoiceAction.SHARE_LOCATION_LINE
            listOf("เปิดไลน์", "ไลน์", "line").any { t.contains(it) } -> VoiceAction.OPEN_LINE
            listOf("แบต", "เซลล์", "bcu", "soh", "battery").any { t.contains(it) } -> VoiceAction.OPEN_BATTERY
            listOf("ค่าไฟ", "สิ้นเปลือง", "กิโลวัตต์", "kwh", "efficiency").any { t.contains(it) } -> VoiceAction.OPEN_EFFICIENCY
            listOf("จีพีเอส", "gps", "พิกัด", "ดาวเทียม").any { t.contains(it) } -> VoiceAction.OPEN_GPS_CHECK
            listOf("หรี่แสง", "มืด", "ลดแสง", "dim").any { t.contains(it) } -> VoiceAction.OPEN_DIM
            listOf("สปอร์ต", "รีเจน", "sport", "regen").any { t.contains(it) } -> VoiceAction.OPEN_SPORT_REGEN
            listOf("android auto", "แอนดรอยด์ออโต้").any { t.contains(it) } -> VoiceAction.OPEN_ANDROID_AUTO
            listOf("carplay", "คาร์เพลย์").any { t.contains(it) } -> VoiceAction.OPEN_CARPLAY
            listOf("หน้าเดิม", "home", "โฮม").any { t.contains(it) } -> VoiceAction.OPEN_STOCK_HOME
            listOf("ถัดไป", "ข้ามเพลง", "next").any { t.contains(it) } -> VoiceAction.MEDIA_NEXT
            listOf("ก่อนหน้า", "ย้อนเพลง", "prev", "previous").any { t.contains(it) } -> VoiceAction.MEDIA_PREV
            listOf("ปิดเสียง ai", "ปิดเสียงเอไอ", "ไม่ต้องพูด", "เงียบ", "mute ai").any { t.contains(it) } -> VoiceAction.MUTE_AI_TTS
            listOf("เปิดเสียง ai", "เปิดเสียงเอไอ", "อ่านให้ฟัง", "พูดได้", "unmute ai").any { t.contains(it) } -> VoiceAction.UNMUTE_AI_TTS
            listOf("เล่น", "หยุด", "เพลง", "play", "pause").any { t.contains(it) } -> VoiceAction.MEDIA_PLAY_PAUSE
            else -> VoiceAction.UNKNOWN
        }
    }
}
