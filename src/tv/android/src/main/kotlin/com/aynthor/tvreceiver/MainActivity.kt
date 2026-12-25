package com.aynthor.tvreceiver

import android.app.Activity
import android.graphics.Color
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.aynthor.core.LinkReport

class MainActivity : Activity(), SurfaceHolder.Callback, ReceiverSession.Screen {
    private lateinit var root: FrameLayout
    private lateinit var videoView: SurfaceView
    private lateinit var statusView: TextView
    private lateinit var wifiLock: WifiManager.WifiLock
    private var session: ReceiverSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) window.setPreferMinimalPostProcessing(true)
        wifiLock = createWifiLock()
        setContentView(buildLayout())
        videoView.holder.addCallback(this)
    }

    override fun onStart() {
        super.onStart()
        wifiLock.acquire()
    }

    override fun onStop() {
        wifiLock.release()
        super.onStop()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        session = ReceiverSession(holder.surface, ThorLocator(this), this, ::measureLink)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        session?.stop()
        session = null
    }

    override fun showStatus(text: String) = runOnUiThread {
        statusView.text = text
        statusView.visibility = View.VISIBLE
    }

    override fun showVideo(width: Int, height: Int) = runOnUiThread {
        statusView.visibility = View.GONE
        val scale = minOf(root.width.toFloat() / width, root.height.toFloat() / height)
        videoView.layoutParams = FrameLayout.LayoutParams((width * scale).toInt(), (height * scale).toInt(), Gravity.CENTER)
    }

    @Suppress("DEPRECATION")
    private fun measureLink(longestPauseMillis: Long): LinkReport {
        val wifi = applicationContext.getSystemService(WifiManager::class.java).connectionInfo
        return LinkReport(maxOf(wifi.frequency, 0), wifi.rssi, longestPauseMillis)
    }

    private fun createWifiLock(): WifiManager.WifiLock {
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        return applicationContext.getSystemService(WifiManager::class.java)
            .createWifiLock(mode, "ThorTv:stream")
            .apply { setReferenceCounted(false) }
    }

    private fun buildLayout(): View {
        videoView = SurfaceView(this)
        statusView = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = STATUS_TEXT_SP
            setTextColor(ACCENT)
            setBackgroundColor(BACKGROUND)
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(videoView, fullScreen())
            addView(statusView, fullScreen())
        }
        return root
    }

    private fun fullScreen() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT,
        Gravity.CENTER,
    )

    companion object {
        private const val STATUS_TEXT_SP = 28f
        private val BACKGROUND = Color.parseColor("#1A1A2E")
        private val ACCENT = Color.parseColor("#00D4FF")
    }
}
