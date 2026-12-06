package com.musicwidget.app

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.min

/**
 * v2.2-beta メイン画面。
 *
 *  見出し（通知アクセスの状態）→ ライブプレビュー → サイズチップ（1×2〜2×4）
 *  → 曲名カード → 選んでいるデザインの設定カード（アコーディオン）
 *
 * 画面下には [FloatingIsland] が浮かぶ（設定画面では出さない）。
 */
@Composable
fun MainScreen(state: AppState) {
    val context = LocalContext.current
    val look = remember(state.revision, state.style) { Look.read(context) }
    // 開いているアコーディオンとスクロール位置は AppState に持たせてある
    // （設定に入って戻っても、見ていた場所のまま）。
    val expanded = state.expandedCards
    val toggle: (String) -> Unit = { state.toggleCard(it) }

    // v3.1.2: 右上のチップから開くダイアログ。
    //  - 新しい版あり → 更新のお知らせ（GitHub を開く）
    //  - 最新版 / 取得失敗 → いまのバージョンと「もう一度確認」
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showVersionDialog by remember { mutableStateOf(false) }

    // v3.1.3: ウィジェットの「更新あり」ドットから開かれたときは、そのまま
    // 更新の確認ダイアログを出す（結果がまだなら「確認しています…」から
    // 自動で内容に切り替わる）。合図は一度読んだら消す。
    LaunchedEffect(state.openUpdateOnLaunch) {
        if (state.openUpdateOnLaunch) {
            if (state.update != null) showUpdateDialog = true else showVersionDialog = true
            state.consumeUpdateDialogRequest()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(state.mainScroll)
            // v3.1-beta10: 一番下の「バージョン」が下部のピルナビ（One UI /
            // Material 3）に半分隠れていた。スクロールの余白を 132 → 196dp に
            // 広げ、最後の行がバーの上に余裕で収まるようにした。
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 196.dp)
    ) {
        Header(
            state = state,
            onVersionClick = {
                if (state.update != null) showUpdateDialog = true else showVersionDialog = true
            }
        )
        PreviewSection(state, look)
        SizeRow(state)
        TitleCard(state, look, expanded = "text" in expanded) { toggle("text") }

        // v2.1-beta3.0.3: One UI ↔ Material 3 の切替は「リストがパッと入れ替わる」
        // のではなく、切替の向きに合わせて左右からすべり込み＋フェードする。
        // 高さの差は SizeTransform がバネで伸び縮みさせる。
        AnimatedContent(
            targetState = state.style,
            transitionSpec = {
                val forward = targetState == WidgetUpdater.Style.M3
                val enterFrom: (Int) -> Int = { if (forward) it / 4 else -it / 4 }
                val exitTo: (Int) -> Int = { if (forward) -it / 4 else it / 4 }
                val enter = slideInHorizontally(
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f),
                    initialOffsetX = enterFrom
                ) + fadeIn(spring(dampingRatio = 1f, stiffness = 700f))
                val exit = slideOutHorizontally(
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                    targetOffsetX = exitTo
                ) + fadeOut(spring(dampingRatio = 1f, stiffness = 900f))
                (enter togetherWith exit).using(
                    SizeTransform(clip = true) { _, _ ->
                        spring(dampingRatio = 0.85f, stiffness = 320f)
                    }
                )
            },
            label = "styleSwitch"
        ) { style ->
            if (style == WidgetUpdater.Style.ONE_UI) {
                Column {
                    BackgroundCard(state, look, expanded = "bg" in expanded) { toggle("bg") }
                    GlassCard(state, look, expanded = "glass" in expanded) { toggle("glass") }
                }
            } else {
                // v3.1-beta10: 選んでいるデザインで**実際に効く設定だけ**を出す。
                // 円形・円形（丸ジャケ）・レコードは枠・ジャケ写・ボタンの形を
                // 描画側が決めるので隠し、背景色は標準だけに出す（ほかの
                // スタイルは背景を自分で決める）。サイズで標準に落ちる
                // スタイル（レコードを 1×X で選んだときなど）は、実際に描く
                // 標準の項目を出す。
                val design = M3Design.resolve(
                    look.design,
                    previewWidthDp(state),
                    state.sizeIndex >= 3
                )
                Column {
                    M3DesignCard(state, look, expanded = "m3design" in expanded) { toggle("m3design") }
                    M3ColorCard(state, look, expanded = "m3color" in expanded) { toggle("m3color") }
                    if (M3Design.showsBackground(design)) {
                        M3BackgroundCard(state, look, expanded = "m3bg" in expanded) { toggle("m3bg") }
                    }
                    if (M3Design.showsShapeSettings(design)) {
                        M3ContainerCard(state, look, expanded = "m3frame" in expanded) { toggle("m3frame") }
                        M3ArtCard(state, look, expanded = "m3art" in expanded) { toggle("m3art") }
                        M3ButtonCard(state, look, expanded = "m3button" in expanded) { toggle("m3button") }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringRes(R.string.settings_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, top = 8.dp)
        )
    }

    val available = state.update
    if (showUpdateDialog && available != null) {
        UpdateAvailableDialog(
            update = available,
            currentVersion = BuildConfig.VERSION_NAME,
            onDismiss = { showUpdateDialog = false }
        )
    }
    if (showVersionDialog) {
        VersionInfoDialog(
            state = state,
            onOpenUpdate = {
                showVersionDialog = false
                showUpdateDialog = true
            },
            onDismiss = { showVersionDialog = false }
        )
    }
}

// ------------------------------------------------------------ 更新ダイアログ --

/** v3.1.2: 「新しいバージョン vX が利用可能です」＋リリースノートの概要。 */
@Composable
private fun UpdateAvailableDialog(
    update: UpdateInfo,
    currentVersion: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val summary = remember(update.body) { UpdateChecker.summary(update.body) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringRes(R.string.update_available_title, update.versionName),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringRes(R.string.update_available_current, currentVersion),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (summary.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // リリースページはブラウザで開く（アプリ内では何もダウンロードしない）。
                val opened = runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.htmlUrl)))
                }.isSuccess
                if (!opened) {
                    Toast.makeText(context, R.string.update_open_failed, Toast.LENGTH_SHORT).show()
                }
                onDismiss()
            }) {
                Text(stringRes(R.string.update_open_github))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(R.string.update_close))
            }
        }
    )
}

