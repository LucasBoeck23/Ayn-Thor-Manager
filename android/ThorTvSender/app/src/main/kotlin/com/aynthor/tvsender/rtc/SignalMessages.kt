package com.aynthor.tvsender.rtc

object SignalMessages {
    const val TYPE_OFFER = "offer"
    const val TYPE_ANSWER = "answer"
    const val TYPE_BYE = "bye"
    const val TYPE_CANDIDATE = "candidate"
    const val TYPE_UNAVAILABLE = "unavailable"

    private const val TYPE_PREFIX = "{\"type\":"

    class Signal(val type: String, val sdp: String?)

    fun isSignal(text: String): Boolean = text.trimStart().startsWith(TYPE_PREFIX)

    fun offer(sdp: String): String = "{\"type\":\"$TYPE_OFFER\",\"sdp\":${quote(sdp)}}"

    fun bye(): String = "{\"type\":\"$TYPE_BYE\"}"

    fun candidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int): String {
        val mid = sdpMid?.let(::quote) ?: "null"
        return "{\"type\":\"$TYPE_CANDIDATE\",\"candidate\":${quote(candidate)},\"sdpMid\":$mid,\"sdpMLineIndex\":$sdpMLineIndex}"
    }

    fun unavailable(reason: String): String = "{\"type\":\"$TYPE_UNAVAILABLE\",\"reason\":${quote(reason)}}"

    fun parse(text: String): Signal? {
        val type = stringField(text, "type") ?: return null
        return Signal(type, stringField(text, "sdp"))
    }

    fun quote(value: String): String = buildString(value.length + 16) {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char < ' ') append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }

    fun stringField(json: String, name: String): String? {
        val key = "\"$name\""
        var searchFrom = 0
        while (true) {
            val keyIndex = json.indexOf(key, searchFrom)
            if (keyIndex < 0) return null
            var cursor = skipSpaces(json, keyIndex + key.length)
            if (cursor >= json.length || json[cursor] != ':') {
                searchFrom = keyIndex + key.length
                continue
            }
            cursor = skipSpaces(json, cursor + 1)
            if (cursor >= json.length || json[cursor] != '"') return null
            return readString(json, cursor + 1)
        }
    }

    private fun skipSpaces(text: String, from: Int): Int {
        var cursor = from
        while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        return cursor
    }

    private fun readString(json: String, start: Int): String? {
        val out = StringBuilder()
        var cursor = start
        while (cursor < json.length) {
            val char = json[cursor]
            when {
                char == '"' -> return out.toString()
                char == '\\' -> {
                    if (cursor + 1 >= json.length) return null
                    when (val escaped = json[cursor + 1]) {
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        '/', '"', '\\' -> out.append(escaped)
                        'u' -> {
                            if (cursor + 6 > json.length) return null
                            val code = json.substring(cursor + 2, cursor + 6).toIntOrNull(16) ?: return null
                            out.append(code.toChar())
                            cursor += 4
                        }
                        else -> return null
                    }
                    cursor += 2
                }
                else -> {
                    out.append(char)
                    cursor++
                }
            }
        }
        return null
    }
}
