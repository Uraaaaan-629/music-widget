package com.musicwidget.app

import android.os.Handler

/**
 * v3.2.1: 歌詞・再生バーの更新を「届いたときだけ確定する」ための判断。
 *
 * Galaxy の省電力モードやホーム画面への復帰で、1秒ティッカーの更新が
 * 一時的に失敗すると、以前は「出す行を決めた時点」で確定していたため、
 * 次の行が来るまで同じ行が送り直されず、歌詞が止まって見えた。
 *
 * ここには Android に依存しない判断だけを置き、単体テストで
 *  - 更新が届かなかったときは行を進めない（次のティックで同じ行を再要求）
 *  - 再試行の回数・間隔に上限がある
 *  - フェードのタイムアウト後の送り直しにも上限がある
 *  - 省電力モードの ON / OFF ではティッカーを止めない（検知して再開するだけ）
 * を確かめられるようにする。実際の送信は [WidgetUpdater] が行う。
 */
internal object PlaybackUpdatePolicy {

    /** 1回の要求で連続して再試行する回数。 */
    const val MAX_PROGRESS_RETRIES = 3

    /** 再試行の間隔の基準（1回目 300ms、以降 1秒ずつ増やす）。 */
    const val BASE_RETRY_MS = 300L

    /** フェードが終わらずにタイムアウトしたとき、保留の歌詞を送り直す上限。 */
    const val MAX_FADE_TIMEOUT_REQUEUE = 2

    /** 再試行してよい回数か（[attempt] は 1 から）。 */
    fun shouldRetry(attempt: Int): Boolean = attempt in 1..MAX_PROGRESS_RETRIES

    /** 再試行までの待ち時間（ミリ秒）。短時間の連打にならないよう増やす。 */
    fun retryDelayMs(attempt: Int): Long =
        BASE_RETRY_MS * attempt.coerceIn(1, MAX_PROGRESS_RETRIES)

    /**
     * 更新が届いたときだけ「出した行」を進める。
     *
     * 届かなかった（false）・行が無い（null）ときは、前の値をそのまま返す。
     * これで次のティックが同じ行をもう一度要求する。
     */
    fun committedLineKey(previous: String?, attempted: String?, delivered: Boolean): String? =
        if (delivered && attempted != null) attempted else previous

    /** フェードのタイムアウト後に、保留中の歌詞を送り直すか（上限付き）。 */
    fun shouldRequeueAfterFadeTimeout(round: Int): Boolean =
        round in 1..MAX_FADE_TIMEOUT_REQUEUE

    /**
     * 1秒ティッカーを回すか。
     *
     * 省電力モードかどうかは **条件にしない**。省電力でも再生中なら、
     * 位置を合わせ直して歌詞・バーを更新する（止めない）。
     */
    fun shouldTickProgress(
        playing: Boolean,
        hasSession: Boolean,
        progressOrLyricsOn: Boolean,
        interactive: Boolean,
        hasPlacedWidgets: Boolean
    ): Boolean = ProgressSync.shouldTick(
        playing = playing && hasSession,
        showProgress = progressOrLyricsOn,
        interactive = interactive,
        hasPlacedWidgets = hasPlacedWidgets
    )

    /** 画面 OFF でも at Music の集計を続けるか。 */
    fun shouldTickMusicNow(
        atMusicOn: Boolean,
        playing: Boolean,
        hasSession: Boolean,
        hasTitle: Boolean
    ): Boolean = ProgressSync.shouldTrackMusicNow(atMusicOn, playing, hasSession, hasTitle)

    /** サービス破棄後・不要になった後は、次のティックを予約しない。 */
    fun canScheduleNextTick(destroyed: Boolean, needed: Boolean): Boolean = !destroyed && needed
}

/**
 * v3.2.1: 1本だけティックを予約するための小さな入れもの。
 *
 * 画面復帰・省電力切替・サービス再接続で `syncProgressTicker()` が何度呼ばれても、
 * `removeCallbacks` してから1本だけ予約する（多重起動しない）。
 */
internal class TickerScheduler(
    private val handler: Handler,
    private val task: Runnable
) {
    /**
     * 実際に予約する Runnable。走り始めた時点で「予約済み」を下ろす
     * （タスクの中で次のティックを予約し直すため、状態が残らない）。
     */
    private val wrapper = Runnable {
        isScheduled = false
        task.run()
    }

    @Volatile
    var isScheduled: Boolean = false
        private set

    fun schedule(delayMs: Long) {
        handler.removeCallbacks(wrapper)
        handler.postDelayed(wrapper, delayMs)
        isScheduled = true
    }

    fun cancel() {
        handler.removeCallbacks(wrapper)
        isScheduled = false
    }
}
