package com.musicwidget.app

import android.graphics.Path
import android.graphics.RectF

/**
 * v3.2-bate6: One UI ウィジェットの「シェイプ」（本人の参考スクショ相当）。
 *
 *  - 標準      : 4角とも同じ角丸（これまでどおり）
 *  - リーフA   : 右上・左下が小さい角、左上・右下が大きい角丸
 *  - リーフB   : 左上・右下が小さい角、右上・左下が大きい角丸
 *  - 右上しずく: 右上だけ小さい角
 *  - 左上しずく: 左上だけ小さい角
 *  - まる      : 4角とも最大（1行はピル、2行は大きな角丸）
 *
 * 背景の塗り・ジャケ写ぼかし・ガラスのフチ線は、すべてこの角丸で
 * `Path.addRoundRect(rect, radii8, ...)` して切り抜く。
 * 角の順番は Path と同じ [左上, 左上, 右上, 右上, 右下, 右下, 左下, 左下]。
 */
object OneUiShape {

    const val STANDARD = "standard"
    const val LEAF_A = "leaf_a"
    const val LEAF_B = "leaf_b"
    const val DROP_RIGHT = "drop_right"
    const val DROP_LEFT = "drop_left"
    const val ROUND = "round"

    val ALL = listOf(STANDARD, LEAF_A, LEAF_B, DROP_RIGHT, DROP_LEFT, ROUND)

    /**
     * 小さい角の半径（dp）。
     *
     * v3.2-bate7: 12 → 8dp。純正ウィジェットのリーフ・しずくは、小さい角が
     * かなりシャープに落ちる（12dp では丸すぎた）。
     */
    const val SMALL_DP = 8f

    fun normalize(value: String?): String =
        if (value != null && ALL.contains(value)) value else STANDARD

    /**
     * 4角の半径（dp）。[左上, 右上, 右下, 左下]。
     *
     * @param baseDp 2行カードの角丸（[WidgetUpdater.TWO_ROW_RADIUS_DP] ＝ 24dp）。
     *   null なら1行の高さいっぱいの半円（ピル）を基準にする。
     *   [ROUND]（まる）だけは、この値に関係なく従来どおり大きく丸くする。
     */
    fun cornerRadiiDp(
        widthDp: Float,
        heightDp: Float,
        baseDp: Float?,
        shape: String,
        smallDp: Float = SMALL_DP
    ): FloatArray {
        val h = heightDp.coerceAtLeast(1f)
        val base = (baseDp ?: (h / 2f)).coerceIn(0f, h / 2f)
        val big = if (normalize(shape) == ROUND) minOf(h / 2f, maxOf(base, h / 2.4f)) else base
        return when (normalize(shape)) {
            LEAF_A -> floatArrayOf(big, smallDp, big, smallDp)
            LEAF_B -> floatArrayOf(smallDp, big, smallDp, big)
            DROP_RIGHT -> floatArrayOf(big, smallDp, big, big)
            DROP_LEFT -> floatArrayOf(smallDp, big, big, big)
            ROUND -> floatArrayOf(big, big, big, big)
            else -> floatArrayOf(base, base, base, base)
        }
    }

    /** 4角ぶんの半径を Path.addRoundRect 用の8要素へ。 */
    fun radii8(radiiDp: FloatArray, perDp: Float, maxPx: Float): FloatArray {
        fun px(v: Float) = (v * perDp).coerceIn(0f, maxPx)
        return floatArrayOf(
            px(radiiDp[0]), px(radiiDp[0]),
            px(radiiDp[1]), px(radiiDp[1]),
            px(radiiDp[2]), px(radiiDp[2]),
            px(radiiDp[3]), px(radiiDp[3])
        )
    }

    /** 角丸付きの矩形パス。 */
    fun path(widthPx: Float, heightPx: Float, radii8: FloatArray): Path = Path().apply {
        addRoundRect(RectF(0f, 0f, widthPx, heightPx), radii8, Path.Direction.CW)
    }

    /** 実際に描くときの半径（px、8要素）。 */
    fun radiiPx(
        widthDp: Float,
        heightDp: Float,
        baseDp: Float?,
        shape: String,
        perDp: Float
    ): FloatArray {
        val maxPx = minOf(widthDp, heightDp).coerceAtLeast(1f) * perDp
        return radii8(cornerRadiiDp(widthDp, heightDp, baseDp, shape), perDp, maxPx)
    }
}