/** v3.1.2: 最新版のとき・確認できなかったときに出す、いまのバージョンのダイアログ。 */
@Composable
private fun VersionInfoDialog(
    state: AppState,
    onOpenUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    val update = state.update
    // 確認中に結果が出たら「更新があります」に切り替わる（そのまま押せる）。
    if (update != null) {
        LaunchedEffect(Unit) { onOpenUpdate() }
        return
    }
    val checking = state.updateChecking
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringRes(R.string.status_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                when {
                    checking -> stringRes(R.string.update_checking)
                    state.updateCheckFailed -> stringRes(R.string.update_check_failed)
                    else -> stringRes(R.string.update_latest)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(
                onClick = { state.checkForUpdates() },
                enabled = !checking
            ) {
                Text(stringRes(R.string.update_check_again))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(R.string.update_close))
            }
        }
    )
}

// ------------------------------------------------------------------- 見出し --

@Composable
private fun Header(
    state: AppState,
    onVersionClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringRes(R.string.screen_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                stringRes(R.string.app_name),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // v3.1.2: 未許可なら従来どおり「未許可」（押すと許可画面へ）。
        // 許可済みなら、その場所をバージョン（または「更新があります」）にする。
        if (state.granted) {
            VersionPill(
                versionName = BuildConfig.VERSION_NAME,
                hasUpdate = state.update != null,
                onClick = onVersionClick
            )
        } else {
            StatusPill(granted = false, onClick = { state.open(Route.PREPARE) })
        }
    }
}

