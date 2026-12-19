package com.example.queenssolver

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 스크린샷에서 퀸즈 격자(칸 수, 위치, 색 구역)를 읽어낸다. */
object GridAnalyzer {

    class Board(
        val n: Int,
        val left: Float,   // 첫 번째 세로선의 x (화면 픽셀)
        val top: Float,    // 첫 번째 가로선의 y
        val cellW: Float,
        val cellH: Float,
        val regions: Array<IntArray>
    )

    private class Axis(val n: Int, val origin: Double, val pitch: Double)

    private fun fail(msg: String): Nothing = throw IllegalStateException(msg)

    private fun red(p: Int) = (p shr 16) and 0xFF
    private fun green(p: Int) = (p shr 8) and 0xFF
    private fun blue(p: Int) = p and 0xFF
    private fun luma(p: Int) = (red(p) * 299 + green(p) * 587 + blue(p) * 114) / 1000

    fun analyze(bmp: Bitmap, manualRoi: Rect?): Board {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        val roi = if (manualRoi != null) {
            Rect(max(0, manualRoi.left), max(0, manualRoi.top), min(w, manualRoi.right), min(h, manualRoi.bottom))
        } else {
            findBoardRoi(px, w, h)
        }
        if (roi.width() < 200 || roi.height() < 200) fail("격자 영역이 너무 작아요. 영역을 다시 지정해보세요")

        val ax = fitAxis(meanProfile(px, w, roi, true)) ?: fail("세로 격자선을 찾지 못했어요")
        val ay = fitAxis(meanProfile(px, w, roi, false)) ?: fail("가로 격자선을 찾지 못했어요")
        if (ax.n != ay.n) fail("칸 수가 가로 ${ax.n}, 세로 ${ay.n}로 다르게 읽혔어요. 영역을 다시 지정해보세요")
        val n = ax.n

        val left = roi.left + ax.origin
        val top = roi.top + ay.origin
        val cw = ax.pitch
        val ch = ay.pitch

        val colors = Array(n * n) { k -> cellColor(px, w, h, left, top, cw, ch, k / n, k % n) }

        for (thr in intArrayOf(16, 24, 34, 46, 60, 76)) {
            val reps = ArrayList<IntArray>()
            val ids = IntArray(n * n)
            for (k in colors.indices) {
                var best = -1
                var bestD = Int.MAX_VALUE
                for (j in reps.indices) {
                    val d = dist2(reps[j], colors[k])
                    if (d < bestD) { bestD = d; best = j }
                }
                if (best < 0 || bestD >= thr * thr) {
                    reps.add(colors[k])
                    best = reps.size - 1
                }
                ids[k] = best
            }
            if (reps.size == n) {
                val regions = Array(n) { r -> IntArray(n) { c -> ids[r * n + c] } }
                return Board(n, left.toFloat(), top.toFloat(), cw.toFloat(), ch.toFloat(), regions)
            }
            if (reps.size < n) break
        }
        fail("${n}×${n} 격자의 색 구역을 ${n}개로 나누지 못했어요")
    }

    private fun dist2(a: IntArray, b: IntArray): Int {
        val dr = a[0] - b[0]; val dg = a[1] - b[1]; val db = a[2] - b[2]
        return dr * dr + dg * dg + db * db
    }

    /** 칸 안쪽 여러 지점의 색을 샘플링해 중앙값을 쓴다 (중앙의 퀸/X 아이콘을 피함). */
    private fun cellColor(
        px: IntArray, w: Int, h: Int,
        left: Double, top: Double, cw: Double, ch: Double, r: Int, c: Int
    ): IntArray {
        val offs = arrayOf(
            doubleArrayOf(-0.34, -0.34), doubleArrayOf(0.34, -0.34),
            doubleArrayOf(-0.34, 0.34), doubleArrayOf(0.34, 0.34),
            doubleArrayOf(-0.34, 0.0), doubleArrayOf(0.34, 0.0),
            doubleArrayOf(0.0, -0.34), doubleArrayOf(0.0, 0.34)
        )
        val rs = IntArray(offs.size)
        val gs = IntArray(offs.size)
        val bs = IntArray(offs.size)
        for (k in offs.indices) {
            val cx = (left + (c + 0.5 + offs[k][0]) * cw).roundToInt()
            val cy = (top + (r + 0.5 + offs[k][1]) * ch).roundToInt()
            var sr = 0; var sg = 0; var sb = 0; var cnt = 0
            for (dy in -1..1) for (dx in -1..1) {
                val x = (cx + dx).coerceIn(0, w - 1)
                val y = (cy + dy).coerceIn(0, h - 1)
                val p = px[y * w + x]
                sr += red(p); sg += green(p); sb += blue(p); cnt++
            }
            rs[k] = sr / cnt; gs[k] = sg / cnt; bs[k] = sb / cnt
        }
        rs.sort(); gs.sort(); bs.sort()
        val m = offs.size / 2
        return intArrayOf(rs[m], gs[m], bs[m])
    }

    /** ROI 안에서 축 방향 위치별 평균 색(R,G,B)을 만든다. */
    private fun meanProfile(px: IntArray, w: Int, roi: Rect, alongX: Boolean): Array<DoubleArray> {
        val len = if (alongX) roi.width() else roi.height()
        val cross = if (alongX) roi.height() else roi.width()
        val out = Array(3) { DoubleArray(len) }
        for (i in 0 until len) {
            var sr = 0L
            var sg = 0L
            var sb = 0L
            for (j in 0 until cross) {
                val x = if (alongX) roi.left + i else roi.left + j
                val y = if (alongX) roi.top + j else roi.top + i
                val p = px[y * w + x]
                sr += red(p); sg += green(p); sb += blue(p)
            }
            out[0][i] = sr.toDouble() / cross
            out[1][i] = sg.toDouble() / cross
            out[2][i] = sb.toDouble() / cross
        }
        return out
    }

