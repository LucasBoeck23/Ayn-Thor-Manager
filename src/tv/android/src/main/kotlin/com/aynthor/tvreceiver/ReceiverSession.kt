package com.aynthor.tvreceiver

import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.view.Surface
import com.aynthor.core.LinkReport
import com.aynthor.core.PauseMeter
import com.aynthor.core.StreamClient
import com.aynthor.core.StreamEndpoint
import com.aynthor.core.StreamEvent
import java.io.IOException
import kotlin.concurrent.thread

class ReceiverSession(
    private val surface: Surface,
    private val locator: ThorLocator,
    private val screen: Screen,
    private val measureLink: (Long) -> LinkReport,
) {
    interface Screen {
        fun showStatus(text: String)
        fun showVideo(width: Int, height: Int)
    }

    private val lock = Any()

    @Volatile
    private var running = true

    private var client: StreamClient? = null

    @Volatile
    private var playbackError: String? = null

    private val worker = thread(name = "receiver", isDaemon = true) { connectUntilStopped() }

    fun stop() {
        synchronized(lock) {
            running = false
            client?.close()
        }
        worker.interrupt()
        worker.join(JOIN_MILLIS)
    }

    private fun connectUntilStopped() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        try {
            while (running) {
                val candidates = locator.candidates()
                if (candidates.isEmpty()) screen.showStatus("Conecte a TV no hotspot do Thor")
                candidates.forEach(::receiveFrom)
                Thread.sleep(RETRY_MILLIS)
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun receiveFrom(address: ThorAddress) {
        val connection = try {
            Connection(address)
        } catch (_: IOException) {
            return
        }
        synchronized(lock) {
            if (!running) return connection.client.close()
            client = connection.client
        }
        val failure = playbackError?.let { "\n\nO video falhou: $it" }.orEmpty()
        screen.showStatus("Procurando o Thor em ${address.host}...$failure")
        connection.run()
    }

    private inner class Connection(address: ThorAddress) : StreamClient.Listener, Playback.Listener {
        val client = StreamClient(address.host, StreamEndpoint.PORT, this, address.network.socketFactory)
        private val playback = Playback(surface, this)
        private val pauses = PauseMeter()

        fun run() {
            try {
                client.run()
            } catch (_: Exception) {
            } finally {
                client.close()
                playback.release()
            }
        }

        override fun onOpen() = screen.showStatus("Thor encontrado. Aprove a captura de tela no Thor.")

        override fun onEvent(event: StreamEvent) {
            if (event is StreamEvent.AudioChunk) pauses.arrived(SystemClock.elapsedRealtime())
            try {
                playback.handle(event)
            } catch (error: IOException) {
                throw error
            } catch (error: Exception) {
                onFailure(error)
            }
        }

        override fun report(): String =
            "app android tv | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} | ${playback.describe()}\n" +
                measureLink(pauses.takeLongest()).encode()

        override fun onVideoSize(width: Int, height: Int) = screen.showVideo(width, height)

        override fun onKeyFrameNeeded() = client.requestKeyFrame()

        override fun onFailure(error: Exception) {
            playbackError = error.message ?: error.javaClass.simpleName
            client.close()
        }
    }

    companion object {
        private const val RETRY_MILLIS = 1_000L
        private const val JOIN_MILLIS = 3_000L
    }
}
