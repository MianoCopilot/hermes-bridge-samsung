package dev.mianocopilot.hermesbridge

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.SecureRandom

internal object BridgeToken {
    fun get(context: Context): String {
        val prefs = context.getSharedPreferences("bridge", Context.MODE_PRIVATE)
        val old = prefs.getString("token", null)
        if (old != null && old.matches(Regex("[A-Za-z0-9_-]{43}"))) return old
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            .also { prefs.edit().putString("token", it).apply() }
    }
}

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var tokenView: TextView
    private val requestCapture = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(32, 48, 32, 48)
        }
        fun label(value: String, size: Float) = TextView(this).apply {
            text = value; textSize = size; setPadding(0, 12, 0, 12)
        }
        layout.addView(label("Hermes Bridge S23 Live", 24f))
        layout.addView(label("127.0.0.1:8767 · lokalna sesja do 10 minut", 15f))
        status = label("", 17f)
        layout.addView(status)
        fun button(value: String, action: () -> Unit) {
            layout.addView(Button(this).apply { text = value; setOnClickListener { action() } })
        }
        button("1. Włącz usługę dostępności") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        tokenView = label("Token ukryty", 13f).apply { setTextIsSelectable(true) }
        button("Pokaż / ukryj token lokalny") {
            tokenView.text = if (tokenView.text == "Token ukryty") BridgeToken.get(this) else "Token ukryty"
        }
        layout.addView(tokenView)
        button("2. Rozpocznij sesję Live") { begin() }
        button("Zatrzymaj sesję") {
            stopService(Intent(this, LiveCaptureService::class.java))
            status.text = "Zatrzymuję sesję"
        }
        layout.addView(label("Wybierz udostępnianie całego ekranu. Po starcie przejdź do aplikacji, którą chcesz obsłużyć. Ekran hasła, blokada lub koniec sesji wstrzymują dostęp. Zatrzymanie także w powiadomieniu systemowym.", 15f))
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    override fun onResume() {
        super.onResume()
        status.text = "Dostępność: " + (if (LiveAccessibilityService.instance != null) "włączona" else "wyłączona") +
            "\nSesja: " + (if (LiveState.active()) "aktywna" else "nieaktywna")
    }

    private fun begin() {
        if (LiveState.active()) { status.text = "Sesja już aktywna"; return }
        if (LiveAccessibilityService.instance == null) {
            status.text = "Najpierw włącz usługę dostępności"; return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
            status.text = "Po nadaniu uprawnienia naciśnij Rozpocznij ponownie"
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val intent = if (Build.VERSION.SDK_INT >= 34)
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else manager.createScreenCaptureIntent()
        startActivityForResult(intent, requestCapture)
    }

    @Deprecated("Activity result used for the platform capture dialog")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != requestCapture) return
        if (resultCode != RESULT_OK || data == null) { status.text = "Nie przyznano zgody"; return }
        startForegroundService(Intent(this, LiveCaptureService::class.java)
            .putExtra("result_code", resultCode).putExtra("projection", data))
        status.text = "Uruchamiam sesję. Sprawdź powiadomienie."
        tokenView.text = "Token ukryty"
    }
}