// --------------------------------------------------------------- プレビュー --

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewSection(state: AppState, look: Look) {
    val context = LocalContext.current
    // v2.1-beta5: 設定は SharedPreferences にあるので Compose は値の変化を知らない。
    // ここで revision を **直接読む** ことで、どの設定が変わってもこの節が
    // 作り直され、下の AndroidView の update / render が必ず走る
    // （これまでは style と sizeIndex しか見ておらず、色や枠や背景の変更が
    //   ライブプレビューに届いていなかった）。
    val revision = state.revision
    val screenW = LocalConfiguration.current.screenWidthDp.toFloat()
    val spec = remember(state.style, state.sizeIndex) {
        WidgetUpdater.previewSpec(context, state.style, state.sizeIndex)
    }
    // 画面幅に収める（最大 1.0）うえで、v2.1 と同じ 0.82 倍のコンパクト表示。
    val fit = min(1f, (screenW - 56f) / spec.widthDp)
    val targetScale = fit * 0.82f
    // 枠の幅と高さを両方バネで動かす。片方だけ動かすと、縦横比の違うサイズ
    // （1×2 → 2×4 など）で枠が一瞬いびつに伸びてしまうため。
    // 中身は「両方に収まる倍率」で描くので、動いている途中でもはみ出さない。
    val frameHeight by animateDpAsState(
        targetValue = (spec.heightDp * targetScale).dp,
        animationSpec = ExpressiveMotion.slowSpatialSpec(),
        label = "previewFrameHeight"
    )
    val frameWidth by animateDpAsState(
        targetValue = (spec.widthDp * targetScale).dp,
        animationSpec = ExpressiveMotion.slowSpatialSpec(),
        label = "previewFrameWidth"
    )
    // 0 除算で無限大のサイズになると Compose 自体が落ちるので、必ず正の値にする。
    val contentScale = min(
        frameWidth.value / spec.widthDp.coerceAtLeast(1f),
        frameHeight.value / spec.heightDp.coerceAtLeast(1f)
    ).coerceIn(0.01f, 4f)

    Box(
        Modifier
            .fillMaxWidth()
            .height(frameHeight)
            .padding(top = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        // AndroidView 自体を縮小後の大きさにして、はみ出した子だけを
        // ホスト側で拡大率を掛けて描く（タップ範囲がプレビューに重ならない）。
        //
        // v2.1-beta3.0.1: プレビューの組み立て（レイアウトの inflate・背景の
        // ビットマップ）は落ちやすい。ここで例外が出ても **アプリ全体は落とさず**、
        // プレビューだけをエラー表示に差し替える。
        AndroidView(
            factory = { ctx ->
                try {
                    WidgetPreviewView(ctx)
                } catch (t: Throwable) {
                    WidgetPreviewFallback(ctx, t)
                }
            },
            update = { view ->
                if (view is WidgetPreviewView) {
                    try {
                        view.render(
                            style = state.style,
                            index = state.sizeIndex,
                            alphaOverride = state.liveAlpha,
                            scale = contentScale,
                            revision = revision,
                            saturationOverride = state.liveSaturationPercent,
                            densityOverride = state.liveAlphaPercent
                        )
                    } catch (t: Throwable) {
                        view.showError(t)
                    }
                }
            },
            onRelease = { view -> (view as? WidgetPreviewView)?.dispose() },
            modifier = Modifier.size(frameWidth.coerceAtLeast(1.dp), frameHeight.coerceAtLeast(1.dp))
        )
    }
}

// -------------------------------------------------------------- サイズ切替 --

@Composable
private fun SizeRow(state: AppState) {
    val labels = listOf(
        R.string.size_1x2, R.string.size_1x3, R.string.size_1x4,
        R.string.size_2x2, R.string.size_2x3, R.string.size_2x4
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { index, label ->
            SizeChip(
                label = stringRes(label),
                selected = state.sizeIndex == index,
                onClick = { state.setSize(index) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

// ------------------------------------------------------------------- 曲名 --

@Composable
private fun TitleCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    val lines = if (look.lines == 2) stringRes(R.string.title_lines_2) else stringRes(R.string.title_lines_1)
    val artist = stringRes(if (look.artist) R.string.artist_on_short else R.string.artist_off_short)
    val progress = stringRes(if (look.progress) R.string.progress_on_short else R.string.progress_off_short)
    ExpandableCard(
        title = stringRes(R.string.text_section_label),
        summary = "$lines ・ $artist ・ $progress",
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            options = listOf(
                SegmentOption("1", stringRes(R.string.title_lines_1)),
                SegmentOption("2", stringRes(R.string.title_lines_2))
            ),
            selected = look.lines.toString(),
            onSelect = { state.setLines(it.toIntOrNull() ?: 1) }
        )
        SwitchRow(
            label = stringRes(R.string.artist_label),
            checked = look.artist,
            onCheckedChange = { state.setShowArtist(it) }
        )
        // v2.1-beta5: 曲の進み具合の極細バー。One UI / Material 3 の両方に出る。
        SwitchRow(
            label = stringRes(R.string.progress_label),
            checked = look.progress,
            onCheckedChange = { state.setShowProgress(it) },
            hint = stringRes(R.string.progress_hint)
        )
    }
}

// ------------------------------------------------------------- One UI: 背景 --

@Composable
private fun BackgroundCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    val alphaText = state.liveAlphaPercent?.let { "$it%" }
        ?: stringRes(R.string.alpha_value_format, look.alpha)
    val saturationPercent = state.liveSaturationPercent ?: look.saturation
    val saturationText = stringRes(R.string.alpha_value_format, saturationPercent)
    val summary = buildString {
        append(if (look.bgAlbum) stringRes(R.string.bg_album) else stringRes(R.string.bg_standard))
        append(" ・ ").append(alphaText)
        if (look.bgAlbum) append(" ・ ").append(saturationText)
    }

    ExpandableCard(
        title = stringRes(R.string.bg_label),
        summary = summary,
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            options = listOf(
                SegmentOption(
                    WidgetPrefs.BG_TRANSLUCENT,
                    stringRes(R.string.bg_standard),
                    leading = { StandardSwatch() }
                ),
                SegmentOption(
                    WidgetPrefs.BG_ALBUM,
                    stringRes(R.string.bg_album),
                    leading = { AlbumSwatch() }
                )
            ),
            selected = look.bgMode,
            onSelect = { state.setBgMode(it) }
        )
        Spacer(Modifier.height(10.dp))
        LabeledSlider(
            label = stringRes(R.string.alpha_label),
            value = state.liveAlphaPercent ?: look.alpha,
            valueText = alphaText,
            onChange = { percent ->
                state.touchPreview(WidgetPrefs.alphaForPercent(percent), percent)
            },
            onChangeFinished = { percent -> state.setAlpha(percent) },
            // v3.1-beta4: 100% を超えて 300% まで。
            range = WidgetPrefs.ALPHA_RANGE
        )
        Text(
            stringRes(R.string.bg_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 2.dp)
        )
        // v2.1-beta5: ジャケ写ぼかしの彩度（0% = モノクロ、300% = ビビッド）。
        if (look.bgAlbum) {
            Spacer(Modifier.height(12.dp))
            LabeledSlider(
                label = stringRes(R.string.saturation_label),
                value = saturationPercent,
                valueText = saturationText,
                onChange = { percent -> state.touchSaturation(percent) },
                onChangeFinished = { percent -> state.setSaturation(percent) },
                range = WidgetPrefs.SATURATION_RANGE
            )
            Text(
                stringRes(R.string.saturation_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 2.dp)
            )
        }
        // v2.1-beta3.0.4: グラデーションのスイッチは廃止（ベタ塗り / ジャケ写ぼかしの2択）。
    }
}

// ------------------------------------------------------- One UI: ガラス --

@Composable
private fun GlassCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    val summary = state.glassSummary() +
        (if (look.rim && look.glassTexture == GlassStyle.TEXTURE_GLASS) {
            " ・ " + stringRes(R.string.glass_rim_label)
        } else {
            ""
        })
    ExpandableCard(
        title = stringRes(R.string.one_ui_glass_label),
        summary = summary,
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        // v2.1-beta3.0.4: 「質感」×「色」の2段。
        // 以前の「自動 / フラット / 黒ガラス / 白ガラス」の4択は、フラットの
        // 色が選べなかった。ここではガラスでもフラットでも「自動 / 黒 / 白」が
        // 選べる（自動は端末のライト / ダークに追従）。
        Text(
            stringRes(R.string.glass_texture_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 4.dp)
        )
        SegmentGroup(
            options = listOf(
                SegmentOption(
                    GlassStyle.TEXTURE_GLASS,
                    stringRes(R.string.glass_texture_glass),
                    caption = stringRes(R.string.glass_texture_glass_hint),
                    leading = {
                        GlassSwatch(
                            Brush.linearGradient(listOf(Color(0x66FFFFFF), Color(0x22FFFFFF))),
                            ring = true
                        )
                    }
                ),
                SegmentOption(
                    GlassStyle.TEXTURE_FLAT,
                    stringRes(R.string.glass_texture_flat),
                    caption = stringRes(R.string.glass_texture_flat_hint),
                    leading = { GlassSwatch(Brush.linearGradient(listOf(Color(0xFFE9EAEE), Color(0xFFCFD2D8)))) }
                )
            ),
            selected = look.glassTexture,
            onSelect = { state.setGlassTexture(it) }
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringRes(R.string.glass_tone_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)
        )
        SegmentGroup(
            options = listOf(
                SegmentOption(
                    GlassStyle.TONE_AUTO,
                    stringRes(R.string.glass_auto),
                    leading = { GlassSwatch(Brush.linearGradient(listOf(Color(0xFF2A2B31), Color(0xFFF2F3F5))), ring = true) }
                ),
                SegmentOption(
                    GlassStyle.TONE_BLACK,
                    stringRes(R.string.tone_black),
                    leading = { GlassSwatch(Brush.linearGradient(listOf(Color(0xFF3A3D44), Color(0xFF14151A))), ring = true) }
                ),
                SegmentOption(
                    GlassStyle.TONE_WHITE,
                    stringRes(R.string.tone_white),
                    leading = { GlassSwatch(Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFD9DCE2))), ring = true) }
                )
            ),
            selected = look.glassTone,
            onSelect = { state.setOneUiTone(it) }
        )
        if (look.glassTexture == GlassStyle.TEXTURE_GLASS) {
            Spacer(Modifier.height(4.dp))
            SwitchRow(
                label = stringRes(R.string.glass_rim_label),
                checked = look.rim,
                onCheckedChange = { state.setRim(it) }
            )
        }
    }
}

