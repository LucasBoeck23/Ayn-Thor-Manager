package com.aynthor.core

class KeyFrameGate {
    private var waiting = true

    fun admits(isKeyFrame: Boolean): Boolean {
        if (isKeyFrame) waiting = false
        return !waiting
    }

    fun close() {
        waiting = true
    }
}
