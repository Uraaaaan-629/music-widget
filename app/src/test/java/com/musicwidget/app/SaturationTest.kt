package com.musicwidget.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.1-beta5: ジャケ写ぼかしの彩度スライダー。
 *
 * 0% = モノクロ、100% ≈ 1.2 倍、130%（初期値）≈ 1.56 倍（beta3.0.4 までの
 * 見た目と同じ）、300% = 3.6 倍（しっかりビビッド。v3.1-beta5 で上限を 300% へ）。
 */
class SaturationTest {

    @Test
    fun zeroIsGrayscale() {
        assertEquals(0f, WidgetPrefs.saturationFactor(0), 0.0001f)
    }

    @Test
    fun defaultMatchesThePreviousLook() {
        // v2.1-beta3.0.4 の芯の彩度は 1.55 倍。初期値 130% でそこに戻る。
        val f = WidgetPrefs.saturationFactor(WidgetPrefs.DEFAULT_SATURATION_PERCENT)
        assertEquals(1.56f, f, 0.02f)
    }

    @Test
    fun topOfTheRangeIsVivid() {
        val f = WidgetPrefs.saturationFactor(WidgetPrefs.SATURATION_RANGE.last)
        assertTrue("factor=$f", f >= 3.0f)
        assertTrue("factor=$f", f <= 3.8f)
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
}
