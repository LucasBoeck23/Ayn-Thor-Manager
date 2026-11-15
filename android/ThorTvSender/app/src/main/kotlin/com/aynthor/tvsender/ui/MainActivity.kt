package com.aynthor.tvsender.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.aynthor.tvsender.net.NetworkAddresses
import com.aynthor.tvsender.net.StreamServer
import com.aynthor.tvsender.service.MirrorService
import com.aynthor.tvsender.state.MirrorSnapshot
import com.aynthor.tvsender.state.MirrorState

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var addressView: TextView
    private lateinit var tvView: TextView
    private lateinit var warningView: TextView
    private lateinit var captureButton: Button
    private lateinit var stopButton: Button
    private lateinit var statsButton: Button

    private val state = MirrorState.shared
    private val listener = MirrorState.Listener { snapshot -> runOnUiThread { render(snapshot) } }
    private var promptedForCurrentTv = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildLayout())
        requestMissingPermissions()
        MirrorService.arm(this)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        state.addListener(listener)
    }

    override fun onStop() {
        state.removeListener(listener)
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE && resultCode == RESULT_OK && data != null) {
            MirrorService.startCapture(this, resultCode, data)
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_AUTO_START, false) == true) {
            requestCapture()
        }
    }

    private fun requestCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    private fun requestMissingPermissions() {
        val wanted = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
    }

    private fun render(snapshot: MirrorSnapshot) {
        statusView.text = describe(snapshot)
        addressView.text = describeAddresses()
        tvView.text = describeTv(snapshot)
        tvView.visibility = if (snapshot.tvReport == null) View.GONE else View.VISIBLE
        warningView.text = snapshot.wifiWarning ?: ""
        warningView.visibility = if (snapshot.wifiWarning == null) View.GONE else View.VISIBLE
        captureButton.isEnabled = snapshot.listening && !snapshot.capturing
        statsButton.isEnabled = snapshot.listening
        statsButton.text = if (snapshot.tvStatsVisible) HIDE_STATS_LABEL else SHOW_STATS_LABEL
        stopButton.isEnabled = snapshot.listening
        autoPromptWhenTvArrives(snapshot)
    }

    private fun autoPromptWhenTvArrives(snapshot: MirrorSnapshot) {
        if (snapshot.clients == 0 || snapshot.capturing) {
            promptedForCurrentTv = snapshot.capturing
            return
        }
        if (snapshot.tvWaitingForStream && !promptedForCurrentTv) {
            promptedForCurrentTv = true
            requestCapture()
        }
    }

    private fun describe(snapshot: MirrorSnapshot): String = when {
        snapshot.error != null -> snapshot.error
        snapshot.capturing -> "Transmitindo para ${snapshot.clients} TV(s)"
        snapshot.tvWaitingForStream -> "TV conectada. Aprove a captura de tela."
        snapshot.listening -> "Aguardando a TV conectar"
        else -> "Parado"
    }

    private fun describeTv(snapshot: MirrorSnapshot): String {
        val report = snapshot.tvReport ?: return ""
        val sender = snapshot.sender?.let { "\nThor: $it" } ?: ""
        return "TV: $report$sender"
    }

    private fun describeAddresses(): String {
        val addresses = NetworkAddresses.list()
        if (addresses.isEmpty()) return "Sem rede. Ligue o hotspot."
        return addresses.joinToString("\n") { "http://${it.ip}:${StreamServer.DEFAULT_PORT}  (${it.interfaceName})" }
    }

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
            setPadding(dp(24), dp(24), dp(24), dp(24))
            fitsSystemWindows = true
        }
        root.addView(label("Thor TV Sender", 24f, ACCENT))
        statusView = label("Parado", 18f, Color.WHITE)
        addressView = label("", 14f, SECONDARY)
        tvView = label("", 14f, Color.WHITE)
        warningView = label("", 16f, WARNING)
        root.addView(warningView)
        root.addView(statusView)
        root.addView(addressView)
        root.addView(tvView)

        captureButton = button("Transmitir agora") { requestCapture() }
        statsButton = button(SHOW_STATS_LABEL) { MirrorService.toggleTvStats(this) }
        stopButton = button("Parar") { MirrorService.stop(this) }
        listOf(captureButton, statsButton, stopButton).forEach(root::addView)
        return root
    }

    private fun label(text: String, size: Float, color: Int) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        minimumHeight = dp(56)
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val EXTRA_AUTO_START = "auto_start"
        private const val SHOW_STATS_LABEL = "Mostrar dados na TV"
        private const val HIDE_STATS_LABEL = "Esconder dados da TV"
        private const val REQUEST_CAPTURE = 1001
        private const val REQUEST_PERMISSIONS = 1002
        private val BACKGROUND = Color.parseColor("#1A1A2E")
        private val ACCENT = Color.parseColor("#00D4FF")
        private val SECONDARY = Color.parseColor("#78909C")
        private val WARNING = Color.parseColor("#FFB74D")
    }
}
