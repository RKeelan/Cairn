package com.rkeelan.cairn.core

import java.io.File
import kotlin.time.Instant

/**
 * The times the device lost its session without the user signing out, and why, kept in [file] so that they can be read long after logcat has
 * moved on. Only the last [keep] are kept.
 */
class SessionDropLog(private val file: File, private val keep: Int = KEEP) {
    @Synchronized
    fun record(time: Instant, reason: String) {
        val line = "$time ${reason.replace(Regex("\\s+"), " ").trim()}"
        file.parentFile?.mkdirs()
        file.writeText((read() + line).takeLast(keep).joinToString("\n", postfix = "\n"))
    }

    @Synchronized
    fun read(): List<String> = if (file.exists()) file.readLines().filter(String::isNotBlank) else emptyList()

    private companion object {
        const val KEEP = 20
    }
}
