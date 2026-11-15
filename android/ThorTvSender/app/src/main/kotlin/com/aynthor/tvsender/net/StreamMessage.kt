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

    fun audio(ptsMicros: Long, pcm: ByteArray): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES + pcm.size)
            .put(TYPE_AUDIO)
            .putLong(ptsMicros)
            .put(pcm)
            .array()

    fun audioConfig(ptsMicros: Long, sampleRate: Int, channels: Int): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES + 6)
            .put(TYPE_AUDIO_CONFIG)
            .putLong(ptsMicros)
            .putInt(sampleRate)
            .put(channels.toByte())
            .put(AUDIO_FORMAT_PCM_S16LE.toByte())
            .array()

    fun isVideoFrame(message: ByteArray): Boolean =
        message.isNotEmpty() && (message[0] == TYPE_KEY || message[0] == TYPE_DELTA)

    fun frame(isKeyFrame: Boolean, ptsMicros: Long, payload: ByteArray): ByteArray {
        val type = if (isKeyFrame) TYPE_KEY else TYPE_DELTA
        return ByteBuffer.allocate(HEADER_BYTES + payload.size)
            .put(type)
            .putLong(ptsMicros)
            .put(payload)
            .array()
    }

    fun config(ptsMicros: Long, width: Int, height: Int, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES + CONFIG_HEADER_BYTES + payload.size)
            .put(TYPE_CONFIG)
            .putLong(ptsMicros)
            .putShort(width.toShort())
            .putShort(height.toShort())
            .put(payload)
            .array()

    fun ptsMicros(message: ByteArray): Long = ByteBuffer.wrap(message, 1, Long.SIZE_BYTES).long

    fun isKeyFrame(message: ByteArray): Boolean = message.isNotEmpty() && message[0] == TYPE_KEY

    fun isConfig(message: ByteArray): Boolean = message.isNotEmpty() && message[0] == TYPE_CONFIG
}
