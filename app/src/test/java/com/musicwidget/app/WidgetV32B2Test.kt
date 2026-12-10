package com.musicwidget.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.session.PlaybackState
import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * v3.2-bate2（2026-12-06 の実機動画フィードバック）で直したもの。
 *
 *  - 「歌詞が固まる」= 再生位置の基準時刻を「いま」にしていたバグ
 *  - 歌詞の 0.25 秒監視と、行が変わった瞬間だけ描き直すためのキー
 *  - 歌詞のタイミング微調整（-2.0〜+2.0 秒）
 *  - 段階クロスフェードの連打キャンセル / 標準フェードの交互フレーム
 *  - 彩度の落とし込み（[SaturationTest]）
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WidgetV32B2Test {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun resetSingletons() {
        WidgetPrefs.reset(context)
        NowPlaying.reset()
    }

    // ------------------------------------------- 再生位置の基準時刻（固まり） --

    @Test
    fun positionBaseUsesTheSessionUpdateTime() {
        // 5.0 秒の位置を「2.0 秒前に書いた」セッション → 基準は 2.0 秒前。
        assertEquals(8_000L, ProgressSync.positionBase(10_000L, 8_000L))
    }

    @Test
    fun positionBaseFallsBackToNowWhenUnknownOrBroken() {
        assertEquals(10_000L, ProgressSync.positionBase(10_000L, 0L))
        assertEquals(10_000L, ProgressSync.positionBase(10_000L, -5L))
        // 未来の時刻（別の時刻系）は使わない。
        assertEquals(10_000L, ProgressSync.positionBase(10_000L, 99_000L))
        // あまりに古い値（壊れた値）も使わない。
        assertEquals(
            10_000L,
            ProgressSync.positionBase(10_000L, 10_000L - 7 * 60 * 60 * 1000L)
        )
    }

    @Test
    fun playbackStatePositionKeepsAdvancingBetweenSessionUpdates() {
        WidgetPrefs.setShowLyrics(context, false)
        // Robolectric の時計は 100ms から始まり止まっているので、少し進めておく
        // （updateTime が 0 以下にならないように）。
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        val now = SystemClock.elapsedRealtime()
        // 5.0 秒の位置を 3.0 秒前に書いた状態（セッションはまだ更新していない）。
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 5_000L, 1f, now - 3_000L)
                .build()
        )
        // bate1 までは「いま」を基準にしていたので 5.0 秒のまま固まっていた。
        val position = NowPlaying.positionNow()
        assertTrue("position=$position", position in 7_800L..8_400L)
    }

    // ------------------------------------------------------- 歌詞の監視 --//

    @Test
    fun lyricTickIsAQuarterSecond() {
        assertEquals(250L, ProgressSync.LYRIC_TICK_MS)
        // バーは従来どおり 1秒。
        assertEquals(1_000L, ProgressSync.TICK_MS)
    }

    @Test
    fun lineKeyChangesOnlyWhenTheLineChanges() {
        WidgetPrefs.setShowLyrics(context, true)
        NowPlaying.title = "夜に駆ける"
        NowPlaying.artist = "YOASOBI"
        LyricsRepository.save(
            context, "夜に駆ける", "YOASOBI",
            """
                [00:00.00]沈むように溶けてゆくように
                [00:04.00]二人だけの空が広がる
                [00:08.00]「闘う」とか「逃げる」とか
            """.trimIndent()
        )
        setPosition(0L)
        val first = LyricsRepository.lineKey(context)
        assertNotNull(first)
        // 0 → 3.9 秒は同じ行（キーも同じ = 描き直さない）。
        setPosition(3_900L)
        assertEquals(first, LyricsRepository.lineKey(context))
        // 4.0 秒で次の行（キーが変わる = その瞬間だけ描き直す）。
        setPosition(4_000L)
        assertNotEquals(first, LyricsRepository.lineKey(context))
    }

    // --------------------------------------------- タイミング微調整（±2.0 秒） --

    @Test
    fun lyricOffsetDefaultsToZeroAndClamps() {
        WidgetPrefs.reset(context)
        assertEquals(0, WidgetPrefs.lyricOffsetTenths(context))
        assertEquals(0L, WidgetPrefs.lyricOffsetMs(context))

        WidgetPrefs.setLyricOffsetTenths(context, -14)
        assertEquals(-14, WidgetPrefs.lyricOffsetTenths(context))
        assertEquals(-1_400L, WidgetPrefs.lyricOffsetMs(context))

        WidgetPrefs.setLyricOffsetTenths(context, 99)
        assertEquals(20, WidgetPrefs.lyricOffsetTenths(context))
        WidgetPrefs.setLyricOffsetTenths(context, -99)
        assertEquals(-20, WidgetPrefs.lyricOffsetTenths(context))
    }

    @Test
    fun negativeOffsetShowsTheNextLineEarlier() {
        WidgetPrefs.setShowLyrics(context, true)
        NowPlaying.title = "テスト曲"
        NowPlaying.artist = "テスト"
        LyricsRepository.save(
            context, "テスト曲", "テスト",
            """
                [00:00.00]いちばん目
                [00:01.00]にばん目
                [00:02.00]さんばん目
            """.trimIndent()
        )
        setPosition(0L)

        val plain = LyricsRepository.currentWindow(context, 3)
        assertEquals("いちばん目", plain?.current)

        // −1.5 秒 = 歌詞を 1.5 秒「早く」出す（0 秒地点でも 1.5 秒先の行）。
        WidgetPrefs.setLyricOffsetTenths(context, -15)
        val early = LyricsRepository.currentWindow(context, 3)
        assertEquals("にばん目", early?.current)
        assertEquals("さんばん目", early?.next)

        // ＋1.0 秒 = 歌詞を 1.0 秒「遅く」出す（1.5 秒地点でも 0.5 秒前の行）。
        WidgetPrefs.setLyricOffsetTenths(context, 10)
        setPosition(1_500L)
        val late = LyricsRepository.currentWindow(context, 3)
        assertEquals("いちばん目", late?.current)
    }

    @Test
    fun reloadingLyricsPicksUpTheNewCache() {
        WidgetPrefs.setShowLyrics(context, true)
        NowPlaying.title = "入れ替え"
        NowPlaying.artist = "テスト"
        LyricsRepository.save(context, "入れ替え", "テスト", "[00:00.00]古い歌詞")
        assertEquals("古い歌詞", LyricsRepository.currentWindow(context, 3)?.current)
        // 同じ曲で保存し直したら、メモリのキャッシュも入れ替わる。
        LyricsRepository.save(context, "入れ替え", "テスト", "[00:00.00]新しい歌詞")
        assertEquals("新しい歌詞", LyricsRepository.currentWindow(context, 3)?.current)
    }

    // ---------------------------------------------------- 標準フェード --//

    @Test
    fun fadeFramesAlternateBetweenAAndB() {
        val key = "ONE_UI|255.0x165.0"
        // 初期表示は A（0）。次は B、その次は A…と交互に切り替える。
        assertEquals(1, WidgetTransition.nextFadeTarget(key))
        assertEquals(0, WidgetTransition.nextFadeTarget(key))
        assertEquals(1, WidgetTransition.nextFadeTarget(key))
    }

    @Test
    fun fadeIsActiveOnlyRightAfterItIsShown() {
        WidgetTransition.markFadeShown(context)
        assertTrue(WidgetTransition.isFadeActive())
    }

    // v3.2-bate5: 段階クロスフェードは廃止（フェード ON/OFF + 速さだけ）。
    // ------------------------------------------------------------ helpers --

    /** 再生位置を [positionMs] に固定する（速度 0 = 進まない）。 */
    private fun setPosition(positionMs: Long) {
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, positionMs, 0f)
                .build()
        )
    }

    private fun solid(color: Int): Bitmap =
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
}
