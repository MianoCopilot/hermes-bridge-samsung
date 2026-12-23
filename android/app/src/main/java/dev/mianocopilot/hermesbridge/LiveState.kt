package dev.mianocopilot.hermesbridge

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class Ui(val pkg: String, val nodes: JSONArray, val signature: String, val sensitive: Boolean)
internal data class Frame(val id: Long, val jpeg: ByteArray, val width: Int, val height: Int, val timestamp: Long)

/** A single bounded in-memory session. No history or screenshots are written to disk. */
internal object LiveState {
    private val guard = Object()
    private var sid = ""
    private var expires = 0L
    private var lease = 0L
    private var revision = 0L
    private var uiRevision = 0L
    private var frameSeq = 0L
    private var ui: Ui? = null
    private var uiTime = 0L
    private var frame: Frame? = null
    private var frameCount = 0L
    private var started = 0L
    private var events = 0L
    private var lastEvent = 0L
    private var error = "idle"

    fun now() = SystemClock.elapsedRealtime()
    fun begin(): String = synchronized(guard) {
        sid = UUID.randomUUID().toString()
        started = now(); expires = started + 600_000; lease = started + 60_000
        revision = 1; uiRevision = 0; frameSeq = 0; ui = null; uiTime = 0
        frame = null; frameCount = 0; events = 0; lastEvent = 0; error = ""
        guard.notifyAll(); sid
    }
    fun active(): Boolean = synchronized(guard) { valid() }
    private fun valid() = sid.isNotEmpty() && now() < expires && now() < lease
    fun renew(id: String): Boolean = synchronized(guard) {
        if (!valid() || id != sid) false else { lease = minOf(expires, now() + 60_000); true }
    }
    fun stop(reason: String): Unit = synchronized(guard) {
        sid = ""; error = reason; ui = null; frame = null; uiTime = 0
        revision++; guard.notifyAll()
    }
    fun event(): Unit = synchronized(guard) {
        if (valid()) { events++; lastEvent = now() }
    }
    fun invalidateUi(): Unit = synchronized(guard) {
        if (valid()) { ui = null; frame = null; uiTime = 0; uiRevision++; revision++; guard.notifyAll() }
    }
    fun publishUi(value: Ui?): Unit = synchronized(guard) {
        if (!valid()) return@synchronized
        uiTime = now()
        if (ui?.signature != value?.signature || ui?.sensitive != value?.sensitive) {
            uiRevision++; revision++; ui = value
            // A frame from the previous window cannot be attributed to the new UI.
            frame = null
            guard.notifyAll()
        } else ui = value
        if (value == null || value.sensitive) frame = null
    }
    fun frameAllowed(): Long? = synchronized(guard) {
        if (valid() && ui != null && ui?.sensitive == false && now() - uiTime < 900) uiRevision else null
    }
    fun publishFrame(encoded: ByteArray, width: Int, height: Int, expectedUi: Long): Unit = synchronized(guard) {
        if (!valid() || ui == null || ui?.sensitive != false || uiRevision != expectedUi ||
            now() - uiTime >= 900 || encoded.size > 768_000) return@synchronized
        frameSeq++; frameCount++; revision++
        frame = Frame(frameSeq, encoded, width, height, now())
        guard.notifyAll()
    }
    fun frame(id: String, seq: Long): Frame? = synchronized(guard) {
        if (!valid() || sid != id || ui?.sensitive != false || now() - uiTime >= 900) null
        else frame?.takeIf { it.id == seq && now() - it.timestamp < 1500 }
    }
    fun actionAllowed(id: String, pkg: String, expected: Long): Boolean = synchronized(guard) {
        valid() && id == sid && ui?.pkg == pkg && ui?.sensitive == false &&
            uiRevision == expected && now() - uiTime < 900
    }
    fun status(): JSONObject = synchronized(guard) { snapshot(false) }
    fun observe(id: String, after: Long, timeout: Long): JSONObject = synchronized(guard) {
        val until = now() + timeout.coerceIn(0, 4000)
        while (valid() && sid == id && revision <= after && now() < until) {
            val left = until - now()
            if (left > 0) guard.wait(left)
        }
        if (!valid() || sid != id) JSONObject().put("ok", false).put("error", "session_closed")
        else snapshot(true)
    }
    private fun snapshot(includeUi: Boolean): JSONObject {
        val alive = valid()
        val current = if (alive && now() - uiTime < 900) ui else null
        val picture = if (current?.sensitive == false) frame?.takeIf { now() - it.timestamp < 1500 } else null
        return JSONObject().put("ok", true).put("active", alive)
            .put("session", if (alive) sid else JSONObject.NULL)
            .put("remaining_ms", if (alive) (expires - now()).coerceAtLeast(0) else 0)
            .put("revision", revision).put("ui_revision", uiRevision)
            .put("package", current?.pkg ?: JSONObject.NULL)
            .put("sensitive", current?.sensitive ?: true)
            .put("ui_age_ms", if (uiTime != 0L) now() - uiTime else JSONObject.NULL)
            .put("frame_id", picture?.id ?: JSONObject.NULL)
            .put("frame_width", picture?.width ?: JSONObject.NULL)
            .put("frame_height", picture?.height ?: JSONObject.NULL)
            .put("frames_encoded", frameCount).put("accessibility_events", events)
            .put("last_event_age_ms", if (lastEvent != 0L) now() - lastEvent else JSONObject.NULL)
            .put("reason", if (alive) "" else error).apply {
                if (includeUi) put("nodes", if (current?.sensitive == false) current.nodes else JSONArray())
            }
    }
}
