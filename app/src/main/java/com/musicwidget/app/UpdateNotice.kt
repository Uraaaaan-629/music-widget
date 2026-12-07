package com.musicwidget.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * v3.1.1: 「Music Widget v3.1.1 に更新しました」のお知らせ。
 *
 * 本人の「アプデ時に『ーーを更新しました』みたいな画面出ると神」「v3.0→v3.1.1 の
 * 変化を記載してくれるとたすかる 今後は毎アプデ事にね」から。
 *
 * 前回起動したときの versionCode を [WidgetPrefs] に残しておき、今回の
 * [BuildConfig.VERSION_CODE] より小さければ1回だけ出す。出したらすぐ現在の値を
 * 保存するので、同じバージョンでは二度目以降は出ない。新規インストール
 * （設定が1つも保存されていない）では出さない。
 */
object UpdateNotice {

    /**
     * 更新のお知らせを出すか。
     *
     * @param lastSeen 前回起動時の versionCode（未保存は 0）
     * @param current いまの versionCode
     * @param hasStoredSettings このアプリが設定を一度でも保存しているか
     */
    fun shouldShow(lastSeen: Int, current: Int, hasStoredSettings: Boolean): Boolean {
        if (current <= 0) return false
        // 同じ・新しい・戻した（apk を入れ直した等）ときは出さない。
        if (lastSeen >= current) return false
        return lastSeen > 0 || hasStoredSettings
    }
}

/** 起動したときに一度だけ出すダイアログ。AppRoot から呼ぶ。 */
@Composable
fun UpdateNoticeDialog() {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val last = WidgetPrefs.lastSeenVersionCode(context)
        if (UpdateNotice.shouldShow(
                last,
                BuildConfig.VERSION_CODE,
                WidgetPrefs.hasStoredSettings(context)
            )
        ) {
            show = true
            // 出した時点で「見た」として保存する（同じ版では二度と出さない）。
            WidgetPrefs.setLastSeenVersionCode(context, BuildConfig.VERSION_CODE)
        }
    }

    if (!show) return
    AlertDialog(
        onDismissRequest = { show = false },
        title = {
            Text(
                stringRes(R.string.update_dialog_title, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column {
                Text(
                    stringRes(R.string.update_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    stringRes(R.string.update_314_changes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { show = false }) {
                Text(stringRes(R.string.update_dialog_ok))
            }
        }
    )
}

/**
 * v3.1.4: 強制アップデートのお知らせ（キャンセル不可）。
 *
 * リリースノートの `[必須]` / `[min: ...]` が当てはまるときだけ出る。
 *  - 外側をタップしても、戻るキーを押しても閉じない（[onDismissRequest] が何もしない）。
 *  - 閉じるボタンは無く、「アップデートする」でリリースページをブラウザで開く。
 *  - 開いたあともアプリに戻るとこのダイアログが残るので、ついでに設定を
 *    いじって「あとで」とはできない（それが「強制」の意味）。新しい APK を
 *    入れて版が上がれば、条件が外れて自然に消える。
 */
@Composable
fun ForcedUpdateDialog(state: AppState) {
    val context = LocalContext.current
    val forced = state.forcedUpdate ?: return
    AlertDialog(
        // 閉じる道を作らない（タップ外・戻るキーとも無効）。
        onDismissRequest = { },
        title = {
            Text(
                stringRes(R.string.forced_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column {
                Text(
                    stringRes(R.string.forced_body, forced.versionName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    stringRes(R.string.forced_current, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val opened = runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(forced.htmlUrl))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.isSuccess
                if (!opened) {
                    Toast.makeText(context, R.string.update_open_failed, Toast.LENGTH_SHORT).show()
                }
            }) {
                Text(stringRes(R.string.forced_action))
            }
        }
    )
}
