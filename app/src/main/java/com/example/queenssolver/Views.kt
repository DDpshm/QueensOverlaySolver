package com.example.queenssolver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** 해답 위치에 표시를 그리는 투명 오버레이 (터치는 아래 앱으로 통과). */
class MarksView(ctx: Context) : View(ctx) {
    private var board: GridAnalyzer.Board? = null
    private var sol: IntArray? = null
    private val d = ctx.resources.displayMetrics.density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 233, 30, 99)
        style = Paint.Style.FILL
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3 * d
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    fun show(b: GridAnalyzer.Board, s: IntArray) {
        board = b
        sol = s
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val b = board ?: return
        val s = sol ?: return
        // 뷰 좌표 -> 화면 좌표 보정 (캡처 이미지는 화면 전체 기준)
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())

        val rad = min(b.cellW, b.cellH) * 0.30f
        txt.textSize = rad * 1.2f
        for (r in 0 until b.n) {
            val c = s[r]
            val cx = b.left + (c + 0.5f) * b.cellW
            val cy = b.top + (r + 0.5f) * b.cellH
            canvas.drawCircle(cx, cy, rad, fill)
            canvas.drawCircle(cx, cy, rad, ring)
            canvas.drawText("Q", cx, cy - (txt.ascent() + txt.descent()) / 2f, txt)
        }
    }
}

/** 보드 영역을 직접 지정하는 전체화면 오버레이: 왼쪽 위 -> 오른쪽 아래로 드래그. */
class CalibrationView(ctx: Context, private val onDone: (Rect?) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private var sx = 0f
    private var sy = 0f
    private var ex = 0f
    private var ey = 0f
    private var drawing = false

    private val dim = Paint().apply { color = Color.argb(90, 0, 0, 0) }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 64, 129)
        style = Paint.Style.STROKE
        strokeWidth = 3 * d
    }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18 * d
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(4 * d, 0f, 0f, Color.BLACK)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = e.rawX; sy = e.rawY; ex = sx; ey = sy
                drawing = true
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                ex = e.rawX; ey = e.rawY
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                drawing = false
                val r = Rect(min(sx, ex).toInt(), min(sy, ey).toInt(), max(sx, ex).toInt(), max(sy, ey).toInt())
                val ok = r.width() > 150 && r.height() > 150
                post { onDone(if (ok) r else null) }
            }
            MotionEvent.ACTION_CANCEL -> {
                drawing = false
                post { onDone(null) }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
        canvas.drawText("보드 왼쪽 위 모서리 → 오른쪽 아래 모서리로 드래그", 24 * d, 110 * d, tp)
        if (drawing) {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            canvas.drawRect(
                min(sx, ex) - loc[0], min(sy, ey) - loc[1],
                max(sx, ex) - loc[0], max(sy, ey) - loc[1], stroke
            )
        }
    }
}
