package dev.mianocopilot.hermesbridge

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.concurrent.Semaphore

internal class BridgeHttpServer(
    private val context: Context, token: String, private val stopSession: () -> Unit
) : NanoHTTPD("127.0.0.1", 8767) {
    private val auth = "Bearer $token".toByteArray(Charsets.UTF_8)
    private val observers = Semaphore(2)
    private val actions = Semaphore(1)

    override fun serve(session: IHTTPSession): Response {
        val supplied = (session.headers["authorization"] ?: "").toByteArray(Charsets.UTF_8)
        if (!MessageDigest.isEqual(auth, supplied)) return err(Response.Status.UNAUTHORIZED, "unauthorized")
        return try {
            when {
                session.method == Method.GET -> get(session)
                session.method == Method.POST -> post(session)
                else -> err(Response.Status.METHOD_NOT_ALLOWED, "method_not_allowed")
            }
        } catch (_: Exception) { err(Response.Status.BAD_REQUEST, "bad_request") }
    }

    private fun get(s: IHTTPSession): Response {
        if (s.uri == "/v1/health") return json(JSONObject().put("ok", true).put("api_version", "1")
            .put("service", "hermes-s23-live").put("live", LiveState.active()))
        if (s.uri == "/v1/device") return json(JSONObject().put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL).put("device", Build.DEVICE).put("android_release", Build.VERSION.RELEASE)
            .put("sdk_int", Build.VERSION.SDK_INT))
        if (s.uri == "/v1/battery") {
            val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            return json(JSONObject().put("level_percent", if (level in 0..100) level else JSONObject.NULL)
                .put("is_charging", (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
                .put("temperature_c", battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it >= 0 }?.div(10.0) ?: JSONObject.NULL))
        }
        if (s.uri == "/v1/live/status") return json(LiveState.status())
        val id = s.parms["session"] ?: return err(Response.Status.BAD_REQUEST, "session_required")
        if (!LiveState.renew(id)) return err(Response.Status.CONFLICT, "session_closed")
        return when (s.uri) {
            "/v1/live/observe" -> {
                if (!observers.tryAcquire()) return err(Response.Status.SERVICE_UNAVAILABLE, "observer_busy")
                try {
                    val after = s.parms["after"]?.toLongOrNull() ?: -1
                    val timeout = s.parms["timeout_ms"]?.toLongOrNull() ?: 0
                    json(LiveState.observe(id, after, timeout))
                } finally { observers.release() }
            }
            "/v1/live/frame" -> {
                val seq = s.parms["frame_id"]?.toLongOrNull() ?: -1
                val frame = LiveState.frame(id, seq) ?: return err(Response.Status.CONFLICT, "frame_stale")
                newFixedLengthResponse(Response.Status.OK, "image/jpeg",
                    ByteArrayInputStream(frame.jpeg), frame.jpeg.size.toLong()).apply {
                    addHeader("Cache-Control", "no-store")
                    addHeader("X-Frame-Id", frame.id.toString())
                }
            }
            else -> err(Response.Status.NOT_FOUND, "not_found")
        }
    }

    private fun post(s: IHTTPSession): Response {
        if (s.uri !in setOf("/v1/live/action", "/v1/live/stop"))
            return err(Response.Status.NOT_FOUND, "not_found")
        val n = s.headers["content-length"]?.toIntOrNull() ?: 0
        if (n !in 2..8192 || s.headers["transfer-encoding"] != null)
            return err(Response.Status.BAD_REQUEST, "invalid_body")
        val bytes = ByteArray(n)
        var offset = 0
        while (offset < n) {
            val read = s.inputStream.read(bytes, offset, n - offset)
            if (read <= 0) return err(Response.Status.BAD_REQUEST, "short_body")
            offset += read
        }
        val obj = JSONObject(String(bytes, Charsets.UTF_8))
        if (!LiveState.renew(obj.optString("session"))) return err(Response.Status.CONFLICT, "session_closed")
        if (s.uri == "/v1/live/stop") {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ stopSession() }, 100)
            return json(JSONObject().put("ok", true).put("stopping", true))
        }
        if (!actions.tryAcquire()) return err(Response.Status.SERVICE_UNAVAILABLE, "action_busy")
        try {
            val a11y = LiveAccessibilityService.instance
                ?: return err(Response.Status.SERVICE_UNAVAILABLE, "accessibility_unavailable")
            return json(a11y.requestAction(obj))
        } finally { actions.release() }
    }

    private fun json(body: JSONObject, status: Response.IStatus = Response.Status.OK): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString()).apply {
            addHeader("Cache-Control", "no-store")
        }

    private fun err(status: Response.IStatus, code: String) = json(JSONObject().put("ok", false).put("error", code), status)
}
