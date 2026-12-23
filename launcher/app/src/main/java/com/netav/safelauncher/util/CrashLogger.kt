package com.netav.safelauncher.util

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLogger {
    private const val LOG_FILE_NAME = "safe_launcher_logs.txt"
    private const val MAX_LOG_BYTES = 256 * 1024

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                append(appContext, "FATAL", "Thread=${thread.name}\n$sw")
            } catch (_: Exception) {
                // Never crash while logging a crash
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun info(context: Context, message: String) {
        append(context.applicationContext, "INFO", message)
    }

    /** Log AI/MCP conversation events (auto-masks keys/tokens, keeps short preview). */
    fun ai(context: Context, message: String) {
        append(context.applicationContext, "AI/MCP", sanitizeSecrets(message))
    }

    fun warn(context: Context, message: String, error: Throwable? = null) {
        val extra = error?.let { " | ${it.javaClass.simpleName}: ${it.message}" } ?: ""
        append(context.applicationContext, "WARN", sanitizeSecrets("$message$extra"))
    }

    fun readLogs(context: Context, filter: String = "ALL", maxLines: Int = 200): String {
        return try {
            val file = logFile(context.applicationContext)
            if (!file.exists()) return "ยังไม่มีบันทึก log"
            val lines = file.readLines()
            val filtered = when (filter) {
                "AI/MCP" -> lines.filter { it.contains("[AI/MCP]") || it.contains("MCP Hub") || it.contains("Voice API") }
                "ERR" -> lines.filter { it.contains("[WARN]") || it.contains("[FATAL]") || it.contains("fail", ignoreCase = true) || it.contains("error", ignoreCase = true) }
                else -> lines
            }
            if (filtered.isEmpty()) {
                "ไม่พบรายการ log ในหมวด $filter"
            } else {
                val tail = filtered.takeLast(maxLines).asReversed()
                "แสดง ${tail.size}/${filtered.size} บรรทัด (ใหม่สุดอยู่บน · ${(file.length() / 1024)} KB)\n────────────────\n" +
                    tail.joinToString("\n")
            }
        } catch (e: Exception) {
            "อ่าน log ไม่ได้: ${e.message}"
        }
    }

    private fun sanitizeSecrets(input: String): String {
        return input
            .replace(Regex("Bearer\\s+[A-Za-z0-9._\\-]+"), "Bearer ***")
            .replace(Regex("sk-[A-Za-z0-9._\\-]{8,}"), "sk-***")
            .replace(Regex("AIza[A-Za-z0-9._\\-]{10,}"), "AIza***")
    }

    fun clear(context: Context) {
        try {
            val file = logFile(context.applicationContext)
            if (file.exists()) file.writeText("")
        } catch (_: Exception) {
        }
    }

    private fun logFile(context: Context): File = File(context.filesDir, LOG_FILE_NAME)

    @Synchronized
    private fun append(context: Context, level: String, message: String) {
        try {
            val file = logFile(context)
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                val tail = file.readText().takeLast(MAX_LOG_BYTES / 2)
                file.writeText("--- rotated ---\n$tail")
            }
            val ts = dateFormat.format(Date())
            file.appendText("[$ts][$level] $message\n")
        } catch (_: Exception) {
            // Silent fail to avoid crashing head unit UI
        }
    }
}
