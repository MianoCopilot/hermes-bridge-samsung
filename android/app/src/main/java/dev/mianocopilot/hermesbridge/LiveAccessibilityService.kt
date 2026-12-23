package dev.mianocopilot.hermesbridge

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class LiveAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: LiveAccessibilityService? = null
            private set
    }
    private val main = Handler(Looper.getMainLooper())
    private var lastScan = 0L
    private val refresh = Runnable { scan() }
    private val poll = object : Runnable {
        override fun run() {
            if (LiveState.active()) scan()
            main.postDelayed(this, 350)
        }
    }

    override fun onServiceConnected() {
        instance = this
        // Samsung One UI: keep the XML serviceInfo; reassigning it can break event delivery.
        main.removeCallbacks(poll)
        main.post(poll)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !LiveState.active()) return
        LiveState.event()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) LiveState.invalidateUi()
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, maxOf(0L, 150L - (LiveState.now() - lastScan)))
    }

    private fun unlocked(): Boolean {
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        return !keyguard.isKeyguardLocked && power.isInteractive
    }

    private fun scan(): Ui? {
        lastScan = LiveState.now()
        if (!LiveState.active() || !unlocked()) {
            LiveState.publishUi(null); return null
        }
        val root = rootInActiveWindow ?: run { LiveState.publishUi(null); return null }
        val result = try {
            if (!root.refresh()) null else read(root)
        } catch (_: RuntimeException) { null } finally { root.recycle() }
        LiveState.publishUi(result)
        return result
    }

    private fun read(root: AccessibilityNodeInfo): Ui {
        val pkg = root.packageName?.toString() ?: ""
        val nodes = JSONArray()
        var sensitive = pkg.isBlank() || pkg == packageName ||
            pkg == "com.android.systemui" || pkg.contains("permissioncontroller")
        var count = 0
        var incomplete = false
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (count >= 600 || depth > 32) { incomplete = true; return }
            count++
            if (node.isPassword) sensitive = true
            if (node.packageName?.toString() != pkg) return
            val label = if (node.isEditable || node.isPassword) "" else
                (node.text ?: node.contentDescription)?.toString()?.take(160).orEmpty()
            if (node.isVisibleToUser && (label.isNotEmpty() || node.isEditable || node.isScrollable || node.isClickable)) {
                val bounds = Rect().also { node.getBoundsInScreen(it) }
                nodes.put(JSONObject().put("text", label)
                    .put("class", node.className?.toString()?.take(100))
                    .put("clickable", node.isClickable).put("editable", node.isEditable)
                    .put("enabled", node.isEnabled).put("scrollable", node.isScrollable)
                    .put("checked", if (node.isCheckable) node.isChecked else JSONObject.NULL)
                    .put("bounds", JSONArray(listOf(bounds.left, bounds.top, bounds.right, bounds.bottom))))
            }
            for (i in 0 until node.childCount.coerceAtMost(600)) {
                if (count >= 600) { incomplete = true; break }
                val child = node.getChild(i) ?: continue
                try { visit(child, depth + 1) } finally { child.recycle() }
            }
        }
        visit(root, 0)
        // If a very large tree hides the end of traversal, do not claim it was inspected.
        sensitive = sensitive || incomplete
        return Ui(pkg, if (sensitive) JSONArray() else nodes,
            if (sensitive) "$pkg:restricted" else "$pkg:$nodes", sensitive)
    }

    internal fun requestAction(body: JSONObject): JSONObject {
        val task = FutureTask { perform(body) }
        main.post(task)
        return try { task.get(2, TimeUnit.SECONDS) }
        catch (_: Exception) {
            task.cancel(false)
            failure("action_outcome_unknown")
        }
    }

    private fun failure(reason: String) = JSONObject().put("ok", false).put("error", reason)

    private fun perform(body: JSONObject): JSONObject {
        val id = body.optString("session")
        val pkg = body.optString("package")
        val revision = body.optLong("ui_revision", -1)
        if (!unlocked() || !LiveState.actionAllowed(id, pkg, revision)) return failure("stale_or_restricted")
        val fresh = scan()
        if (fresh == null || fresh.pkg != pkg || fresh.sensitive || !LiveState.actionAllowed(id, pkg, revision))
            return failure("stale_or_restricted")
        val root = rootInActiveWindow ?: return failure("no_window")
        try {
            if (root.packageName?.toString() != pkg || !root.refresh()) return failure("stale_window")
            val kind = body.optString("action")
            val ok = when (kind) {
                "tap_text" -> tapText(root, body.optString("text"))
                "type_text" -> {
                    val text = body.optString("text")
                    val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    if (field == null) false else try {
                        field.packageName?.toString() == pkg && field.isEditable && field.isEnabled &&
                            !field.isPassword && text.length in 1..1000 &&
                            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,
                                Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
                    } finally { field.recycle() }
                }
                "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
                "swipe" -> swipe(body.optString("direction"))
                "open_app" -> {
                    val target = body.optString("target")
                    if (!target.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) ||
                        target == packageName || target.contains("permissioncontroller")) false
                    else try {
                        val intent = packageManager.getLaunchIntentForPackage(target)
                        if (intent == null) false else { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
                    } catch (_: RuntimeException) { false }
                }
                else -> return failure("unsupported_action")
            }
            LiveState.invalidateUi()
            main.removeCallbacks(refresh)
            main.postDelayed(refresh, 150)
            return if (ok) JSONObject().put("ok", true).put("accepted", true).put("confirmed", false)
                else failure("action_rejected")
        } finally { root.recycle() }
    }

    private fun tapText(root: AccessibilityNodeInfo, label: String): Boolean {
        if (label.length !in 1..160) return false
        val matches = mutableListOf<AccessibilityNodeInfo>()
        var count = 0
        val pkg = root.packageName?.toString()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (++count > 600 || depth > 32 || matches.size > 1 || node.packageName?.toString() != pkg) return
            if (node.isVisibleToUser && node.isEnabled && !node.isEditable &&
                !node.isPassword && (node.text?.toString() == label || node.contentDescription?.toString() == label)) {
                matches.add(AccessibilityNodeInfo.obtain(node))
            }
            for (i in 0 until node.childCount.coerceAtMost(600)) {
                if (count >= 600 || matches.size > 1) break
                val child = node.getChild(i) ?: continue
                try { visit(child, depth + 1) } finally { child.recycle() }
            }
        }
        try {
            visit(root, 0)
            if (matches.size != 1 || count >= 600) return false
            var node: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(matches.single())
            try {
                repeat(6) {
                    val n = node ?: return false
                    if (n.packageName?.toString() != pkg || !n.isVisibleToUser || !n.isEnabled) return false
                    if (n.isClickable) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    val parent = n.parent
                    n.recycle(); node = parent
                }
                return false
            } finally { node?.recycle() }
        } finally { matches.forEach { it.recycle() } }
    }

    private fun swipe(direction: String): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * .5f
        val y = dm.heightPixels * .5f
        val path = Path()
        when (direction) {
            "up" -> { path.moveTo(x, dm.heightPixels * .75f); path.lineTo(x, dm.heightPixels * .3f) }
            "down" -> { path.moveTo(x, dm.heightPixels * .3f); path.lineTo(x, dm.heightPixels * .75f) }
            "left" -> { path.moveTo(dm.widthPixels * .8f, y); path.lineTo(dm.widthPixels * .2f, y) }
            "right" -> { path.moveTo(dm.widthPixels * .2f, y); path.lineTo(dm.widthPixels * .8f, y) }
            else -> return false
        }
        return dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 240)).build(), null, null)
    }

    override fun onInterrupt() { LiveState.invalidateUi() }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        instance = null; LiveState.stop("accessibility_disconnected")
        super.onDestroy()
    }
}