    /**
     * 격자선(검정/흰색/회색 무엇이든)을 '양옆 이웃과 같은 방향으로 튀는 얇은 띠'로 찾는다.
     * 칸 경계(색이 계단식으로 바뀌는 곳)는 한쪽 이웃과는 같은 색이라 점수가 0에 가깝다.
     */
    private fun fitAxis(prof: Array<DoubleArray>): Axis? {
        val len = prof[0].size
        val w = max(8, len / 60)
        val score = DoubleArray(len)
        for (x in w until len - w) {
            var na = 0.0
            var nb = 0.0
            var dot = 0.0
            for (c in 0 until 3) {
                val a = prof[c][x] - prof[c][x - w]
                val b = prof[c][x] - prof[c][x + w]
                na += a * a
                nb += b * b
                dot += a * b
            }
            score[x] = if (dot > 0) min(sqrt(na), sqrt(nb)) else 0.0
        }
        for (thr in doubleArrayOf(40.0, 28.0, 18.0)) {
            val axis = tryFit(score, thr, w, len)
            if (axis != null) return axis
        }
        return null
    }

    private fun tryFit(score: DoubleArray, thr: Double, merge: Int, len: Int): Axis? {
        val centers = ArrayList<Double>()
        var i = 0
        while (i < len) {
            if (score[i] >= thr) {
                var j = i
                while (j + 1 < len && score[j + 1] >= thr) j++
                val c = (i + j) / 2.0
                if (centers.isNotEmpty() && c - centers[centers.size - 1] < merge) {
                    centers[centers.size - 1] = (centers[centers.size - 1] + c) / 2.0
                } else {
                    centers.add(c)
                }
                i = j + 1
            } else {
                i++
            }
        }
        val margin = len * 0.04
        val inner = centers.filter { it > margin && it < len - margin }
        if (inner.size < 3) return null

        val diffs = (1 until inner.size).map { inner[it] - inner[it - 1] }.sorted()
        val s0 = diffs[diffs.size / 2]
        if (s0 < 8) return null
        val n = (len / s0).roundToInt()
        if (n < 4 || n > 16) return null

        val s1 = len.toDouble() / n
        val pts = inner.map { Pair((it / s1).roundToInt(), it) }.filter { it.first in 1 until n }
        if (pts.size < 2) return null

        val m = pts.size
        val mi = pts.sumOf { it.first.toDouble() } / m
        val mc = pts.sumOf { it.second } / m
        var num = 0.0
        var den = 0.0
        for (p in pts) {
            num += (p.first - mi) * (p.second - mc)
            den += (p.first - mi) * (p.first - mi)
        }
        if (den == 0.0) return null
        val slope = num / den
        val origin = mc - slope * mi

        // 검증: 선이 충분히 많이 잡혔고 등간격에 가까워야 함
        val res = pts.sumOf { abs(it.second - (origin + slope * it.first)) } / m
        if (pts.size < max(2, ((n - 1) * 0.6).toInt()) || res > 0.1 * slope) return null
        return Axis(n, origin, slope)
    }

    /** 화면에서 '배경과 다른 색을 가진 칸'이 가장 크게 모인 정사각형 영역을 찾는다. */
    private fun findBoardRoi(px: IntArray, w: Int, h: Int): Rect {
        val bg = px[(h / 2) * w + 3]
        val thr2 = 45 * 45

        fun isCell(p: Int): Boolean {
            if (luma(p) <= 70) return false
            val dr = red(p) - red(bg); val dg = green(p) - green(bg); val db = blue(p) - blue(bg)
            return dr * dr + dg * dg + db * db > thr2
        }

        val rowFrac = DoubleArray(h)
        for (y in 0 until h) {
            var c = 0
            val base = y * w
            for (x in 0 until w) if (isCell(px[base + x])) c++
            rowFrac[y] = c.toDouble() / w
        }
        val ry = longestRun(rowFrac, 0.30, max(12, h / 150)) ?: fail(AUTO_FAIL)
        val y0 = ry[0]
        val y1 = ry[1]

        val colFrac = DoubleArray(w)
        for (x in 0 until w) {
            var c = 0
            for (y in y0..y1) if (isCell(px[y * w + x])) c++
            colFrac[x] = c.toDouble() / (y1 - y0 + 1)
        }
        val rx = longestRun(colFrac, 0.5, max(12, w / 90)) ?: fail(AUTO_FAIL)

        val bw = rx[1] - rx[0] + 1
        val bh = y1 - y0 + 1
        val ratio = bw.toDouble() / bh
        if (ratio < 0.85 || ratio > 1.15) fail(AUTO_FAIL)
        return Rect(rx[0], y0, rx[1] + 1, y1 + 1)
    }

    private const val AUTO_FAIL = "격자를 자동으로 찾지 못했어요. Q 버튼을 길게 눌러 보드 영역을 직접 지정해보세요"

    /** thr 이상인 구간 중 가장 긴 구간 (gap 이하의 끊김은 이어서 계산). */
    private fun longestRun(v: DoubleArray, thr: Double, gap: Int): IntArray? {
        var bestS = -1
        var bestE = -1
        var curS = -1
        var curE = -1
        for (i in v.indices) {
            if (v[i] >= thr) {
                if (curS < 0 || i - curE - 1 > gap) curS = i
                curE = i
                if (curE - curS > bestE - bestS) {
                    bestS = curS
                    bestE = curE
                }
            }
        }
        return if (bestS < 0) null else intArrayOf(bestS, bestE)
    }
}