// ------------------------------------------------------------ Material 3 --

@Composable
private fun M3ColorCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    ExpandableCard(
        title = stringRes(R.string.m3_color_label),
        summary = state.m3ColorLabel(look.m3Color),
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            options = listOf(
                SegmentOption(M3Style.COLOR_DYNAMIC, stringRes(R.string.m3_color_dynamic), leading = { M3Swatch(M3Style.COLOR_DYNAMIC) }),
                SegmentOption(M3Style.COLOR_AUTO, stringRes(R.string.m3_color_auto), leading = { M3Swatch(M3Style.COLOR_AUTO) }),
                SegmentOption(M3Style.COLOR_ALBUM, stringRes(R.string.m3_color_album), leading = { M3Swatch(M3Style.COLOR_ALBUM) }),
                SegmentOption(M3Style.COLOR_DARK, stringRes(R.string.m3_color_dark), leading = { M3Swatch(M3Style.COLOR_DARK) }),
                SegmentOption(M3Style.COLOR_LIGHT, stringRes(R.string.m3_color_light), leading = { M3Swatch(M3Style.COLOR_LIGHT) })
            ),
            selected = look.m3Color,
            onSelect = { state.setM3Color(it) }
        )
    }
}

@Composable
private fun M3ContainerCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    ExpandableCard(
        title = stringRes(R.string.m3_container_label),
        summary = state.m3ContainerLabel(look.m3Container),
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            // v3.1-beta1: 3つの選択肢を カプセル → ラウンデッド → スクエア の順に統一。
            options = listOf(
                SegmentOption(M3Style.CONTAINER_PILL, stringRes(R.string.m3_container_pill), leading = { ShapeIcon(R.drawable.ic_menu_frame_pill) }),
                SegmentOption(M3Style.CONTAINER_CARD, stringRes(R.string.m3_container_card), leading = { ShapeIcon(R.drawable.ic_menu_frame_card) }),
                SegmentOption(M3Style.CONTAINER_SQUARE, stringRes(R.string.m3_container_square), leading = { ShapeIcon(R.drawable.ic_menu_frame_square) })
            ),
            selected = look.m3Container,
            onSelect = { state.setM3Container(it) }
        )
    }
}

