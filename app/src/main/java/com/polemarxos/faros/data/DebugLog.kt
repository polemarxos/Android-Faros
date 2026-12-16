package com.polemarxos.faros.data

import android.content.Context
import android.os.Build
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter

/** What the app did (requests, location, results, errors), kept on the phone so the user can copy it. */
object DebugLog {
    private const val MAX = 500
    private val lines = ArrayDeque<String>()
    private var file: File? = null
    private var header = ""
    private val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss")

    @Synchronized
    fun init(context: Context, version: String) {
        if (file != null) return
        header = "Faros $version · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        file = File(context.filesDir, "debug.log").also { f ->
            runCatching { if (f.exists()) f.readLines().takeLast(MAX).forEach { lines.addLast(it) } }
        }
    }

    @Synchronized
    fun add(msg: String) {
        val line = fmt.format(Instant.now().atZone(ATHENS)) + "  " + msg.replace('\n', ' ').take(600)
        lines.addLast(line)
        while (lines.size > MAX) lines.removeFirst()
        runCatching { file?.writeText(lines.joinToString("\n")) }
    }

    fun error(where: String, e: Throwable) {
        val at = e.stackTrace.firstOrNull { it.className.startsWith("com.polemarxos") }?.let { " @${it.fileName}:${it.lineNumber}" } ?: ""
        add("✗ $where: ${e.javaClass.simpleName}: ${e.message ?: ""}$at" + (e.cause?.let { " ← ${it.javaClass.simpleName}: ${it.message}" } ?: ""))
    }

    @Synchronized
    // Newest first: when a long log is cut while being pasted, the latest lines are the ones that survive.
    fun text(): String = (listOf(header, "newest first", "-".repeat(20)) + lines.reversed()).joinToString("\n")

    @Synchronized
    fun clear() {
        lines.clear()
        runCatching { file?.delete() }
    }
}
