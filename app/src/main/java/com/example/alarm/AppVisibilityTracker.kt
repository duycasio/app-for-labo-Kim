package com.example.alarm

import android.content.Context
import android.os.PowerManager
import java.util.concurrent.atomic.AtomicBoolean

object AppVisibilityTracker {
    private val mainStarted = AtomicBoolean(false)

    fun onMainStarted() {
        mainStarted.set(true)
    }

    fun onMainStopped() {
        mainStarted.set(false)
    }

    fun isAppForeground(context: Context): Boolean {
        if (!mainStarted.get()) return false
        val pm = context.getSystemService(PowerManager::class.java)
        return pm?.isInteractive ?: true
    }
}