@Composable
private fun M3ArtCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    ExpandableCard(
        title = stringRes(R.string.m3_art_label),
        summary = state.m3ArtLabel(look.m3Art),
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            options = listOf(
                SegmentOption(M3Style.ART_CIRCLE, stringRes(R.string.m3_art_circle), leading = { ShapeIcon(R.drawable.ic_menu_shape_circle) }),
                SegmentOption(M3Style.ART_SQUIRCLE, stringRes(R.string.m3_art_squircle), leading = { ShapeIcon(R.drawable.ic_menu_shape_round) }),
                SegmentOption(M3Style.ART_SQUARE, stringRes(R.string.m3_art_square), leading = { ShapeIcon(R.drawable.ic_menu_shape_square) }),
                SegmentOption(M3Style.ART_SCALLOP, stringRes(R.string.m3_art_scallop), leading = { ShapeIcon(R.drawable.ic_menu_shape_scallop) })
            ),
            selected = look.m3Art,
            onSelect = { state.setM3Art(it) }
        )
    }
}

@Composable
private fun M3ButtonCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    ExpandableCard(
        title = stringRes(R.string.m3_button_label),
        summary = state.m3ButtonLabel(look.m3Button),
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            options = listOf(
                SegmentOption(M3Style.BUTTON_CIRCLE, stringRes(R.string.m3_button_circle), leading = { ShapeIcon(R.drawable.ic_menu_shape_circle) }),
                SegmentOption(M3Style.BUTTON_ROUND, stringRes(R.string.m3_button_round), leading = { ShapeIcon(R.drawable.ic_menu_shape_round) }),
                SegmentOption(M3Style.BUTTON_SQUARE, stringRes(R.string.m3_button_square), leading = { ShapeIcon(R.drawable.ic_menu_shape_square) }),
                SegmentOption(M3Style.BUTTON_SCALLOP, stringRes(R.string.m3_button_scallop), leading = { ShapeIcon(R.drawable.ic_menu_shape_scallop) })
            ),
            selected = look.m3Button,
            onSelect = { state.setM3Button(it) }
        )
    }
}

