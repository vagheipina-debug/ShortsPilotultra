package com.shortspilot.util

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeChannel = Channel<List<String>>(Channel.CONFLATED)

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var writerStarted = false

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun init(context: Context) {
        val file = File(context.applicationContext.filesDir, LOG_FILE_NAME)
        val shouldLoad: Boolean
        synchronized(lock) {
            if (logFile != null) return
            logFile = file
            shouldLoad = !writerStarted
            writerStarted = true
        }
        if (shouldLoad) {
            ioScope.launch {
                if (file.exists()) {
                    val existing = runCatching { file.readLines().takeLast(MAX_LINES) }.getOrDefault(emptyList())
                    synchronized(lock) {
                        val merged = (existing + _logs.value).takeLast(MAX_LINES)
                        _logs.value = merged
                    }
                }
                for (snapshot in writeChannel) {
                    runCatching {
                        file.writeText(snapshot.joinToString("\n"))
                    }
                }
            }
        }
    }

    fun log(tag: String, message: String) {
        val timestamp = formatter.format(Instant.now())
        val sanitized = message.replace('\n', ' ').trim()
        val entry = "[$timestamp IST] [$tag] $sanitized"

        val updated = synchronized(lock) {
            val next = (_logs.value + entry).takeLast(MAX_LINES)
            _logs.value = next
            next
        }
        writeChannel.trySend(updated)
    }

    fun clear() {
        synchronized(lock) {
            _logs.value = emptyList()
        }
        writeChannel.trySend(emptyList())
    }

    fun getAllAsText(): String = _logs.value.joinToString("\n")
}
