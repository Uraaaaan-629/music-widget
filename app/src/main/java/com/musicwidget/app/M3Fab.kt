package com.musicwidget.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The Play/Pause FAB, drawn as one bitmap: the picked shape filled with the
 * accent colour and the icon on top in the matching on-accent colour.
 *
 * Bitmaps instead of baked shape drawables keep every combination available —
 * 4 colours × 4 shapes — and make the ジャケ写 (album) accent possible, which is
 * only known at runtime.
 */
object M3Fab {

    private const val SIZE = 168
    private const val ICON_INSET = 0.235f

    private val cache = HashMap<String, Bitmap>()

    fun bitmap(context: Context, shape: String, fill: Int, iconRes: Int, iconColor: Int): Bitmap {
        val key = "$shape|$fill|$iconRes|$iconColor"
        // v3.2-bate3: 本番の更新はワーカースレッド、プレビューは別スレッドからも
        // 呼ばれる。HashMap への同時アクセスで別の色の絵が返らないようロックする。
        synchronized(cache) {
            cache[key]?.let { return it }

            val output = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = fill
            Shapes.drawShape(canvas, shape, RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), paint)

            val icon: Drawable? = try {
                context.getDrawable(iconRes)
            } catch (e: Exception) {
                null
            }
            if (icon != null) {
                icon.colorFilter = PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN)
                val inset = (SIZE * ICON_INSET).toInt()
                icon.setBounds(inset, inset, SIZE - inset, SIZE - inset)
                icon.draw(canvas)
            }

            if (cache.size > 12) cache.clear()
            cache[key] = output
            return output
        }
    }
}
