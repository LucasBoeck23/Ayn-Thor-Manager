package com.aynthor.core

import java.nio.ByteBuffer

sealed interface StreamEvent {
    class VideoConfig(val width: Int, val height: Int, val parameterSets: ByteArray) : StreamEvent

    class VideoFrame(val isKeyFrame: Boolean, val ptsMicros: Long, val payload: ByteBuffer) : StreamEvent

    data class AudioConfig(val sampleRate: Int, val channels: Int) : StreamEvent

    class AudioChunk(val pcm: ByteBuffer) : StreamEvent
}
