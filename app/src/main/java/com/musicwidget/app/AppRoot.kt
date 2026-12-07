package com.musicwidget.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

/**
 * ルート。
 *
 * メイン ⇄ 設定詳細を [ParallaxHost] で重ね、前の画面が少し左へズレて
 * 暗くなりながら次の画面が右からスライドインする。設定画面では下部の島を
 * 隠し、戻る矢印 / 端末の戻るでメインへ戻る。
 *
 * v2.1-beta3.0.3:
 *  設定のサブ画面を閉じたときに「後ろのウィジェット設定の文字が透ける」ため、
 *  各画面を **完全不透明の surface の面** に載せるようにした（下の ParallaxHost）。
 */
@Composable
fun AppRoot(state: AppState) {
    WidgetAppTheme(themeVersion = state.themeVersion) {
        val background = MaterialTheme.colorScheme.surface
        Surface(Modifier.fillMaxSize(), color = background) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
            ) {
                ParallaxHost(
                    route = state.route,
                    background = background,
                    // 設定シートから開いたときはシートが下がりながら詳細が現れるので、
                    // 画面自体はスライドさせない（シートの戻りと二重に動いてガタつく）。
                    instant = state.sheetOpen
                ) { route ->
                    if (route == Route.MAIN) {
                        MainScreen(state)
                    } else {
                        SettingsScreen(state, route)
                    }
                }

                AnimatedVisibility(
                    visible = state.route == Route.MAIN,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn(spring(stiffness = 600f)) +
                        slideInVertically(spring(dampingRatio = 0.7f, stiffness = 420f)) { it / 3 } +
                        scaleIn(
                            initialScale = 0.9f,
                            animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f)
                        ),
                    exit = fadeOut(spring(stiffness = 800f)) +
                        slideOutVertically(spring(dampingRatio = 1f, stiffness = 600f)) { it / 3 } +
                        scaleOut(targetScale = 0.94f, animationSpec = spring(stiffness = 600f))
                ) {
                    FloatingIsland(state)
                }

                SettingsSheet(state)

                // v3.1.4: 強制アップデート（キャンセル不可）。任意の更新のお知らせより先に出す。
                ForcedUpdateDialog(state)

                // v3.1.1: 起動ごとに一度だけ「更新しました」を出す（前回の versionCode と比較）。
                UpdateNoticeDialog()
            }
        }
    }

    BackHandler(enabled = state.sheetOpen || state.route != Route.MAIN) {
        if (state.sheetOpen) state.sheetOpen = false else state.back()
    }
}

/**
 * パララックス横スライド。
 *
 *  - 進む: 前の画面は左へ 24% ズレて少し縮み、黒いスクリムで暗くなる。
 *          次の画面は右 32% から、**完全不透明の surface のまま** 入ってくる。
 *  - 戻る: 逆再生（サブ画面は右へ抜けるが、背景は透けない）。
 *
 * 前の画面に `alpha` をかけていた v2.1-beta3.0.2 までは、透過したぶん
 * 奥のカードや文字が見えて「重なって透ける」ように見えていた。いまは
 * 画面そのものは不透明のまま、上にスクリムを重ねて暗くしている。
 */
@Composable
fun ParallaxHost(
    route: Route,
    background: Color = MaterialTheme.colorScheme.surface,
    instant: Boolean = false,
    content: @Composable (Route) -> Unit
) {
    var current by remember { mutableStateOf(route) }
    var previous by remember { mutableStateOf<Route?>(null) }
    var forward by remember { mutableStateOf(true) }
    val progress = remember { Animatable(1f) }

    LaunchedEffect(route) {
        if (route == current) return@LaunchedEffect
        if (instant) {
            // 設定シートから開いたとき: シートが下がりながら詳細が現れるので、
            // 画面自体はアニメーションさせない（ガタつきの元になる）。
            previous = null
            current = route
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        forward = route.depth >= current.depth
        previous = current
        current = route
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = ExpressiveMotion.parallaxSpec()
        )
        previous = null
    }

    Box(Modifier.fillMaxSize().background(background)) {
        previous?.let { prev ->
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progress.value.coerceIn(0f, 1f)
                        translationX = (if (forward) -1f else 1f) * size.width * 0.24f * p
                        scaleX = 1f - 0.05f * p
                        scaleY = 1f - 0.05f * p
                    }
            ) {
                // 前の画面も不透明の面に載せる（下の背景が透けない）。
                Box(Modifier.fillMaxSize().background(background)) {
                    content(prev)
                }
                // 暗くなるのは前の画面の上に重ねたスクリムだけ。
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.32f * progress.value.coerceIn(0f, 1f) }
                        .background(Color.Black)
                )
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    translationX = (if (forward) 1f else -1f) * size.width * 0.32f * (1f - p)
                }
        ) {
            // 入ってくる画面は最後まで不透明（面の上に載せる）。
            // 透けバグの直し。フェードは「面」にはかけず、中身にだけかけるので、
            // 後ろの画面が透けることはない。
            Box(Modifier.fillMaxSize().background(background)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                ) {
                    content(current)
                }
            }
        }
    }
}
