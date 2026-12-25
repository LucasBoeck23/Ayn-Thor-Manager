package com.aynthor.core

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

    fun parse(message: ByteArray): StreamEvent? {
        if (message.size < HEADER_BYTES) return null
        val body = ByteBuffer.wrap(message)
        val type = body.get()
        val ptsMicros = body.getLong()
        return when (type) {
            TYPE_KEY, TYPE_DELTA -> StreamEvent.VideoFrame(type == TYPE_KEY, ptsMicros, body)
            TYPE_AUDIO -> StreamEvent.AudioChunk(body)
            TYPE_CONFIG -> parseVideoConfig(body)
            TYPE_AUDIO_CONFIG -> parseAudioConfig(body)
            else -> null
        }
    }

    private fun parseVideoConfig(body: ByteBuffer): StreamEvent? {
        if (body.remaining() < CONFIG_HEADER_BYTES) return null
        val width = body.getShort().toInt() and 0xFFFF
        val height = body.getShort().toInt() and 0xFFFF
        return StreamEvent.VideoConfig(width, height, ByteArray(body.remaining()).also { body.get(it) })
    }

    private fun parseAudioConfig(body: ByteBuffer): StreamEvent? {
        if (body.remaining() < AUDIO_CONFIG_BYTES) return null
        val config = StreamEvent.AudioConfig(body.getInt(), body.get().toInt())
        val usable = body.get().toInt() == AUDIO_FORMAT_PCM_S16LE && config.sampleRate > 0 && config.channels in 1..2
        return config.takeIf { usable }
    }
}
