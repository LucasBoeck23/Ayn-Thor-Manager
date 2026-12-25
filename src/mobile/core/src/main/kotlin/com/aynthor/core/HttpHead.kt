package com.aynthor.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

object HttpHead {
    private const val MAX_BYTES = 16 * 1024
    private val TERMINATOR = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)

    fun read(input: InputStream): String {
        val buffer = ByteArrayOutputStream()
        var matched = 0
        while (matched < TERMINATOR.size) {
            require(buffer.size() < MAX_BYTES) { "cabecalho grande demais" }
            val value = input.read()
            if (value < 0) throw EOFException("conexao encerrada")
            buffer.write(value)
            matched = if (value.toByte() == TERMINATOR[matched]) matched + 1 else if (value.toByte() == TERMINATOR[0]) 1 else 0
        }
        return buffer.toByteArray().toString(Charsets.ISO_8859_1)
    }
}
