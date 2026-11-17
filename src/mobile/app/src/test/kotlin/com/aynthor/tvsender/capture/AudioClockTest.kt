package com.aynthor.tvsender.capture

import com.aynthor.tvsender.net.StreamMessage
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioClockTest {
    private val frames = 960

    @Test
    fun timestampsAdvanceBySamplesAndIgnoreReadJitter() {
        val clock = AudioClock(48_000)

        assertEquals(980_000L, clock.ptsFor(1_000_000, frames))
        assertEquals(1_000_000L, clock.ptsFor(1_031_000, frames))
        assertEquals(1_020_000L, clock.ptsFor(1_035_000, frames))
    }

    @Test
    fun aLongStallStartsANewTimeline() {
        val clock = AudioClock(48_000)
        clock.ptsFor(1_000_000, frames)

        assertEquals(1_480_000L, clock.ptsFor(1_500_000, frames))
        assertEquals(1_500_000L, clock.ptsFor(1_521_000, frames))
    }

    @Test
    fun audioMessagesCarryTypeTimestampAndPcm() {
        val message = StreamMessage.audio(123_456, byteArrayOf(9, 8))

        assertEquals(StreamMessage.TYPE_AUDIO, message[0])
        assertEquals(123_456L, StreamMessage.ptsMicros(message))
        assertEquals(listOf<Byte>(9, 8), message.drop(StreamMessage.HEADER_BYTES))
        assertFalse(StreamMessage.isVideoFrame(message))
        assertTrue(StreamMessage.isVideoFrame(StreamMessage.frame(false, 0, byteArrayOf())))
    }

    @Test
    fun theAudioConfigDescribesRateChannelsAndFormat() {
        val message = StreamMessage.audioConfig(0, 48_000, 2)
        val body = ByteBuffer.wrap(message, StreamMessage.HEADER_BYTES, 6)

        assertEquals(StreamMessage.TYPE_AUDIO_CONFIG, message[0])
        assertEquals(48_000, body.int)
        assertEquals(2, body.get().toInt())
        assertEquals(StreamMessage.AUDIO_FORMAT_PCM_S16LE, body.get().toInt())
    }
}
