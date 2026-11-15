package com.aynthor.tvsender.net

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

class HttpRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String>,
    val query: Map<String, String> = emptyMap(),
) {
    val isWebSocketUpgrade: Boolean
        get() = headers["upgrade"].equals("websocket", ignoreCase = true) && headers.containsKey("sec-websocket-key")

    companion object {
        private const val MAX_HEAD_BYTES = 16 * 1024
        private val HEAD_TERMINATOR = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())

        fun read(input: InputStream): HttpRequest {
            val head = readHead(input).toString(Charsets.ISO_8859_1)
            return parse(head)
        }

        fun parse(head: String): HttpRequest {
            val lines = head.split("\r\n").filter { it.isNotEmpty() }
            require(lines.isNotEmpty()) { "requisicao vazia" }
            val requestLine = lines.first().split(' ')
            require(requestLine.size >= 2) { "linha de requisicao invalida" }
            val headers = lines.drop(1)
                .mapNotNull { line -> line.indexOf(':').takeIf { it > 0 }?.let { line.substring(0, it).trim().lowercase() to line.substring(it + 1).trim() } }
                .toMap()
            val target = requestLine[1]
            return HttpRequest(requestLine[0], target.substringBefore('?'), headers, parseQuery(target.substringAfter('?', "")))
        }

        fun parseQuery(query: String): Map<String, String> =
            query.split('&')
                .filter { it.isNotEmpty() }
                .mapNotNull { pair ->
                    val key = pair.substringBefore('=').trim()
                    if (key.isEmpty()) null else key to pair.substringAfter('=', "").trim()
                }
                .toMap()

        private fun readHead(input: InputStream): ByteArray {
            val buffer = ByteArrayOutputStream()
            var matched = 0
            while (matched < HEAD_TERMINATOR.size) {
                require(buffer.size() < MAX_HEAD_BYTES) { "cabecalho grande demais" }
                val value = input.read()
                if (value < 0) throw EOFException("conexao encerrada")
                buffer.write(value)
                matched = if (value.toByte() == HEAD_TERMINATOR[matched]) matched + 1 else if (value.toByte() == HEAD_TERMINATOR[0]) 1 else 0
            }
            return buffer.toByteArray()
        }
    }
}
