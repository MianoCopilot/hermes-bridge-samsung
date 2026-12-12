package dev.mianocopilot.hermesbridge

import android.app.Activity
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.content.Intent
import android.content.IntentFilter
import android.util.Base64
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.security.SecureRandom

class MainActivity : Activity() {
    private var server: BridgeHttpServer? = null
    private lateinit var status: TextView
    private lateinit var token: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        token = loadOrCreateToken()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 48)
        }
        status = TextView(this).apply { textSize = 18f; text = "Bridge stopped" }
        val tokenView = TextView(this).apply {
            textSize = 13f
            text = "LOCAL TOKEN — KEEP PRIVATE\n$token"
            setTextIsSelectable(true)
            setPadding(0, 24, 0, 24)
        }
        layout.addView(TextView(this).apply {
            text = "HERMES BRIDGE SAMSUNG\nLocal Android companion"
            textSize = 21f
            gravity = Gravity.CENTER
        })
        layout.addView(status)
        layout.addView(tokenView)
        layout.addView(Button(this).apply {
            text = "Start local bridge"
            setOnClickListener { startBridge() }
        })
        layout.addView(Button(this).apply {
            text = "Stop bridge"
            setOnClickListener { stopBridge() }
        })
        setContentView(layout)
    }

    private fun startBridge() {
        try {
            if (server == null) {
                server = BridgeHttpServer(this, token).also {
                    it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
                }
            }
            status.text = "Running at http://127.0.0.1:8765"
        } catch (e: Exception) {
            server = null
            status.text = "Could not start: ${e.message}"
        }
    }

    private fun stopBridge() {
        server?.stop()
        server = null
        status.text = "Bridge stopped"
    }

    override fun onDestroy() {
        stopBridge()
        super.onDestroy()
    }

    private fun loadOrCreateToken(): String {
        val prefs = getSharedPreferences("bridge", Context.MODE_PRIVATE)
        prefs.getString("token", null)?.let { return it }
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val generated = Base64.encodeToString(
            bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        prefs.edit().putString("token", generated).apply()
        return generated
    }
}

private class BridgeHttpServer(
    private val context: Context,
    private val expectedToken: String
) : NanoHTTPD("127.0.0.1", 8765) {

    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.GET) {
            return response(Response.Status.METHOD_NOT_ALLOWED, "{\"error\":\"method_not_allowed\"}")
        }
        val supplied = session.headers["authorization"] ?: ""
        if (!constantTimeEquals(supplied, "Bearer $expectedToken")) {
            return response(Response.Status.UNAUTHORIZED, "{\"error\":\"unauthorized\"}")
        }
        val json = try {
            when (session.uri) {
                "/v1/health" -> JSONObject()
                    .put("ok", true)
                    .put("service", "hermes-bridge-samsung")
                    .put("api_version", "1")
                "/v1/device" -> JSONObject()
                    .put("manufacturer", Build.MANUFACTURER)
                    .put("model", Build.MODEL)
                    .put("device", Build.DEVICE)
                    .put("android_release", Build.VERSION.RELEASE)
                    .put("sdk_int", Build.VERSION.SDK_INT)
                "/v1/battery" -> batteryJson()
                else -> return response(Response.Status.NOT_FOUND, "{\"error\":\"not_found\"}")
            }
        } catch (_: Exception) {
            return response(Response.Status.INTERNAL_ERROR, "{\"error\":\"internal_error\"}")
        }
        return response(Response.Status.OK, json.toString())
    }

    private fun batteryJson(): JSONObject {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        return JSONObject()
            .put("level_percent", if (level in 0..100) level else JSONObject.NULL)
            .put("is_charging", plugged != 0)
            .put("temperature_c", if (temp >= 0) temp / 10.0 else JSONObject.NULL)
            .put("health", if (health >= 0) health else JSONObject.NULL)
    }

    private fun response(status: Response.IStatus, body: String): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", body)

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val aa = a.toByteArray(Charsets.UTF_8)
        val bb = b.toByteArray(Charsets.UTF_8)
        if (aa.size != bb.size) return false
        var diff = 0
        for (i in aa.indices) diff = diff or (aa[i].toInt() xor bb[i].toInt())
        return diff == 0
    }
}
