package com.musicwidget.app

import android.media.session.PlaybackState

/**
 * v3.1-beta8: 再生バーを **1秒ごと** に本物の再生位置へ合わせるための計算。
 *
 * v3.1-beta1 から 1秒ティック自体はあったが、
 *  - セッションが `playbackSpeed = 0f` を返すと、位置が次の通知まで止まったまま
 *    （バーが数秒おきに飛ぶ）
 *  - 曲の長さや位置がミリ秒で丸められるため、長い曲では数十秒で数百 ms ずれる
 * という2点で「1秒ごとに動いている」ように見えなかった。ここでは
 *  - 再生中は速度を最低 1.0 とみなす（止まって見せない）
 *  - 毎秒セッションの位置で補正する（[syncPosition]）
 * の2つを、画面・ウィジェットの状態から独立した純粋な関数として持つ。
 * これにより、Android のサービスを立てなくてもユニットテストで確かめられる。
 */
object ProgressSync {

    /** バーを伸ばす間隔（ミリ秒）。 */
    const val TICK_MS = 1_000L

    /**
     * 1秒ティックを回してよいか。
     *
     * 「再生中・バー表示 ON・画面 ON・ウィジェット設置済み」のときだけ true。
     * 停止・一時停止・画面 OFF・ウィジェット無しでは回さない（電池と WakeLock の節約）。
     */
    fun shouldTick(
        playing: Boolean,
        showProgress: Boolean,
        interactive: Boolean,
        hasPlacedWidgets: Boolean
    ): Boolean = playing && showProgress && interactive && hasPlacedWidgets

    /**
     * 進み具合（0..1）。長さが分からないときは -1（バーを出さない）。
     *
     * @param positionMs 最後にセッションから読んだ位置
     * @param playbackSpeed そのときの速度（再生中で 0 以下なら 1 とみなす）
     * @param elapsedMs 位置を読んでからの経過（[android.os.SystemClock.elapsedRealtime] の差）
     */
    fun fraction(
        positionMs: Long,
        playbackSpeed: Float,
        elapsedMs: Long,
        durationMs: Long
    ): Float {
        if (durationMs <= 0L) return -1f
        val speed = playbackSpeed.coerceAtLeast(0f)
        val elapsed = elapsedMs.coerceAtLeast(0L)
        val extrapolated = positionMs.coerceAtLeast(0L) + (elapsed * speed).toLong()
        return (extrapolated.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat())
    }

    /**
     * セッションが返す速度。再生中に 0 が返ってもバーを止めない。
     * 一時停止・停止中は 0（伸ばさない）。
     */
    fun speedFor(playing: Boolean, reported: Float): Float = when {
        !playing -> 0f
        reported > 0f -> reported
        else -> 1f
    }

    /** この再生状態は「バーを進めてよい」状態か（STATE_PLAYING のみ）。 */
    fun isPlayingState(state: Int?): Boolean = state == PlaybackState.STATE_PLAYING
}
