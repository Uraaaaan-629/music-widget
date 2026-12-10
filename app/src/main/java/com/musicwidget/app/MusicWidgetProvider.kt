package com.musicwidget.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * The One UI style home-screen widget (capsule in 1 row, squircle card in 2).
 *
 * All of the drawing (including the chosen background, the capsule / card shape
 * and the per-size layouts One UI reflows during a resize) lives in
 * [WidgetUpdater], so every entry point below goes through the same code.
 */
class MusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        // Re-read the session so a widget added while the listener is not
        // running still shows the current track instead of "Apple Music".
        // v2.1-beta3.0.4: プロセスが切り替わった直後でも、最後に聴いていた曲を
        // 出せるように、先にディスクから戻しておく。
        NowPlaying.refresh(context)
        NowPlaying.restoreLast(context)
        // v3.2-bate14: プロセスが休止・再起動したあとは、メモリ上の歌詞が消えている。
        // 歌詞 ON なら、ここで取り直す（以前は曲が変わるまで出なかった）。
        LyricsRepository.ensure(context)
        for (id in appWidgetIds) {
            WidgetUpdater.update(context, appWidgetManager, id, WidgetUpdater.Style.ONE_UI)
        }
        MusicNotificationListener.requestProgressSync(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        // Android 12+ reflows from the size map inside WidgetUpdater; this is the
        // path that also handles older versions after the user lets go.
        WidgetUpdater.update(
            context,
            appWidgetManager,
            appWidgetId,
            newOptions,
            WidgetUpdater.Style.ONE_UI
        )
    }

    override fun onEnabled(context: Context) {
        NowPlaying.refresh(context)
        NowPlaying.restoreLast(context)
        LyricsRepository.ensure(context)
        WidgetUpdater.updateAll(context)
        MusicNotificationListener.requestProgressSync(context)
    }

    override fun onDisabled(context: Context) {
        // Nothing long-lived to release here: the listener service manages itself.
    }
}
