package com.aynthor.tvsender.net

import com.aynthor.core.HttpHead
import java.io.InputStream

class HttpRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String>,
) {
    val isWebSocketUpgrade: Boolean
        get() = headers["upgrade"].equals("websocket", ignoreCase = true) && headers.containsKey("sec-websocket-key")

    companion object {
        fun read(input: InputStream): HttpRequest {
            return parse(HttpHead.read(input))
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
            return HttpRequest(requestLine[0], target.substringBefore('?'), headers)
        }
    }
}