// ------------------------------------------------- v3.1 M3: スタイル選択 --

@Composable
private fun M3DesignCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    ExpandableCard(
        title = stringRes(R.string.m3_design_label),
        summary = state.m3DesignLabel(look.design),
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            options = listOf(
                SegmentOption(M3Design.CLASSIC, stringRes(R.string.design_classic),
                    caption = stringRes(R.string.design_classic_hint)),
                SegmentOption(M3Design.BLUR1, stringRes(R.string.design_blur1),
                    caption = stringRes(R.string.design_blur1_hint)),
                SegmentOption(M3Design.TWOTONE, stringRes(R.string.design_twotone),
                    caption = stringRes(R.string.design_twotone_hint)),
                SegmentOption(M3Design.CIRCLE, stringRes(R.string.design_circle),
                    caption = stringRes(R.string.design_circle_hint)),
                SegmentOption(M3Design.CIRCLE_ART, stringRes(R.string.design_circle_art),
                    caption = stringRes(R.string.design_circle_art_hint)),
                SegmentOption(M3Design.VINYL, stringRes(R.string.design_vinyl),
                    caption = stringRes(R.string.design_vinyl_hint))
            ),
            selected = look.design,
            onSelect = { state.setM3Design(it) }
        )
        // 2×2 以外ではレコードは標準に落ちるので、そのことを書いておく。
        if (!M3Design.supports(look.design, previewWidthDp(state), state.sizeIndex >= 3)) {
            Text(
                stringRes(R.string.design_square_only),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 6.dp)
            )
        }
    }
}

private fun previewWidthDp(state: AppState): Float = when (state.sizeIndex) {
    0, 3 -> 170f
    1, 4 -> 255f
    else -> 340f
}

// --------------------------------------------- v3.1 M3: 背景色ソース --

