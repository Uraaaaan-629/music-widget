package com.musicwidget.app

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

/**
 * v2.1-beta3.0.1: 画面はすべて Jetpack Compose + Material 3。
 *
 * Activity は Compose を置くだけの薄い器で、設定の読み書き・ウィジェットの
 * 更新・曲の取り直しは [AppState] が持つ。プレビューは本物のウィジェット
 * レイアウトを [WidgetPreviewView] で描き、Compose が 0.82 倍に縮める。
 *
 * v2.1-beta3 までは `AppCompatActivity` だったが、実機で正常に起動している
 * 決済 Now Bar（nowbar-pay-notifier）と同じ **`ComponentActivity` +
 * `enableEdgeToEdge()`** に揃えた。AppCompat の画面まわりの仕組み
 * （夜間モードの差し替え・動的カラー適用）は Compose 側で完結させている。
 */
class MainActivity : ComponentActivity() {

    private var appState: AppState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 前回落ちていて、まだエラー画面を見ていなければ、それを先に出す。
        // （クラッシュ直後の表示に失敗しても、開き直せば原因が読める）
        if (CrashStore.hasPending(this, BuildConfig.VERSION_NAME)) {
            CrashActivity.launch(this, null)
            finish()
            return
        }

        enableEdgeToEdge()
        setContent {
            val state = remember { AppState(this) }
            appState = state
            // 曲の取り直しやウィジェット更新で失敗しても、画面は落とさない。
            LaunchedEffect(Unit) { runCatching { state.refresh() } }
            AppRoot(state)
        }
    }

    override fun onResume() {
        super.onResume()
        // 通知へのアクセスの許可から戻ってきたとき、いまの曲に追いつく。
        runCatching { appState?.refresh() }
            .onFailure { Log.w("MainActivity", "refresh failed", it) }
    }
}
