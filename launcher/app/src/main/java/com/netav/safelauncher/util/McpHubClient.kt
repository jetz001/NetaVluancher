package com.netav.safelauncher.util

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Lightweight HTTPS JSON client for user-configured External MCP Hub / API endpoint.
 * Zero hardcoded keys or endpoints; all calls run on a background thread.
 */
object McpHubClient {

    private val executor = Executors.newSingleThreadExecutor()

    fun sendQuery(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String,
        wantTts: Boolean = true,
        onResult: (ok: Boolean, message: String, ttsBase64: String?) -> Unit
    ) {
        val urls = baseUrl.split(",", ";", "\n")
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .distinct()
        if (urls.isEmpty()) {
            onResult(false, "ยังไม่ได้ตั้งค่า Endpoint URL (LOG → ตั้งค่า API Key)", null)
            return
        }
        executor.execute {
            val errors = mutableListOf<String>()
            for ((index, cleanUrl) in urls.withIndex()) {
                var conn: HttpURLConnection? = null
                try {
                    val url = URL(cleanUrl)
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 6000
                        readTimeout = 12000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        if (apiKey.isNotBlank()) {
                            setRequestProperty("Authorization", "Bearer $apiKey")
                        }
                    }
                    val body = JSONObject().apply {
                        put("prompt", prompt)
                        if (model.isNotBlank()) put("model", model)
                        put("want_tts", wantTts)
                        put("source", "netav-launcher")
                        put("mode", "read_only")
                    }
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                        it.write(body.toString())
                        it.flush()
                    }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val raw = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
                    if (code in 200..299) {
                        var ttsB64: String? = null
                        val reply = try {
                            val obj = JSONObject(raw)
                            val provider = obj.optString("provider", "")
                            val text = obj.optString("reply", obj.optString("message", raw))
                            ttsB64 = obj.optString("tts_base64", "").ifBlank { null }
                            if (provider.isNotBlank() && index > 0) "[$provider · fallback #${index + 1}]\n$text" else text
                        } catch (_: Exception) {
                            raw
                        }
                        onResult(true, reply.take(500).ifBlank { "สำเร็จ (HTTP $code)" }, ttsB64)
                        return@execute
                    } else {
                        errors.add("$cleanUrl → HTTP $code")
                    }
                } catch (e: Exception) {
                    errors.add("$cleanUrl → ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    conn?.disconnect()
                }
            }
            onResult(false, "เชื่อมต่อ MCP Hub ไม่ได้ทุกปลายทาง:\n${errors.joinToString("\n").take(300)}", null)
        }
    }

    fun sendAudio(
        baseUrl: String,
        apiKey: String,
        model: String,
        audioFile: java.io.File,
        wantTts: Boolean = true,
        onResult: (ok: Boolean, message: String, ttsBase64: String?) -> Unit
    ) {
        val urls = baseUrl.split(",", ";", "\n")
            .map { it.trim().trimEnd('/') }
            .filter { it.startsWith("http") }
            .distinct()
        val canDirectGemini = EmbeddedVoiceAgent.looksLikeGeminiKey(apiKey)
        if (urls.isEmpty() && !canDirectGemini) {
            onResult(false, "ยังไม่ได้ตั้งค่า Endpoint URL หรือ Gemini API Key (กด SETTING → API Key)", null)
            return
        }
        executor.execute {
            val b64 = try {
                android.util.Base64.encodeToString(audioFile.readBytes(), android.util.Base64.NO_WRAP)
            } catch (e: Exception) {
                onResult(false, "อ่านไฟล์เสียงไม่ได้: ${e.message}", null)
                return@execute
            } finally {
                audioFile.delete()
            }
            // Standalone in-app mode: when no Hub URL is set, talk straight to Gemini over mobile internet
            if (urls.isEmpty() && canDirectGemini) {
                EmbeddedVoiceAgent.sendAudioBase64DirectGemini(apiKey, model, b64) { ok, msg ->
                    onResult(ok, msg, null)
                }
                return@execute
            }
            val errors = mutableListOf<String>()
            for ((index, base) in urls.withIndex()) {
                val targetUrl = if (base.endsWith("/voice")) base else "$base/voice"
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 2500
                        readTimeout = 25000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        if (apiKey.isNotBlank()) {
                            setRequestProperty("Authorization", "Bearer $apiKey")
                        }
                    }
                    val body = JSONObject().apply {
                        put("audio_base64", b64)
                        put("mime_type", "audio/mp4")
                        put("language", "th")
                        put("want_tts", wantTts)
                        if (model.isNotBlank()) put("model", model)
                        put("source", "netav-launcher")
                        put("mode", "read_only")
                    }
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                        it.write(body.toString())
                        it.flush()
                    }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val raw = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
                    if (code in 200..299) {
                        var ttsB64: String? = null
                        val reply = try {
                            val obj = JSONObject(raw)
                            val provider = obj.optString("provider", "")
                            val text = obj.optString("reply", obj.optString("message", raw))
                            ttsB64 = obj.optString("tts_base64", "").ifBlank { null }
                            if (provider.isNotBlank() && index > 0) "[$provider · fallback #${index + 1}]\n$text" else text
                        } catch (_: Exception) {
                            raw
                        }
                        onResult(true, reply.take(500).ifBlank { "สำเร็จ (HTTP $code)" }, ttsB64)
                        return@execute
                    } else {
                        errors.add("$targetUrl → HTTP $code")
                    }
                } catch (e: Exception) {
                    errors.add("$targetUrl → ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    conn?.disconnect()
                }
            }
            // Auto-fallback to embedded in-app Gemini agent when PC Hub is unreachable (e.g., on mobile hotspot)
            if (canDirectGemini) {
                EmbeddedVoiceAgent.sendAudioBase64DirectGemini(apiKey, model, b64) { ok, msg ->
                    onResult(ok, msg, null)
                }
                return@execute
            }
            onResult(false, "ส่งเสียงเข้า API/MCP Hub ไม่ได้:\n${errors.joinToString("\n").take(300)}", null)
        }
    }

    fun requestTts(
        baseUrl: String,
        apiKey: String,
        text: String,
        language: String = "th",
        onResult: (ttsBase64: String?) -> Unit
    ) {
        val base = baseUrl.split(",", ";", "\n")
            .map { it.trim().trimEnd('/') }
            .firstOrNull { it.startsWith("http") }
            ?: run {
                onResult(null)
                return
            }
        executor.execute {
            val targetUrl = if (base.endsWith("/tts")) base else "$base/tts"
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 10000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    if (apiKey.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $apiKey")
                    }
                }
                val body = JSONObject().apply {
                    put("text", text)
                    put("language", language)
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                    it.write(body.toString())
                    it.flush()
                }
                if (conn.responseCode in 200..299) {
                    val raw = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).readText()
                    val b64 = JSONObject(raw).optString("audio_base64", "").ifBlank { null }
                    onResult(b64)
                } else {
                    onResult(null)
                }
            } catch (_: Exception) {
                onResult(null)
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun checkHealth(
        baseUrl: String,
        apiKey: String,
        onResult: (ok: Boolean, latencyMs: Long, message: String) -> Unit
    ) {
        val base = baseUrl.split(",", ";", "\n")
            .map { it.trim().trimEnd('/') }
            .firstOrNull { it.startsWith("http") }
            ?: run {
                onResult(false, 0L, "ยังไม่ตั้งค่า Endpoint URL")
                return
            }
        val startMs = System.currentTimeMillis()
        executor.execute {
            val targetUrl = if (base.endsWith("/health")) base else "$base/health"
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 5000
                    if (apiKey.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $apiKey")
                    }
                }
                val code = conn.responseCode
                val elapsed = System.currentTimeMillis() - startMs
                if (code in 200..299) {
                    val raw = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).readText()
                    val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                    val devs = obj.optJSONArray("connected_devices")?.length() ?: 0
                    onResult(true, elapsed, "GOOD (${elapsed}ms · ADB=$devs)")
                } else {
                    onResult(false, elapsed, "HTTP $code (${elapsed}ms)")
                }
            } catch (e: Exception) {
                val elapsed = System.currentTimeMillis() - startMs
                onResult(false, elapsed, e.message ?: e.javaClass.simpleName)
            } finally {
                conn?.disconnect()
            }
        }
    }
}
