package com.musicwidget.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * The Material Design 3 home-screen widget.
 *
 * Same playback data and the same background / opacity preferences as the One
 * UI widget, but a different design: rounded-square art, M3 surface colours
 * (Material You on Android 12+) and an expressive play/pause FAB.
 */
class MaterialMusicWidgetProvider : AppWidgetProvider() {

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
            WidgetUpdater.update(context, appWidgetManager, id, WidgetUpdater.Style.M3)
        }
        MusicNotificationListener.requestProgressSync(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        WidgetUpdater.update(
            context,
            appWidgetManager,
            appWidgetId,
            newOptions,
            WidgetUpdater.Style.M3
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
