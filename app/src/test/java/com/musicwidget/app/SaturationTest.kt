package com.musicwidget.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.2: ジャケ写ぼかしの彩度スライダー。
 *
 * 本人の「300% にしても薄い」を受けて上側を広げたが、v3.2-bate2 で 6.7 倍は
 * カラフルなジャケ写で蛍光色に飛びすぎる（実機動画）と分かったので、
 *   0% = モノクロ / 100% = 1.25 倍 / 300% = 4.6 倍 に落ち着かせた。
 */
class SaturationTest {

    @Test
    fun zeroIsGrayscale() {
        assertEquals(0f, WidgetPrefs.saturationFactor(0), 0.0001f)
    }

    @Test
    fun hundredIsSlightlyVivid() {
        // v3.2-bate2: 100% はジャケ写そのままではなく、少しだけ色を起こした 1.25 倍。
        assertEquals(1.25f, WidgetPrefs.saturationFactor(100), 0.0001f)
    }

    @Test
    fun defaultIsNotTooStrong() {
        // 初期値 130% は約 1.75 倍（bate1 の 2.15 倍は濃すぎた）。
        val f = WidgetPrefs.saturationFactor(WidgetPrefs.DEFAULT_SATURATION_PERCENT)
        assertTrue("factor=$f", f in 1.7f..1.8f)
    }

    @Test
    fun topOfTheRangeIsVividButNotNeon() {
        // v3.2-bate2: 300% は 4.6 倍。6.7 倍は蛍光ネオン色に飛びすぎた。
        val f = WidgetPrefs.saturationFactor(WidgetPrefs.SATURATION_RANGE.last)
        assertTrue("factor=$f", f in 4.5f..4.7f)
    }

    @Test
    fun theSliderOnlyGrows() {
        var previous = -1f
        for (p in WidgetPrefs.SATURATION_RANGE) {
            val f = WidgetPrefs.saturationFactor(p)
            assertTrue("p=$p f=$f prev=$previous", f > previous)
            previous = f
        }
    }

    @Test
    fun valuesOutsideTheRangeAreClamped() {
        assertEquals(0f, WidgetPrefs.saturationFactor(-40), 0.0001f)
        assertEquals(
            WidgetPrefs.saturationFactor(WidgetPrefs.SATURATION_RANGE.last),
            WidgetPrefs.saturationFactor(9999),
            0.0001f
        )
    }

    @Test
    fun theBitmapPipelineAcceptsTheWholeRange() {
        // ColorMatrix に渡すときの頭打ち（7.2）が、300% の 4.6 を切り捨てないこと。
        assertTrue(
            WidgetBackground.SATURATION_MAX >= WidgetPrefs.saturationFactor(300) + 0.4f
        )
    }
}
