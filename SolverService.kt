package com.arrowy.solver

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.min

class SolverService : AccessibilityService() {
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var btn: Button? = null
    private var running = false
    private var gamePkg: String? = null
    private var prevCount = -1

    // Ek baar mein kitne arrows tap karne hain aur har tap ke beech kitna ruknaa hai
    private val batch = 8
    private val tapGapMs = 230L
    private val settleMs = 450L
    private var fails = 0
    private var noProg = 0

    override fun onServiceConnected() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val b = Button(this)
        b.text = "▶ START"
        b.setOnClickListener { if (running) stop("Tumne rok diya") else start() }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.y = 40
        wm.addView(b, lp)
        btn = b
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() { stop("Service ruki") }

    private fun toast(t: String) = ui.post { Toast.makeText(this, t, Toast.LENGTH_LONG).show() }

    private fun start() {
        gamePkg = rootInActiveWindow?.packageName?.toString()
        running = true
        prevCount = -1
        fails = 0
        noProg = 0
        Solver.unlock()
        btn?.text = "■ STOP"
        ui.postDelayed({ cycle() }, 700)
    }

    private fun stop(why: String) {
        running = false
        btn?.text = "▶ START"
        toast("Ruk gaya: $why")
    }

    private fun cycle() {
        if (!running) return
        val cur = rootInActiveWindow?.packageName?.toString()
        if (cur != null && gamePkg != null && cur != gamePkg) { stop("Game se bahar nikle (ad ya doosra app)"); return }
        worker.execute {
            val bmp = Capture.grab()
            if (bmp == null) {
                ui.post { stop("Screen capture ON nahi hai. Arrowy Solver app kholkar 'Screen capture shuru karo' dabao") }
            } else {
                process(bmp)
            }
        }
    }

    private fun retry(why: String) {
        fails++
        if (fails >= 4) { stop(why); return }
        ui.postDelayed({ cycle() }, 600)
    }

    private fun process(bmp: Bitmap) {
        val sc = min(1.0, 720.0 / bmp.width)
        val w = (bmp.width * sc).toInt()
        val h = (bmp.height * sc).toInt()
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val res = Solver.analyze(px, w, h)
        ui.post {
            if (!running) return@post
            if (res == null) { retry("Board nahi dikha (shayad ad ya dialog aaya)"); return@post }
            val total = res.arrows.size
            if (total == 0) { stop("Level khatam ho gaya"); return@post }
            if (res.arrows.any { it.bad }) { Solver.unlock(); retry("Arrows samajh nahi aaye (ad ho sakta hai)"); return@post }
            fails = 0
            if (prevCount in 0..total) {
                noProg++
                if (noProg >= 3) { stop("Tap kaam nahi kar raha (ad ya kuch atka)"); return@post }
            } else {
                noProg = 0
            }
            prevCount = total
            val free = Solver.free(res.arrows, res.nx, res.ny)
            if (free.isEmpty()) { Solver.unlock(); retry("Koi arrow free nahi mila"); return@post }
            val pts = free.take(batch).map {
                val p = it.path[it.path.size / 2]
                floatArrayOf(((res.x0 + p[0] * res.s) / sc).toFloat(), ((res.y0 + p[1] * res.s) / sc).toFloat())
            }
            tapSeq(pts, 0)
        }
    }

    private fun tapSeq(pts: List<FloatArray>, i: Int) {
        if (!running) return
        if (i >= pts.size) { ui.postDelayed({ cycle() }, settleMs); return }
        val path = Path()
        path.moveTo(pts[i][0], pts[i][1])
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 40))
            .build()
        val next = { ui.postDelayed({ tapSeq(pts, i + 1) }, tapGapMs); Unit }
        dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { next() }
            override fun onCancelled(d: GestureDescription?) { next() }
        }, null)
    }
}

object Capture {
    private var latest: Image? = null

    @Synchronized
    fun onImage(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (e: Exception) { null } ?: return
        latest?.close()
        latest = img
    }

    @Synchronized
    fun clear() {
        latest?.close()
        latest = null
    }

    @Synchronized
    fun grab(): Bitmap? {
        val img = latest ?: return null
        return try {
            val p = img.planes[0]
            val buf = p.buffer
            buf.rewind()
            val rowPad = p.rowStride - p.pixelStride * img.width
            val wide = Bitmap.createBitmap(img.width + rowPad / p.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            wide.copyPixelsFromBuffer(buf)
            Bitmap.createBitmap(wide, 0, 0, img.width, img.height)
        } catch (e: Exception) {
            null
        }
    }
}

class CaptureService : Service() {
    private var proj: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null

    override fun onBind(i: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("code", 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val nb: Notification.Builder
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("cap", "Screen capture", NotificationManager.IMPORTANCE_LOW))
            nb = Notification.Builder(this, "cap")
        } else {
            nb = Notification.Builder(this)
        }
        val n = nb.setContentTitle("Arrowy Solver")
            .setContentText("Screen capture chal raha hai")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }

        release()
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = mpm.getMediaProjection(code, data)
        proj = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { release() }
        }, null)

        val dm = DisplayMetrics()
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val r = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ Capture.onImage(it) }, ui)
        reader = r
        vd = mp.createVirtualDisplay(
            "arrowy", dm.widthPixels, dm.heightPixels, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null
        )
        return START_NOT_STICKY
    }

    private val ui = Handler(Looper.getMainLooper())

    private fun release() {
        try { vd?.release() } catch (e: Exception) {}
        try { reader?.close() } catch (e: Exception) {}
        try { proj?.stop() } catch (e: Exception) {}
        vd = null; reader = null; proj = null
        Capture.clear()
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }
}
