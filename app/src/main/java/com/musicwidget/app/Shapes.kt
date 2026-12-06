package com.musicwidget.app

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared geometry. The スカラップ (scallop) shape is Material 3 Expressive's
 * 12-lobe cookie: r(θ) = R * (0.91 + 0.09 * cos(12θ)), sampled densely and
 * drawn as a path so it stays smooth at any size (jacket, FAB, chips, preview).
 */
object Shapes {

    const val SCALLOP_LOBES = 12
    private const val SCALLOP_BASE = 0.91f
    private const val SCALLOP_AMPLITUDE = 0.09f
    private const val SCALLOP_STEPS = 360

    /** Circle radius that makes a scallop fill the same square as its bounding box. */
    const val SCALLOP_RADIUS_RATIO = 0.985f

    fun scallopPath(cx: Float, cy: Float, radius: Float, path: Path = Path()): Path {
        path.reset()
        val r = radius * SCALLOP_RADIUS_RATIO
        for (i in 0 until SCALLOP_STEPS) {
            val theta = Math.PI.toFloat() * 2f * i / SCALLOP_STEPS
            val rr = r * (SCALLOP_BASE + SCALLOP_AMPLITUDE * cos(SCALLOP_LOBES * theta))
            val x = cx + rr * cos(theta)
            val y = cy + rr * sin(theta)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    /**
     * Fills one of the widget shapes inside [rect].
     * circle / squircle / square / round use rounded rectangles of the same
     * proportions the layouts use, scallop uses the polar path above.
     */
    fun drawShape(canvas: Canvas, shape: String, rect: RectF, paint: Paint) {
        when (shape) {
            M3Style.ART_SCALLOP, M3Style.BUTTON_SCALLOP -> {
                val cx = rect.centerX()
                val cy = rect.centerY()
                val radius = minOf(rect.width(), rect.height()) / 2f
                canvas.drawPath(scallopPath(cx, cy, radius), paint)
            }

            M3Style.ART_CIRCLE, M3Style.BUTTON_CIRCLE -> {
                canvas.drawCircle(
                    rect.centerX(),
                    rect.centerY(),
                    minOf(rect.width(), rect.height()) / 2f,
                    paint
                )
            }

            M3Style.ART_SQUIRCLE -> {
                val radius = minOf(rect.width(), rect.height()) * M3Style.ART_SQUIRCLE_RATIO
                canvas.drawRoundRect(rect, radius, radius, paint)
            }

            M3Style.ART_SQUARE -> {
                val radius = minOf(rect.width(), rect.height()) * M3Style.ART_SQUARE_RATIO
                canvas.drawRoundRect(rect, radius, radius, paint)
            }

            else -> {
                // Button 角丸: 16dp on a 48dp frame.
                val radius = minOf(rect.width(), rect.height()) * 0.335f
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
        }
    }
}
