package com.aynthor.tvreceiver

import android.view.Surface
import com.aynthor.core.KeyFrameGate
import com.aynthor.core.StreamEvent

class Playback(private val surface: Surface, private val listener: Listener) {
    interface Listener {
        fun onVideoSize(width: Int, height: Int)
        fun onKeyFrameNeeded()
        fun onFailure(error: Exception)
    }

    private val gate = KeyFrameGate()

    @Volatile
    private var video: VideoDecoder? = null

    @Volatile
    private var audio: PcmPlayer? = null

    @Volatile
    private var audioError: String? = null

    fun handle(event: StreamEvent) {
        when (event) {
            is StreamEvent.VideoConfig -> startVideo(event)
            is StreamEvent.VideoFrame -> showFrame(event)
            is StreamEvent.AudioConfig -> withAudioErrorsContained { startAudio(event) }
            is StreamEvent.AudioChunk -> withAudioErrorsContained { audio?.offer(event) }
        }
    }

    fun describe(): String {
        val decoder = video
        val videoText = decoder?.let {
            "${it.name}${if (it.isLowLatency) " baixa latencia" else ""} | exibidos ${it.renderedFrames} | pulados ${it.skippedFrames}"
        } ?: "sem video"
        val audioText = audioError ?: audio?.describe() ?: "sem audio"
        return "$videoText | $audioText"
    }

    fun release() {
        stopVideo()
        stopAudio()
    }

    private fun startVideo(config: StreamEvent.VideoConfig) {
        stopVideo()
        gate.close()
        listener.onVideoSize(config.width, config.height)
        video = VideoDecoder(config, surface, listener::onFailure)
    }

    private fun showFrame(frame: StreamEvent.VideoFrame) {
        val decoder = video ?: return
        if (!gate.admits(frame.isKeyFrame)) return
        if (!decoder.offer(frame)) {
            gate.close()
            listener.onKeyFrameNeeded()
        }
    }

    private fun startAudio(config: StreamEvent.AudioConfig) {
        stopAudio()
        audioError = null
        audio = PcmPlayer(config)
    }

    private fun withAudioErrorsContained(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            audioError = "audio falhou: ${error.message}"
            stopAudio()
        }
    }

    private fun stopVideo() {
        video?.release()
        video = null
    }

    private fun stopAudio() {
        audio?.release()
        audio = null
    }
}
