package com.musicwidget.app

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v3.1-beta8: 再生バーの1秒同期（本人の「再生バーの同期は1秒ずつにしてほしい」）。
 *
 * 1秒ティックを回してよい条件と、1秒ごとの位置計算を、Android のサービスを
 * 立てずに確かめる。beta7 までバーが飛んで見えた2つの原因
 * （再生中に速度 0 が返る／位置が数十秒でずれる）もここで固定する。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProgressSyncTest {

    @Test
    fun tickOnlyWhilePlayingAndVisible() {
        assertTrue(
            ProgressSync.shouldTick(
                playing = true, showProgress = true, interactive = true, hasPlacedWidgets = true
            )
        )
        // 停止中・バー非表示・画面OFF・ウィジェット無しでは回さない。
        assertFalse(
            ProgressSync.shouldTick(
                playing = false, showProgress = true, interactive = true, hasPlacedWidgets = true
            )
        )
        assertFalse(
            ProgressSync.shouldTick(
                playing = true, showProgress = false, interactive = true, hasPlacedWidgets = true
            )
        )
        assertFalse(
            ProgressSync.shouldTick(
                playing = true, showProgress = true, interactive = false, hasPlacedWidgets = true
            )
        )
        assertFalse(
            ProgressSync.shouldTick(
                playing = true, showProgress = true, interactive = true, hasPlacedWidgets = false
            )
        )
    }

    @Test
    fun fractionMovesOneSecondAtATime() {
        val duration = 200_000L
        val start = ProgressSync.fraction(
            positionMs = 10_000L, playbackSpeed = 1f, elapsedMs = 0L, durationMs = duration
        )
        val oneSecond = ProgressSync.fraction(
            positionMs = 10_000L, playbackSpeed = 1f, elapsedMs = 1_000L, durationMs = duration
        )
        val twoSeconds = ProgressSync.fraction(
            positionMs = 10_000L, playbackSpeed = 1f, elapsedMs = 2_000L, durationMs = duration
        )
        assertEquals(0.05f, start, 0.0001f)
        assertEquals(0.055f, oneSecond, 0.0001f)
        assertEquals(0.06f, twoSeconds, 0.0001f)
        // 1秒ごとに、曲の長さの 1/200 ずつ進む。
        assertEquals(0.005f, oneSecond - start, 0.0001f)
    }

    @Test
    fun aReportedZeroSpeedStillMovesWhilePlaying() {
        // beta7 までは playbackSpeed = 0 をそのまま使い、バーが止まっていた。
        assertEquals(1f, ProgressSync.speedFor(playing = true, reported = 0f), 0.0001f)
        assertEquals(1f, ProgressSync.speedFor(playing = true, reported = -1f), 0.0001f)
        // 一時停止・停止中は伸ばさない。
        assertEquals(0f, ProgressSync.speedFor(playing = false, reported = 1f), 0.0001f)
        // 2倍速などの本物の速度はそのまま使う。
        assertEquals(2f, ProgressSync.speedFor(playing = true, reported = 2f), 0.0001f)
    }

    @Test
    fun theFractionIsClampedAndUnknownLengthHidesTheBar() {
        assertEquals(
            -1f,
            ProgressSync.fraction(1_000L, 1f, 1_000L, durationMs = 0L),
            0.0001f
        )
        assertEquals(
            1f,
            ProgressSync.fraction(199_000L, 1f, 5_000L, durationMs = 200_000L),
            0.0001f
        )
        // 位置が負（セッションの初期値）でも 0 から。
        assertEquals(
            0f,
            ProgressSync.fraction(-5_000L, 0f, 1_000L, durationMs = 200_000L),
            0.0001f
        )
    }

    @Test
    fun onlyStatePlayingDrivesTheOneSecondTicker() {
        assertTrue(ProgressSync.isPlayingState(PlaybackState.STATE_PLAYING))
        assertFalse(ProgressSync.isPlayingState(PlaybackState.STATE_PAUSED))
        assertFalse(ProgressSync.isPlayingState(PlaybackState.STATE_BUFFERING))
        assertFalse(ProgressSync.isPlayingState(null))
    }
}
