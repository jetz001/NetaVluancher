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
        onResult: (ok: Boolean, message: String) -> Unit
    ) {
        val cleanUrl = baseUrl.trim()
        if (cleanUrl.isEmpty() || !cleanUrl.startsWith("http")) {
            onResult(false, "ยังไม่ได้ตั้งค่า Endpoint URL (LOG → ตั้งค่า API Key)")
            return
        }
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(cleanUrl)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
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
                    val reply = try {
                        val obj = JSONObject(raw)
                        obj.optString("reply", obj.optString("message", raw))
                    } catch (_: Exception) {
                        raw
                    }
                    onResult(true, reply.take(500).ifBlank { "สำเร็จ (HTTP $code)" })
                } else {
                    onResult(false, "Hub ตอบกลับ HTTP $code: ${raw.take(200)}")
                }
            } catch (e: Exception) {
                onResult(false, "เชื่อมต่อ MCP Hub ไม่ได้: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                conn?.disconnect()
            }
        }
    }
}
