package com.aynthor.tvsender.service

import android.content.Context
import android.provider.Settings

class LidBehavior(context: Context) {
    private val resolver = context.contentResolver
    private val saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun keepAwakeWhenClosed() {
        runCatching {
            val current = Settings.Global.getInt(resolver, SETTING, LID_SLEEP)
            if (current == LID_NONE || saved.contains(KEY_PREVIOUS)) return
            saved.edit().putInt(KEY_PREVIOUS, current).commit()
            Settings.Global.putInt(resolver, SETTING, LID_NONE)
        }
    }

    fun restore() {
        runCatching {
            val previous = saved.getInt(KEY_PREVIOUS, NOT_CHANGED)
            if (previous == NOT_CHANGED) return
            Settings.Global.putInt(resolver, SETTING, previous)
            saved.edit().remove(KEY_PREVIOUS).commit()
        }
    }

    companion object {
        const val SETTING = "lid_behavior"
        const val LID_NONE = 0
        const val LID_SLEEP = 1
        private const val PREFERENCES = "lid_behavior"
        private const val KEY_PREVIOUS = "previous"
        private const val NOT_CHANGED = -1
    }
}
