package com.aynthor.tvsender.state

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DiagnosticsLog(
    private val file: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    fun append(text: String) {
        synchronized(lock) {
            runCatching {
                file.parentFile?.mkdirs()
                if (file.length() > maxBytes) rotate()
                file.appendText("=== ${stamp()}\n${text.trimEnd()}\n\n")
            }
        }
    }

    private fun rotate() {
        val previous = File(file.path + ROTATED_SUFFIX)
        previous.delete()
        file.renameTo(previous)
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(clock()))

    companion object {
        const val FILE_NAME = "diag.log"
        const val DEFAULT_MAX_BYTES = 4L * 1024 * 1024
        private const val ROTATED_SUFFIX = ".1"
    }
}
