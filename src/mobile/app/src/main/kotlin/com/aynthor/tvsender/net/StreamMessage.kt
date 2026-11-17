package com.aynthor.tvsender.net

import java.nio.ByteBuffer

object StreamMessage {
    const val TYPE_CONFIG: Byte = 0
    const val TYPE_KEY: Byte = 1
    const val TYPE_DELTA: Byte = 2
    const val TYPE_AUDIO: Byte = 3
    const val TYPE_AUDIO_CONFIG: Byte = 4
    const val HEADER_BYTES = 9
    const val CONFIG_HEADER_BYTES = 4
    const val AUDIO_FORMAT_PCM_S16LE = 1
    private const val AUDIO_CONFIG_BYTES = 6

    fun audio(ptsMicros: Long, pcm: ByteArray): ByteArray =
        header(TYPE_AUDIO, ptsMicros, pcm.size).put(pcm).array()

    fun audioConfig(ptsMicros: Long, sampleRate: Int, channels: Int): ByteArray =
        header(TYPE_AUDIO_CONFIG, ptsMicros, AUDIO_CONFIG_BYTES)
            .putInt(sampleRate)
            .put(channels.toByte())
            .put(AUDIO_FORMAT_PCM_S16LE.toByte())
            .array()

    fun isVideoFrame(message: ByteArray): Boolean =
        message.isNotEmpty() && (message[0] == TYPE_KEY || message[0] == TYPE_DELTA)

    fun frame(isKeyFrame: Boolean, ptsMicros: Long, payload: ByteArray): ByteArray =
        header(if (isKeyFrame) TYPE_KEY else TYPE_DELTA, ptsMicros, payload.size).put(payload).array()

    fun config(ptsMicros: Long, width: Int, height: Int, payload: ByteArray): ByteArray =
        header(TYPE_CONFIG, ptsMicros, CONFIG_HEADER_BYTES + payload.size)
            .putShort(width.toShort())
            .putShort(height.toShort())
            .put(payload)
            .array()

    private fun header(type: Byte, ptsMicros: Long, bodyBytes: Int): ByteBuffer =
        ByteBuffer.allocate(HEADER_BYTES + bodyBytes).put(type).putLong(ptsMicros)

    fun ptsMicros(message: ByteArray): Long = ByteBuffer.wrap(message, 1, Long.SIZE_BYTES).long

    fun isKeyFrame(message: ByteArray): Boolean = message.isNotEmpty() && message[0] == TYPE_KEY

    fun isConfig(message: ByteArray): Boolean = message.isNotEmpty() && message[0] == TYPE_CONFIG
}
