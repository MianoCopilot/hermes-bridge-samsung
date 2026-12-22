package dev.mianocopilot.hermesbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

class LiveCaptureService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val stopping = AtomicBoolean(false)
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var http: BridgeHttpServer? = null
    private var lastEncode = 0L
    private var lastSample = 0L
    private var lastUi = -1L
    private var previous: IntArray? = null
    private var width = 0
    private var height = 0
    private var sourceRatio = 0.0
    private var registered = false
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { end("screen_off") }
    }
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() { end("projection_stopped") }
        override fun onCapturedContentResize(w: Int, h: Int) {
            // Geometry must remain consistent with the granted full display.
            if (w <= 0 || h <= 0 || abs(w.toDouble() / h - sourceRatio) > .05) end("display_geometry_changed")
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!LiveState.active() || LiveAccessibilityService.instance == null) end("session_expired_or_disconnected")
            else main.postDelayed(this, 250)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { end("user_stopped"); return START_NOT_STICKY }
        if (thread != null) return START_NOT_STICKY
        try { startNotification() } catch (_: RuntimeException) { end("foreground_permission_failed"); return START_NOT_STICKY }
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("projection", Intent::class.java)
            else intent?.getParcelableExtra<Intent>("projection")
        if (data == null || LiveAccessibilityService.instance == null) {
            end("consent_required"); return START_NOT_STICKY
        }
        try {
            getSystemService(Context.WINDOW_SERVICE).let { manager ->
                val wm = manager as WindowManager
                @Suppress("DEPRECATION")
                val bounds = if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds
                    else android.graphics.Rect().also { wm.defaultDisplay.getRectSize(it) }
                val w = bounds.width(); val h = bounds.height()
                require(w > 0 && h > 0)
                sourceRatio = w.toDouble() / h
                val scale = minOf(1.0, 1100.0 / maxOf(w, h))
                width = ((w * scale).roundToInt() / 2 * 2).coerceAtLeast(2)
                height = ((h * scale).roundToInt() / 2 * 2).coerceAtLeast(2)
            }
            val t = HandlerThread("S23LiveFrames").apply { start() }
            thread = t; worker = Handler(t.looper)
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = manager.getMediaProjection(intent?.getIntExtra("result_code", -1) ?: -1, data)
                ?: error("Projection unavailable")
            projection = p
            p.registerCallback(callback, worker!!)
            val ir = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader = ir
            ir.setOnImageAvailableListener({ capture(it) }, worker)
            display = p.createVirtualDisplay("S23Live", width, height, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, worker)
                ?: error("Virtual display unavailable")
            LiveState.begin()
            http = BridgeHttpServer(this, BridgeToken.get(this)) { end("agent_stopped") }.also {
                it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            }
            if (Build.VERSION.SDK_INT >= 33)
                registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
            else {
                @Suppress("DEPRECATION")
                registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
            }
            registered = true
            main.post(tick)
        } catch (_: Exception) { end("capture_start_failed") }
        return START_NOT_STICKY
    }

    private fun startNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel("s23-live", "Hermes Live", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, LiveCaptureService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, "s23-live").setContentTitle("Hermes Live — ekran udostępniony")
            .setContentText("Tylko lokalnie · naciśnij Zatrzymaj").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Zatrzymaj", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(23, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(23, n)
    }

    private fun sample(image: Image): IntArray {
        val plane = image.planes[0]; val buffer = plane.buffer
        val start = buffer.position()
        return IntArray(24 * 24) { i ->
            val x = ((i % 24) * (image.width - 1) / 23)
            val y = ((i / 24) * (image.height - 1) / 23)
            val off = start + y * plane.rowStride + x * plane.pixelStride
            (buffer.get(off).toInt() and 255) * 3 +
                (buffer.get(off + 1).toInt() and 255) * 6 + (buffer.get(off + 2).toInt() and 255)
        }
    }

    private fun capture(ir: ImageReader) {
        val image = try { ir.acquireLatestImage() } catch (_: RuntimeException) { null } ?: return
        try {
            val now = LiveState.now()
            if (stopping.get() || now - lastSample < 125) return
            lastSample = now
            val expected = LiveState.frameAllowed() ?: return
            val current = sample(image)
            val old = previous
            val changed = old == null || current.indices.count { abs(current[it] - old[it]) > 120 } > 7
            if (!changed && expected == lastUi && now - lastEncode < 900) return
            val plane = image.planes[0]
            val stride = plane.rowStride / plane.pixelStride
            if (plane.pixelStride != 4 || stride < image.width || stride > 2048) return
            val padded = Bitmap.createBitmap(stride, image.height, Bitmap.Config.ARGB_8888)
            try {
                // Buffer's last row is not guaranteed to include trailing row padding.
                val source = plane.buffer.duplicate()
                val needed = stride * image.height * 4
                if (source.remaining() < needed) {
                    val safe = java.nio.ByteBuffer.allocateDirect(needed)
                    safe.put(source); safe.rewind(); padded.copyPixelsFromBuffer(safe)
                } else padded.copyPixelsFromBuffer(source)
                val bmp = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                try {
                    val bytes = ByteArrayOutputStream()
                    if (bmp.compress(Bitmap.CompressFormat.JPEG, 72, bytes)) {
                        LiveState.publishFrame(bytes.toByteArray(), bmp.width, bmp.height, expected)
                        previous = current; lastEncode = now; lastUi = expected
                    }
                } finally { if (bmp !== padded) bmp.recycle() }
            } finally { padded.recycle() }
        } catch (_: RuntimeException) { /* Drop a bad frame; never return stale pixels as new. */ }
        finally { image.close() }
    }

    private fun end(reason: String) {
        if (!stopping.compareAndSet(false, true)) return
        LiveState.stop(reason)
        main.post { stopSelf() }
    }

    override fun onDestroy() {
        stopping.set(true)
        if (LiveState.active()) LiveState.stop("service_stopped")
        main.removeCallbacksAndMessages(null)
        if (registered) unregisterReceiver(screenOff)
        http?.stop(); http = null
        // Stop accepting images before releasing the display and projection.
        val w = worker
        if (w != null) {
            w.post {
                try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
                try { display?.release() } catch (_: Exception) {}
                try { reader?.close() } catch (_: Exception) {}
                try { projection?.unregisterCallback(callback); projection?.stop() } catch (_: Exception) {}
                thread?.quitSafely()
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
