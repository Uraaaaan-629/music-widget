package com.musicwidget.app

import android.os.Looper
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * v3.1-beta8: アプリ内 M3 プレビューの安定化。
 *
 * beta7 までは「描画依頼を毎回 executor に積み、世代が古い結果は捨てる」作り
 * だったため、ぼかしが遅い端末では最後の1枚が捨てられてプレビューが切り替わら
 * ないことがあった。ここでは
 *  - 1回の render で必ず1枚貼られる
 *  - 続けて設定を変えても、最後の状態が必ず貼られる
 *  - 毎秒の更新（バーだけ）でレイアウトを作り直さない
 * を確かめる。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PreviewStabilityTest {

    private fun settle(view: WidgetPreviewView, timeoutMs: Long = 8_000L) {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            if (view.childCount > 0) {
                // 背景スレッドの post がまだ残っているかもしれないのでもう一度回す。
                Thread.sleep(50)
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            Thread.sleep(30)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun theFirstRenderAlwaysReachesTheScreen() {
        val context = RuntimeEnvironment.getApplication()
        WidgetPrefs.reset(context)
        WidgetPrefs.setM3Design(context, M3Design.CLASSIC)
        val view = WidgetPreviewView(context)
        try {
            view.render(WidgetUpdater.Style.M3, 2, null, 1f, revision = 0)
            settle(view)
            assertTrue("プレビューが貼られていない: ${view.lastError}", view.childCount > 0)
        } finally {
            view.dispose()
        }
    }

    @Test
    fun theLatestSettingsAlwaysWin() {
        val context = RuntimeEnvironment.getApplication()
        WidgetPrefs.reset(context)
        val view = WidgetPreviewView(context)
        try {
            // 連続で設定を変える（beta7 では古い結果が最後に残ることがあった）。
            WidgetPrefs.setM3Design(context, M3Design.CLASSIC)
            view.render(WidgetUpdater.Style.M3, 3, null, 1f, revision = 1)
            WidgetPrefs.setM3Design(context, M3Design.CIRCLE)
            view.render(WidgetUpdater.Style.M3, 3, null, 1f, revision = 2)
            WidgetPrefs.setM3Design(context, M3Design.VINYL)
            view.render(WidgetUpdater.Style.M3, 3, null, 1f, revision = 3)
            settle(view)
            assertTrue("プレビューが貼られていない: ${view.lastError}", view.childCount > 0)
            // 最後のスタイル（レコード）のレイアウトが使われていること。
            val root = view.getChildAt(0)
            assertTrue(
                "last layout=${root.tag}",
                root.tag == R.layout.widget_m3_canvas_round
            )
        } finally {
            view.dispose()
        }
    }

    @Test
    fun progressTicksDoNotRebuildTheLayout() {
        val context = RuntimeEnvironment.getApplication()
        WidgetPrefs.reset(context)
        WidgetPrefs.setM3Design(context, M3Design.CLASSIC)
        WidgetPrefs.setShowProgress(context, true)
        NowPlaying.isPlaying = true
        val view = WidgetPreviewView(context)
        try {
            view.render(WidgetUpdater.Style.M3, 2, null, 1f, revision = 0)
            settle(view)
            val first = view.getChildAt(0)
            assertTrue(view.childCount > 0)
            // 同じ設定でもう一度 render しても、レイアウトは作り直されない。
            view.render(WidgetUpdater.Style.M3, 2, null, 1f, revision = 0)
            settle(view)
            assertTrue(first === view.getChildAt(0))
        } finally {
            view.dispose()
        }
    }
}