@Composable
private fun M3BackgroundCard(state: AppState, look: Look, expanded: Boolean, onToggle: () -> Unit) {
    val summary = state.m3BgLabel(look.m3Bg) +
        if (look.m3Bg == M3Background.MANUAL) {
            String.format(" ・ #%06X", look.m3Manual and 0xFFFFFF)
        } else {
            ""
        }
    ExpandableCard(
        title = stringRes(R.string.m3_bg_label),
        summary = summary,
        expanded = expanded,
        onToggle = onToggle,
        modifier = Modifier.padding(top = 10.dp)
    ) {
        SegmentGroup(
            // v3.1-beta11: 「ぼかし背景」（M3Background.BLUR）は外した。
            // 「ぼかし V1」スタイルと同じ見た目になり、選ぶ意味が重複していたため。
            options = listOf(
                SegmentOption(M3Background.DYNAMIC, stringRes(R.string.m3_bg_dynamic),
                    leading = { M3Swatch(M3Style.COLOR_DYNAMIC) }),
                SegmentOption(M3Background.ALBUM, stringRes(R.string.m3_bg_album),
                    leading = { M3Swatch(M3Style.COLOR_ALBUM) }),
                SegmentOption(M3Background.TWOTONE, stringRes(R.string.m3_bg_twotone),
                    leading = { AlbumSwatch() }),
                SegmentOption(M3Background.NONE, stringRes(R.string.m3_bg_none),
                    leading = { GlassSwatch(Brush.linearGradient(listOf(Color(0x22FFFFFF), Color(0x08FFFFFF))), ring = true) }),
                SegmentOption(M3Background.MANUAL, stringRes(R.string.m3_bg_manual),
                    leading = {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape)
                                .background(Color(look.m3Manual))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        )
                    })
            ),
            selected = look.m3Bg,
            onSelect = { state.setM3BgSource(it) }
        )
        Text(
            stringRes(R.string.m3_bg_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 6.dp)
        )

        // 手動カラー: RGB スライダー（動かすたびにプレビューへ反映）。
        if (look.m3Bg == M3Background.MANUAL) {
            val rgb = listOf((look.m3Manual shr 16) and 0xFF, (look.m3Manual shr 8) and 0xFF, look.m3Manual and 0xFF)
            var r by remember(rgb) { mutableIntStateOf(rgb[0]) }
            var g by remember(rgb) { mutableIntStateOf(rgb[1]) }
            var b by remember(rgb) { mutableIntStateOf(rgb[2]) }
            Spacer(Modifier.height(10.dp))
            M3RgbSlider(label = stringRes(R.string.rgb_r), value = r) {
                r = it; state.setM3ManualColor(r, g, b)
            }
            M3RgbSlider(label = stringRes(R.string.rgb_g), value = g) {
                g = it; state.setM3ManualColor(r, g, b)
            }
            M3RgbSlider(label = stringRes(R.string.rgb_b), value = b) {
                b = it; state.setM3ManualColor(r, g, b)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(30.dp).clip(CircleShape)
                        .background(Color(r, g, b))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    String.format("#%02X%02X%02X", r, g, b),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun M3RgbSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                value.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        androidx.compose.material3.Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = 0f..255f,
            steps = 254
        )
    }
}

// ------------------------------------------------------------- 小さな見本 --

@Composable
private fun StandardSwatch() {
    Box(
        Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(7.dp))
    )
}

@Composable
private fun AlbumSwatch() {
    Box(
        Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.tertiary,
                        MaterialTheme.colorScheme.secondary
                    )
                )
            )
    )
}

@Composable
private fun GlassSwatch(brush: Brush, ring: Boolean = false) {
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(brush)
            .then(
                if (ring) Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape) else Modifier
            )
    )
}

@Composable
private fun M3Swatch(kind: String) {
    val scheme = MaterialTheme.colorScheme
    val brush = when (kind) {
        M3Style.COLOR_DYNAMIC -> Brush.sweepGradient(
            listOf(scheme.primary, scheme.tertiary, scheme.secondary, scheme.primary)
        )

        M3Style.COLOR_AUTO -> Brush.linearGradient(listOf(Color(0xFFF2F3F5), Color(0xFF1B1C20)))
        M3Style.COLOR_ALBUM -> Brush.linearGradient(listOf(scheme.primaryContainer, scheme.tertiaryContainer))
        M3Style.COLOR_DARK -> Brush.linearGradient(listOf(Color(0xFF2A2B31), Color(0xFF121316)))
        else -> Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFE6E7EA)))
    }
    Box(Modifier.size(22.dp).clip(CircleShape).background(brush))
}

@Composable
private fun ShapeIcon(res: Int) {
    Icon(
        painter = painterResource(res),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(22.dp)
    )
}

