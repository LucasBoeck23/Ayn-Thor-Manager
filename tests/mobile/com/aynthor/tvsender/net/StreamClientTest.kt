package com.aynthor.tvsender.net

import com.aynthor.core.StreamClient
import com.aynthor.core.StreamEvent
import com.aynthor.core.StreamMessage
import java.io.IOException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamClientTest {
    private val keyFrameRequests = AtomicInteger()
    private val reports = LinkedBlockingQueue<String>()
    private val events = LinkedBlockingQueue<StreamEvent>()
    private val opened = CompletableFuture<Unit>()
    private val clients = mutableListOf<StreamClient>()

    private val server = StreamServer(
        0,
        object : StreamServer.Listener {
            override fun onClientsChanged(count: Int) = Unit

            override fun onKeyFrameRequested() {
                keyFrameRequests.incrementAndGet()
            }

            override fun onViewerReport(report: ViewerReport) {
                reports.add(report.summary)
            }
        },
        keyFrameCooldownMillis = 0,
    ).apply { start() }

    @After
    fun shutDown() {
        clients.forEach { it.close() }
        server.stop()
    }

    private fun connect(port: Int = server.boundPort, silenceTimeoutMillis: Int = 1_000): CompletableFuture<Unit> {
        val listener = object : StreamClient.Listener {
            override fun onOpen() {
                opened.complete(Unit)
            }

            override fun onEvent(event: StreamEvent) {
                events.add(event)
            }

            override fun report(): String = "app android tv | teste"
        }
        val client = StreamClient("127.0.0.1", port, listener, heartbeatMillis = 100, silenceTimeoutMillis = silenceTimeoutMillis)
        clients.add(client)
        val finished = CompletableFuture<Unit>()
        thread(isDaemon = true) {
            runCatching { client.run() }.fold(finished::complete, finished::completeExceptionally)
        }
        return finished
    }

    private inline fun <reified T : StreamEvent> next(): T = events.poll(3, TimeUnit.SECONDS) as T

    @Test
    fun receivesTheWholeStreamFromTheRealThorServer() {
        server.publishAudioConfig(StreamMessage.audioConfig(0, 48_000, 2))
        server.publishConfig(StreamMessage.config(0, 1920, 1080, byteArrayOf(0, 0, 0, 1, 0x67)))
        connect()
        assertEquals(48_000, next<StreamEvent.AudioConfig>().sampleRate)
        assertEquals(1920, next<StreamEvent.VideoConfig>().width)

        server.publishFrame(StreamMessage.frame(true, 10, ByteArray(3 * 1024 * 1024)), true)
        server.publishAudio(StreamMessage.audio(20, ByteArray(3840)))

        assertEquals(3 * 1024 * 1024, next<StreamEvent.VideoFrame>().payload.remaining())
        assertEquals(3840, next<StreamEvent.AudioChunk>().pcm.remaining())
    }

    @Test
    fun reportsAndKeyFrameRequestsReachTheThor() {
        connect()
        opened.get(3, TimeUnit.SECONDS)
        assertEquals("app android tv | teste", reports.poll(3, TimeUnit.SECONDS))
        val before = keyFrameRequests.get()

        clients.single().requestKeyFrame()

        val deadline = System.currentTimeMillis() + 3_000
        while (keyFrameRequests.get() == before && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(before + 1, keyFrameRequests.get())
    }

    @Test
    fun staysConnectedWhileTheThorWaitsForTheCaptureApproval() {
        val finished = connect(silenceTimeoutMillis = 400)
        opened.get(3, TimeUnit.SECONDS)

        Thread.sleep(1_200)

        assertFalse(finished.isDone)
        assertEquals(1, server.clientCount)
    }

    @Test
    fun aSilentPeerIsAbandoned() {
        ServerSocket(0).use { mute ->
            val finished = connect(mute.localPort, silenceTimeoutMillis = 200)

            val error = assertThrows(ExecutionException::class.java) { finished.get(3, TimeUnit.SECONDS) }

            assertTrue(error.cause is SocketTimeoutException)
        }
    }

    @Test
    fun closingEndsTheConnection() {
        val finished = connect()
        opened.get(3, TimeUnit.SECONDS)

        clients.single().close()

        val error = assertThrows(ExecutionException::class.java) { finished.get(3, TimeUnit.SECONDS) }
        assertTrue(error.cause is IOException)
    }
}
