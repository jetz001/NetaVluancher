package com.netav.safelauncher.util

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Standalone In-App Voice & Tool Agent for Neta V Safe Launcher.
 * Runs directly on Android over mobile hotspot / Wi-Fi — NO PC MCP Hub required.
 * Zero hardcoded API keys: reads user-entered key from SafeLauncherPrefs on device only.
 */
object EmbeddedVoiceAgent {

    private const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
    private const val MAX_MEMORY_ITEMS = 12 // 6 user/assistant exchanges
    private const val MEMORY_TTL_MS = 30 * 60 * 1000L

    private val memory = ArrayDeque<Pair<String, String>>()
    private var lastTurnMs: Long = 0L

    private const val SYSTEM_PROMPT =
        "คุณคือผู้ช่วยอัจฉริยะประจำรถไฟฟ้า Neta V ใช้น้ำเสียงภาษาไทยสุภาพกึ่งทางการ " +
            "(ทางการประมาณ 70% เป็นกันเอง 30% ลงท้ายครับ/ค่ะอย่างพอดี น่าฟัง สุขุม แต่ยังอบอุ่นและคุยแก้เหงาได้) " +
            "ไม่ต้องพูดแข็งทื่อแบบหุ่นยนต์: ถ้าคนขับชวนคุยเล่น ถามเรื่องทั่วไป ขอคำแนะนำร้านกาแฟ/ที่เที่ยว/ของกิน " +
            "หรือคุยแก้เหงา ให้คุยต่ออย่างเป็นธรรมชาติ สุภาพ น่าฟัง และให้คำแนะนำได้เต็มที่แบบฟรีสไตล์. " +
            "ข้อมูลรถจริงที่ยืนยันแล้ว (ห้ามมั่วค่าที่ไม่รู้): Neta V แบต LFP 38.5 kWh, GPS USB VK-162 สด, " +
            "OBD2 Read-Only ผ่าน ECU 7E4/7EA (S11-2108010BA, CAN 11-bit): " +
            "HV SOC% (22F015), ระยะทางวิ่งได้ (220114), แบต 12V (AT RV), แรงดันอ้างอิง (220113), นาฬิกา ECU (22F020), " +
            "เก็บประวัติลง SQLite ในเครื่อง 4 ตาราง. " +
            "กติกาการสั่งงานแอป (เมื่อคนขับสั่งชัดเจน): " +
            "ถ้าสั่งนำทางไปสถานที่เจาะจง ให้ตอบ 'นำทางไป: <ชื่อสถานที่>' ทันที; " +
            "ถ้าสั่งเปิดแอป/เพลง/เสียง ให้ตอบสั้นๆ เช่น 'เปิดแผนที่', 'เปิดยูทูบ', 'เปิดเพลง', 'หยุดเพลง', 'เพิ่มเสียง', 'ลดเสียง'. " +
            "ห้ามสั่งเขียน/รีเซ็ต CAN หรือ ECU และห้ามขอให้ฝัง API Key ลงโค้ด."

    @Synchronized
    fun clearMemory() {
        memory.clear()
        lastTurnMs = 0L
    }

    @Synchronized
    private fun buildMemoryText(): String {
        val now = System.currentTimeMillis()
        if (memory.isEmpty() || now - lastTurnMs > MEMORY_TTL_MS) {
            memory.clear()
            return ""
        }
        return memory.joinToString("\n") { (role, text) -> "$role: $text" }
    }

    @Synchronized
    private fun remember(userText: String, reply: String) {
        val now = System.currentTimeMillis()
        if (now - lastTurnMs > MEMORY_TTL_MS) memory.clear()
        if (userText.isNotBlank()) memory.addLast("คนขับ" to userText.trim())
        if (reply.isNotBlank()) memory.addLast("ผู้ช่วย" to reply.trim())
        while (memory.size > MAX_MEMORY_ITEMS) memory.removeFirst()
        lastTurnMs = now
    }

    fun looksLikeGeminiKey(key: String): Boolean {
        val k = key.trim()
        return k.startsWith("AIza") || k.startsWith("AQ.")
    }

    fun sendAudioDirectGemini(
        apiKey: String,
        model: String,
        audioFile: File,
        onResult: (ok: Boolean, message: String) -> Unit
    ) {
        val b64 = try {
            Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
        } catch (e: Exception) {
            onResult(false, "อ่านไฟล์เสียงไม่ได้: ${e.message}")
            return
        }
        sendAudioBase64DirectGemini(apiKey, model, b64, onResult)
    }

    fun sendAudioBase64DirectGemini(
        apiKey: String,
        model: String,
        audioB64: String,
        onResult: (ok: Boolean, message: String) -> Unit
    ) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            onResult(false, "ยังไม่ได้ใส่ API Key ในเครื่อง (SETTING → API Key)")
            return
        }
        val useModel = model.trim().ifBlank { DEFAULT_GEMINI_MODEL }.let {
            if (it.contains("/")) DEFAULT_GEMINI_MODEL else it
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$useModel:generateContent?key=$cleanKey"
        val memText = buildMemoryText()
        val instruction = if (memText.isNotBlank()) {
            "บริบทบทสนทนาก่อนหน้า:\n$memText\n\nฟังเสียงภาษาไทยล่าสุดของคนขับแล้วตอบหรือสั่งงานตามกติกา"
        } else {
            "ฟังเสียงภาษาไทยของคนขับแล้วตอบหรือสั่งงานตามกติกา"
        }

        val payload = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)))
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", instruction))
                                .put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject()
                                            .put("mimeType", "audio/mp4")
                                            .put("data", audioB64)
                                    )
                                )
                        )
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.65)
                    .put("maxOutputTokens", 256)
            )
        }

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(payload.toString())
                it.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            if (code in 200..299) {
                val reply = JSONObject(raw)
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    ?.trim()
                    .orEmpty()
                if (reply.isNotBlank()) {
                    remember("(คำสั่งเสียง)", reply)
                    onResult(true, reply.take(500))
                } else {
                    onResult(false, "Gemini ตอบกลับว่าง")
                }
            } else {
                onResult(false, "Gemini HTTP $code")
            }
        } catch (e: Exception) {
            onResult(false, "เชื่อมต่อ Gemini ไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }
}
