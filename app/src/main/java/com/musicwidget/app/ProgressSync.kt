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
     * v3.2-bate2: 歌詞を表示しているときの監視間隔（ミリ秒）。
     *
     * 1秒に1回だと、行が変わる瞬間が最大1秒遅れて「歌詞が固まる・遅い」と
     * 見える。0.25 秒ごとに再生位置を見て、行が変わった瞬間だけ描き直す。
     */
    const val LYRIC_TICK_MS = 250L

    /**
     * v3.2-bate2: 位置の基準時刻を壊れた値から守る上限（6時間）。
     * （`lastPositionUpdateTime` が別の時刻系だった場合の保険。）
     */
    private const val MAX_BASE_AGE_MS = 6 * 60 * 60 * 1000L

    /**
     * v3.2-bate2: `PlaybackState.position` が「いつの位置か」を返す。
     *
     * `PlaybackState.lastPositionUpdateTime` は、その位置を書いたときの
     * `SystemClock.elapsedRealtime()`。これを基準にすれば、セッションが数秒
     * 位置を更新しなくても経過分だけ進む。
     *
     * v3.2-bate1 までは毎秒「いまの時刻」を基準に入れていたため、再生中に
     * `position` が古い値のまま更新されないと、毎秒時間が巻き戻って歌詞が
     * 同じ行で固まっていた（本人の実機動画「固まる」の真因）。
     *
     * @param now いまの `elapsedRealtime()`
     * @param lastPositionUpdateTime セッションが返した位置の更新時刻（0 以下は不明）
     */
    fun positionBase(now: Long, lastPositionUpdateTime: Long): Long {
        if (lastPositionUpdateTime <= 0L) return now
        if (lastPositionUpdateTime > now) return now
        if (now - lastPositionUpdateTime > MAX_BASE_AGE_MS) return now
        return lastPositionUpdateTime
    }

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
     * v3.2: いまの再生位置（ミリ秒）。歌詞の行を決めるのに使う。
     * 長さを超えないように丸める（曲の終わりで最後の行に留まる）。
     */
    fun positionAt(
        positionMs: Long,
        playbackSpeed: Float,
        elapsedMs: Long,
        durationMs: Long
    ): Long {
        val speed = playbackSpeed.coerceAtLeast(0f)
        val elapsed = elapsedMs.coerceAtLeast(0L)
        val extrapolated = positionMs.coerceAtLeast(0L) + (elapsed * speed).toLong()
        return if (durationMs > 0L) extrapolated.coerceIn(0L, durationMs) else extrapolated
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

    /**
     * v3.2-bate15: at Music の集計だけを続ける状態か。
     *
     * [shouldTick]（バー・歌詞）は「画面 ON」が条件なので、画面を消すと false に
     * なる。at Music は画面 OFF 中も数える必要があるため、その判定をここに分ける。
     */
    fun shouldTrackMusicNow(
        atMusicOn: Boolean,
        playing: Boolean,
        hasSession: Boolean,
        hasTitle: Boolean
    ): Boolean = atMusicOn && playing && hasSession && hasTitle

    /**
     * v3.2-bate15: 次のティックまでの間隔（ミリ秒）。
     *
     * ウィジェットを描き直すとき（画面 ON・バー／歌詞 ON）は歌詞に合わせて
     * 0.25 秒。描き直さず at Music の集計だけを続けるとき（画面 OFF など）は
     * 1 秒にする（0.25 秒間隔で位置を読む必要は無い）。
     */
    fun nextTickDelayMs(progressTicking: Boolean, lyricsOn: Boolean): Long =
        if (progressTicking && lyricsOn) LYRIC_TICK_MS else TICK_MS
}
