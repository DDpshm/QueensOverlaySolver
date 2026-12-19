package com.example.queenssolver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot

class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())

    private var projection: MediaProjection? = null
    private var projectionCb: MediaProjection.Callback? = null
    private var reader: ImageReader? = null
    private var vd: VirtualDisplay? = null
    private var thread: HandlerThread? = null
    private val lock = Any()
    private var latest: Image? = null

    private var button: TextView? = null
    private var marks: MarksView? = null
    private var calib: CalibrationView? = null

    @Volatile private var busy = false
    private var screenW = 0
    private var screenH = 0

    private val overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) return START_NOT_STICKY // 이미 실행 중
        startAsForeground()

        val code = intent?.getIntExtra("resultCode", 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra("data")
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            setupCapture(code, data)
            addButton()
        } catch (e: Throwable) {
            toast("시작 실패: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("queens", "퀸즈 풀이", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, "queens")
            .setContentTitle("퀸즈 풀이 실행 중")
            .setContentText("떠 있는 Q 버튼을 눌러 풀이하세요")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }
    }

    // ---------------------------------------------------------------- 화면 캡처

    private fun setupCapture(code: Int, data: Intent) {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = mpm.getMediaProjection(code, data)
        val cb = object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { stopSelf() }
            }
        }
        p.registerCallback(cb, main)
        projection = p
        projectionCb = cb

        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        screenW = dm.widthPixels
        screenH = dm.heightPixels

        val t = HandlerThread("queens-capture").also { it.start() }
        thread = t
        val bg = Handler(t.looper)

        val r = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ rd ->
            val img = try { rd.acquireLatestImage() } catch (e: Exception) { null }
            if (img != null) {
                synchronized(lock) {
                    latest?.close()
                    latest = img
                }
            }
        }, bg)
        reader = r

        vd = p.createVirtualDisplay(
            "queens", screenW, screenH, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface, null, null
        )
    }

    /** 가장 최근 프레임을 비트맵으로 변환 */
    private fun grabBitmap(): Bitmap? {
        synchronized(lock) {
            val img = latest ?: return null
            val plane = img.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * img.width
            val full = Bitmap.createBitmap(
                img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888
            )
            val buf = plane.buffer
            buf.rewind()
            full.copyPixelsFromBuffer(buf)
            return if (rowPadding == 0) full
            else Bitmap.createBitmap(full, 0, 0, img.width, img.height)
        }
    }

    // ---------------------------------------------------------------- 플로팅 버튼

    private fun addButton() {
        val d = resources.displayMetrics.density
        val size = (56 * d).toInt()

        val b = TextView(this).apply {
            text = "Q"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            alpha = 0.92f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xDD6A1B9A.toInt())
                setStroke((2 * d).toInt(), Color.WHITE)
            }
        }
        val lp = WindowManager.LayoutParams(
            size, size, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenW - size - (12 * d).toInt()
            y = (screenH * 0.40).toInt()
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        b.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f
            var sy = 0f
            var ox = 0
            var oy = 0
            var moved = false
            var longFired = false
            val longPress = Runnable {
                if (!moved) {
                    longFired = true
                    startCalibration()
                }
            }

            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = e.rawX; sy = e.rawY
                        ox = lp.x; oy = lp.y
                        moved = false
                        longFired = false
                        main.postDelayed(longPress, 700)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - sx
                        val dy = e.rawY - sy
                        if (!moved && hypot(dx, dy) > slop) {
                            moved = true
                            main.removeCallbacks(longPress)
                        }
                        if (moved) {
                            lp.x = ox + dx.toInt()
                            lp.y = oy + dy.toInt()
                            wm.updateViewLayout(b, lp)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(longPress)
                        if (e.actionMasked == MotionEvent.ACTION_UP && !moved && !longFired) {
                            onSolveClicked()
                        }
                    }
                }
                return true
            }
        })

        wm.addView(b, lp)
        button = b
    }

    private fun onSolveClicked() {
        if (busy) return
        busy = true
        clearMarks()
        button?.visibility = View.INVISIBLE // 캡처에 버튼이 찍히지 않게 숨김

        main.postDelayed({
            Thread {
                try {
                    val bmp = grabBitmap()
                    main.post { button?.visibility = View.VISIBLE }
                    if (bmp == null) throw IllegalStateException("화면을 아직 받지 못했어요. 잠시 후 다시 눌러주세요")

                    val board = GridAnalyzer.analyze(bmp, loadRoi())
                    val sol = QueensSolver.solve(board.regions)
                        ?: throw IllegalStateException(
                            "해답을 찾지 못했어요 (인식 오류일 수 있어요). 보드 영역을 직접 지정해보세요"
                        )
                    main.post {
                        showMarks(board, sol)
                        toast("${board.n}×${board.n} 풀이 완료")
                    }
                } catch (e: Throwable) {
                    main.post {
                        button?.visibility = View.VISIBLE
                        toast(e.message ?: "오류가 발생했어요")
                    }
                } finally {
                    busy = false
                }
            }.start()
        }, 350)
    }

    // ---------------------------------------------------------------- 표시 / 수동 영역

    private fun fullParams(touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType, flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun showMarks(board: GridAnalyzer.Board, sol: IntArray) {
        val v = marks ?: MarksView(this).also {
            marks = it
            wm.addView(it, fullParams(false))
        }
        v.show(board, sol)
    }

    private fun clearMarks() {
        marks?.let { runCatching { wm.removeView(it) } }
        marks = null
    }

    private fun startCalibration() {
        if (calib != null) return
        clearMarks()
        val v = CalibrationView(this) { rect ->
            calib?.let { runCatching { wm.removeView(it) } }
            calib = null
            if (rect != null) {
                getSharedPreferences("q", MODE_PRIVATE).edit()
                    .putInt("l", rect.left).putInt("t", rect.top)
                    .putInt("r", rect.right).putInt("b", rect.bottom)
                    .apply()
                toast("보드 영역을 저장했어요")
            } else {
                toast("영역 지정을 취소했어요")
            }
        }
        wm.addView(v, fullParams(true))
        calib = v
    }

    private fun loadRoi(): Rect? {
        val p = getSharedPreferences("q", MODE_PRIVATE)
        if (!p.contains("l")) return null
        return Rect(p.getInt("l", 0), p.getInt("t", 0), p.getInt("r", 0), p.getInt("b", 0))
    }

    private fun toast(msg: String) {
        Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
    }

    // ---------------------------------------------------------------- 정리

    override fun onDestroy() {
        super.onDestroy()
        clearMarks()
        calib?.let { runCatching { wm.removeView(it) } }
        calib = null
        button?.let { runCatching { wm.removeView(it) } }
        button = null
        runCatching { vd?.release() }
        runCatching { reader?.setOnImageAvailableListener(null, null) }
        synchronized(lock) {
            runCatching { latest?.close() }
            latest = null
        }
        runCatching { reader?.close() }
        projectionCb?.let { cb -> runCatching { projection?.unregisterCallback(cb) } }
        runCatching { projection?.stop() }
        projection = null
        thread?.quitSafely()
    }
}
