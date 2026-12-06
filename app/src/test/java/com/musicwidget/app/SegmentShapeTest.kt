package com.musicwidget.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.1-beta3.0.3: セグメントリストの角丸（選択中にふくらむ）の計算。
 *
 * 見た目のアニメーションそのものは実機でしか確かめられないが、
 * 「どの角が何 dp になるか」は純粋な計算なので、ここで固定しておく。
 */
class SegmentShapeTest {

    private fun assertCorners(expected: FloatArray, actual: FloatArray) {
        assertEquals("corners size", expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("corner[$i]", expected[i], actual[i], 0.001f)
        }
    }

    @Test
    fun singleItemIsAFullyRoundedCapsule() {
        assertCorners(floatArrayOf(26f, 26f, 26f, 26f), segmentCorners(0, 1, 0f))
        assertCorners(floatArrayOf(26f, 26f, 26f, 26f), segmentCorners(0, 1, 1f))
    }

    @Test
    fun listEdgesKeepTheBigOuterCornersAndSmallInnerOnes() {
        // 2件のリスト: 上は上だけ大丸、下は下だけ大丸。
        assertCorners(floatArrayOf(26f, 26f, 10f, 10f), segmentCorners(0, 2, 0f))
        assertCorners(floatArrayOf(10f, 10f, 26f, 26f), segmentCorners(1, 2, 0f))
    }

    @Test
    fun theSelectedRowInflatesItsSmallCornersTo20() {
        // 選択中（inflate = 1）は内側の 10dp が 20dp までふくらみ、
        // 外側の 26dp はそのまま（リストの輪郭を壊さない）。
        assertCorners(floatArrayOf(26f, 26f, 20f, 20f), segmentCorners(0, 2, 1f))
        assertCorners(floatArrayOf(20f, 20f, 26f, 26f), segmentCorners(1, 2, 1f))
    }

    @Test
    fun middleRowsMorphFromSmallToRound() {
        assertCorners(floatArrayOf(10f, 10f, 10f, 10f), segmentCorners(1, 3, 0f))
        assertCorners(floatArrayOf(20f, 20f, 20f, 20f), segmentCorners(1, 3, 1f))
    }

    @Test
    fun halfWayIsHalfWay() {
        // バネの途中（0.5）では、10dp と 20dp の中間。
        assertCorners(floatArrayOf(15f, 15f, 15f, 15f), segmentCorners(1, 3, 0.5f))
    }

    @Test
    fun inflateIsClampedSoOvershootNeverOverRounds() {
        // バネは 1 を少し超えることがあるので、超えても 20dp で止める。
        assertCorners(floatArrayOf(20f, 20f, 20f, 20f), segmentCorners(1, 3, 1.4f))
        assertCorners(floatArrayOf(10f, 10f, 10f, 10f), segmentCorners(1, 3, -0.3f))
    }

    @Test
    fun middleRowsLookTheSameInListsOfAnyLength() {
        // 先頭でも末尾でもない行は、全体が何件でも同じ形（小丸）。
        assertArrayEquals(segmentCorners(1, 3, 0f), segmentCorners(1, 5, 0f), 0f)
        assertArrayEquals(segmentCorners(2, 5, 0f), segmentCorners(2, 6, 0f), 0f)
        assertArrayEquals(segmentCorners(1, 3, 1f), segmentCorners(1, 5, 1f), 0f)
    }
}
