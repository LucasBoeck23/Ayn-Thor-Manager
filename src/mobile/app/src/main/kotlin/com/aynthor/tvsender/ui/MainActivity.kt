package com.aynthor.tvsender.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aynthor.tvsender.net.NetworkAddresses
import com.aynthor.tvsender.remote.HotspotCredentials
import com.aynthor.tvsender.remote.HotspotSettings
import com.aynthor.tvsender.remote.SystemHotspot
import com.aynthor.tvsender.service.MirrorService
import com.aynthor.tvsender.state.MirrorSnapshot
import com.aynthor.tvsender.state.MirrorState

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var addressView: TextView
    private lateinit var warningView: TextView
    private lateinit var wifiButton: Button
    private lateinit var playOnTvButton: Button
    private lateinit var captureButton: Button
    private lateinit var stopButton: Button
    private lateinit var hotspotButton: Button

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

    private fun playOnTv() {
        when {
            !SystemHotspot.isAllowed(this) -> askToControlHotspot()
            HotspotSettings(this).load() == null -> editHotspot { playOnTv() }
            else -> MirrorService.playOnTv(this)
        }
    }

    private fun askToControlHotspot() {
        AlertDialog.Builder(this)
            .setTitle("Permitir ligar o hotspot")
            .setMessage("Na proxima tela, permita que o app altere as configuracoes do sistema. Depois toque em Jogar na TV de novo.")
            .setPositiveButton("Abrir") { _, _ ->
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun editHotspot(onSaved: () -> Unit) {
        val settings = HotspotSettings(this)
        val current = settings.load()
        val name = EditText(this).apply {
            hint = "Nome da rede"
            setText(current?.ssid)
        }
        val password = EditText(this).apply {
            hint = "Senha"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(current?.passphrase)
        }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(name)
            addView(password)
        }
        AlertDialog.Builder(this)
            .setTitle("Rede do hotspot do Thor")
            .setMessage("Use o mesmo nome e senha das configuracoes de hotspot do Android.")
            .setView(fields)
            .setPositiveButton("Salvar") { _, _ ->
                val typed = HotspotCredentials(name.text.toString(), password.text.toString())
                if (typed.ssid.isNotBlank() && typed.passphrase.length >= HotspotSettings.MIN_PASSPHRASE_CHARS) {
                    settings.save(typed)
                    onSaved()
                } else {
                    Toast.makeText(this, "Preencha o nome e uma senha de 8 letras ou mais.", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun render(snapshot: MirrorSnapshot) {
        statusView.text = describe(snapshot)
        addressView.text = describeAddresses()
        warningView.text = snapshot.wifiWarning ?: ""
        warningView.showWhen(snapshot.wifiWarning != null)
        wifiButton.showWhen(snapshot.wifiWarning != null)
        playOnTvButton.showWhen(snapshot.canPlayOnTv)
        captureButton.showWhen(snapshot.tvWaitingForStream)
        stopButton.showWhen(snapshot.canStop)
        hotspotButton.showWhen(snapshot.canEditHotspot)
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
        snapshot.tvSetup != null -> snapshot.tvSetup
        snapshot.listening -> "Aguardando a TV conectar"
        else -> "Parado"
    }

    private fun describeAddresses(): String {
        val addresses = NetworkAddresses.list()
        if (addresses.isEmpty()) return "Sem rede. Ligue o hotspot."
        return addresses.joinToString("\n") { "${it.ip}  (${it.interfaceName})" }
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
        warningView = label("", 16f, WARNING)
        wifiButton = button("Abrir o Wi-Fi do Thor") { startActivity(Intent(Settings.Panel.ACTION_WIFI)) }
        root.addView(warningView)
        root.addView(wifiButton)
        root.addView(statusView)
        root.addView(addressView)

        playOnTvButton = button("Jogar na TV") { playOnTv() }
        hotspotButton = button("Rede do hotspot") { editHotspot {} }
        captureButton = button("Transmitir agora") { requestCapture() }
        stopButton = button("Parar") { MirrorService.stop(this) }
        listOf(playOnTvButton, captureButton, stopButton, hotspotButton).forEach(root::addView)
        return ScrollView(this).apply {
            setBackgroundColor(BACKGROUND)
            addView(root)
        }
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

    private fun View.showWhen(shown: Boolean) {
        visibility = if (shown) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val EXTRA_AUTO_START = "auto_start"
        private const val REQUEST_CAPTURE = 1001
        private const val REQUEST_PERMISSIONS = 1002
        private val BACKGROUND = Color.parseColor("#1A1A2E")
        private val ACCENT = Color.parseColor("#00D4FF")
        private val SECONDARY = Color.parseColor("#78909C")
        private val WARNING = Color.parseColor("#FFB74D")
    }
}
