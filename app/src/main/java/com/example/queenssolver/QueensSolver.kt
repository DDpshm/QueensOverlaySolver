package com.example.queenssolver

import kotlin.math.abs

/**
 * 규칙: 각 행/열/색 구역에 퀸 1개, 퀸끼리 대각선 포함 인접 금지.
 * 반환: 행 i의 퀸이 놓일 열 인덱스 배열 (해가 없으면 null)
 */
object QueensSolver {
    fun solve(regions: Array<IntArray>): IntArray? {
        val n = regions.size
        val cols = IntArray(n) { -1 }
        val usedCol = BooleanArray(n)
        val usedReg = BooleanArray(n)

        fun rec(r: Int): Boolean {
            if (r == n) return true
            for (c in 0 until n) {
                if (usedCol[c]) continue
                val g = regions[r][c]
                if (usedReg[g]) continue
                if (r > 0 && abs(c - cols[r - 1]) <= 1) continue
                cols[r] = c
                usedCol[c] = true
                usedReg[g] = true
                if (rec(r + 1)) return true
                usedCol[c] = false
                usedReg[g] = false
                cols[r] = -1
            }
            return false
        }

        return if (rec(0)) cols else null
    }
}
