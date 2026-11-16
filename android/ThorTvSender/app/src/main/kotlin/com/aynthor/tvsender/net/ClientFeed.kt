package com.aynthor.tvsender.net

class ClientFeed(
    private val capacity: Int,
    private val maxBacklogMicros: Long = DEFAULT_MAX_BACKLOG_MICROS,
    val wantsAudio: Boolean = false,
    private val maxQueuedAudio: Int = DEFAULT_MAX_QUEUED_AUDIO,
) {
    enum class Offer { QUEUED, SKIPPED, DROPPED_BACKLOG, OVERFLOWED }

    private class Entry(val bytes: ByteArray, val framePtsMicros: Long?, val isAudio: Boolean = false)

    private val lock = Object()
    private val entries = ArrayDeque<Entry>()
    private var audioConfig: ByteArray? = null

    @Volatile
    var awaitingKeyFrame = true
        private set

    @Volatile
    private var closed = false

    val pending: Int get() = synchronized(lock) { entries.size }

    val backlogMicros: Long get() = synchronized(lock) { queuedSpanMicros() }

    fun offerConfig(message: ByteArray) {
        synchronized(lock) {
            entries.clear()
            audioConfig?.let { entries.addLast(Entry(it, null)) }
            entries.addLast(Entry(message, null))
            awaitingKeyFrame = true
            lock.notifyAll()
        }
    }

    fun offerAudioConfig(message: ByteArray) {
        if (!wantsAudio) return
        synchronized(lock) {
            audioConfig = message
            entries.addLast(Entry(message, null))
            lock.notifyAll()
        }
    }

    fun offerAudio(message: ByteArray): Boolean {
        if (!wantsAudio) return false
        synchronized(lock) {
            if (audioConfig == null) return false
            if (entries.count { it.isAudio } >= maxQueuedAudio) {
                entries.firstOrNull { it.isAudio }?.let(entries::remove)
            }
            entries.addLast(Entry(message, null, isAudio = true))
            lock.notifyAll()
            return true
        }
    }

    fun offerFrame(message: ByteArray, isKeyFrame: Boolean, ptsMicros: Long): Offer {
        synchronized(lock) {
            if (awaitingKeyFrame && !isKeyFrame) return Offer.SKIPPED
            val congested = entries.size - audioEntries() >= capacity || backlogIncluding(ptsMicros) > maxBacklogMicros
            if (congested) {
                dropQueuedFrames()
                if (!isKeyFrame) {
                    awaitingKeyFrame = true
                    return Offer.OVERFLOWED
                }
            }
            if (isKeyFrame) awaitingKeyFrame = false
            entries.addLast(Entry(message, ptsMicros))
            lock.notifyAll()
            return if (congested) Offer.DROPPED_BACKLOG else Offer.QUEUED
        }
    }

    fun take(): ByteArray? {
        synchronized(lock) {
            while (!closed && entries.isEmpty()) lock.wait(POLL_MILLIS)
            return if (closed) null else entries.removeFirst().bytes
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            lock.notifyAll()
        }
    }

    private fun audioEntries(): Int = entries.count { it.isAudio }

    private fun oldestFramePts(): Long? = entries.firstOrNull { it.framePtsMicros != null }?.framePtsMicros

    private fun newestFramePts(): Long? = entries.lastOrNull { it.framePtsMicros != null }?.framePtsMicros

    private fun queuedSpanMicros(): Long {
        val oldest = oldestFramePts() ?: return 0
        return (newestFramePts() ?: oldest) - oldest
    }

    private fun backlogIncluding(ptsMicros: Long): Long {
        val oldest = oldestFramePts() ?: return 0
        return ptsMicros - oldest
    }

    private fun dropQueuedFrames() {
        entries.removeAll { it.framePtsMicros != null }
    }

    companion object {
        const val DEFAULT_MAX_BACKLOG_MICROS = 400_000L
        const val DEFAULT_MAX_QUEUED_AUDIO = 10
        private const val POLL_MILLIS = 200L
    }
}
