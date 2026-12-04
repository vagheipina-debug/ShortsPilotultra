package com.shortspilot.util

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object DebugLogger {

    private const val LOG_FILE_NAME = "shortspilot_debug.log"
    private const val MAX_LINES = 400

    private val lock = Any()
    private val formatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
        .withZone(ZoneId.of("Asia/Kolkata"))

    @Volatile
    private var logFile: File? = null

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (logFile != null) return
            val file = File(context.applicationContext.filesDir, LOG_FILE_NAME)
            logFile = file
            if (file.exists()) {
                val existing = runCatching { file.readLines().takeLast(MAX_LINES) }.getOrDefault(emptyList())
                _logs.value = existing
            }
        }
    }

    fun log(tag: String, message: String) {
        val timestamp = formatter.format(Instant.now())
        val sanitized = message.replace('\n', ' ').trim()
        val entry = "[$timestamp IST] [$tag] $sanitized"

        synchronized(lock) {
            val updated = (_logs.value + entry).takeLast(MAX_LINES)
            _logs.value = updated
            logFile?.let { file ->
                runCatching {
                    file.writeText(updated.joinToString("\n"))
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            _logs.value = emptyList()
            logFile?.let { file ->
                runCatching { file.writeText("") }
            }
        }
    }

    fun getAllAsText(): String = _logs.value.joinToString("\n")
}
