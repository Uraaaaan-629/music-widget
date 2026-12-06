package com.musicwidget.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

/**
 * v2.1 プレビューの見本ジャケット。
 *
 * 何も再生していないとき、プレビューが「灰色の箱」に見えないように、色の濃い
 * 1枚をその場で描いてジャケットとして使う（本物の写真は使わない）。ジャケ写
 * ぼかしの背景やジャケ写カラーも、この見本で確認できる。
 *
 * ウィジェット本体には使いません（ホームに出るのは本物のジャケットだけ）。
 */
object SampleArt {

    private const val SIZE = 320
    private var cached: Bitmap? = null

    fun bitmap(): Bitmap {
        cached?.let { return it }
        val size = SIZE.toFloat()
        val output = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, size, size,
            0xFF2B1B4D.toInt(), 0xFFFF5C8A.toInt(),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size, size, paint)

        // 円を重ねて「アルバムジャケットらしい」模様にする。
        paint.shader = null
        val circles = listOf(
            Triple(0.30f, 0.34f, 0.30f) to 0xFF3E7BFA.toInt(),
            Triple(0.70f, 0.62f, 0.34f) to 0xFFFFC24B.toInt(),
            Triple(0.52f, 0.86f, 0.22f) to 0xFF33D6A6.toInt()
        )
        for ((spec, color) in circles) {
            val (cx, cy, r) = spec
            paint.color = color
            canvas.drawCircle(cx * SIZE, cy * SIZE, r * SIZE, paint)
        }
        cached = output
        return output
    }
}
