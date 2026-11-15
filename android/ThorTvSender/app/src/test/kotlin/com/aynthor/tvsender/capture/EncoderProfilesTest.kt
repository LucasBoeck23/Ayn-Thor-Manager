package com.aynthor.tvsender.capture

import android.media.MediaCodecInfo.CodecProfileLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EncoderProfilesTest {
    @Test
    fun constantsMatchTheAndroidProfileValues() {
        assertEquals(CodecProfileLevel.AVCProfileBaseline, EncoderProfiles.AVC_BASELINE)
        assertEquals(CodecProfileLevel.AVCProfileMain, EncoderProfiles.AVC_MAIN)
        assertEquals(CodecProfileLevel.AVCProfileHigh, EncoderProfiles.AVC_HIGH)
    }

    @Test
    fun prefersHighWhenTheEncoderSupportsIt() {
        val supported = listOf(EncoderProfiles.AVC_BASELINE, EncoderProfiles.AVC_MAIN, EncoderProfiles.AVC_HIGH)

        assertEquals(EncoderProfiles.AVC_HIGH, EncoderProfiles.pick(supported))
    }

    @Test
    fun fallsBackToMainAndThenToBaseline() {
        assertEquals(EncoderProfiles.AVC_MAIN, EncoderProfiles.pick(listOf(EncoderProfiles.AVC_BASELINE, EncoderProfiles.AVC_MAIN)))
        assertEquals(EncoderProfiles.AVC_BASELINE, EncoderProfiles.pick(listOf(EncoderProfiles.AVC_BASELINE)))
        assertEquals(EncoderProfiles.AVC_BASELINE, EncoderProfiles.pick(emptyList()))
    }

    @Test
    fun levelConstantsMatchTheAndroidValues() {
        assertEquals(CodecProfileLevel.AVCLevel31, EncoderProfiles.AVC_LEVEL_31)
        assertEquals(CodecProfileLevel.AVCLevel32, EncoderProfiles.AVC_LEVEL_32)
        assertEquals(CodecProfileLevel.AVCLevel4, EncoderProfiles.AVC_LEVEL_4)
        assertEquals(CodecProfileLevel.AVCLevel42, EncoderProfiles.AVC_LEVEL_42)
        assertEquals(CodecProfileLevel.AVCLevel5, EncoderProfiles.AVC_LEVEL_5)
        assertEquals(CodecProfileLevel.AVCLevel51, EncoderProfiles.AVC_LEVEL_51)
    }

    @Test
    fun picksTheSmallestLevelThatFitsSizeAndFrameRate() {
        assertEquals(EncoderProfiles.AVC_LEVEL_32, EncoderProfiles.levelFor(1280, 720, 60))
        assertEquals(EncoderProfiles.AVC_LEVEL_31, EncoderProfiles.levelFor(1280, 720, 30))
        assertEquals(EncoderProfiles.AVC_LEVEL_4, EncoderProfiles.levelFor(1920, 1080, 30))
        assertEquals(EncoderProfiles.AVC_LEVEL_42, EncoderProfiles.levelFor(1920, 1080, 60))
    }

    @Test
    fun noLevelIsForcedWhenNothingInTheTableFits() {
        assertNull(EncoderProfiles.levelFor(7680, 4320, 60))
    }
}
