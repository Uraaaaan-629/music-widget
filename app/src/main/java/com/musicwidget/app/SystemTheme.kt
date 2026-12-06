package com.musicwidget.app

import android.content.Context

/**
 * v2.0-beta3: 端末のダークモード設定。
 *
 * One UI ガラスの「自動」と Material 3 の「自動」は、ここを見て
 * 黒 / 白（ダーク / ライト）を選ぶ。
 *
 * v2.1-beta3.0.1: アプリ側で「ライト固定 / ダーク固定」を選んでいる場合は、
 * その指定を優先する（以前は AppCompat の夜間モードが端末の設定を差し替えて
 * いたが、Compose だけの画面では効かないため、ここ1か所で揃える）。
 * これでアプリの画面とホームのウィジェットの見た目が食い違わない。
 */
object SystemTheme {

    /** ダークモードなら true。 */
    fun isNight(context: Context): Boolean = AppTheme.isNight(context)
}
