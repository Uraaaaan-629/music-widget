package com.musicwidget.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * v2.1-beta3: M3 Expressive の部品。
 *
 *  - 押すと 丸 ↔ 角丸四角 にモーフィングするボタン（バネ物理）
 *  - 2dp の隙間で「上端大丸・中・下端大丸」になるセグメントリスト
 *  - スプリングでぬるっと開くアコーディオンカード
 *  - 下部のフローティング島（One UI | Material 3 ＋ ＋ 歯車）
 *
 * バネは ComposeTheme.kt の [ExpressiveMotion]（1.5.0 の MotionScheme.expressive()
 * と同じ値）を使う。material3 1.4.0 では MotionScheme が internal のため。
 */
// ---------------------------------------------------------------- もふボタン --

/**
 * 押している間だけ、丸（50%）↔ 角丸四角（26%）にシェイプモーフィングして
 * ちょっと沈むボタン。[cornerPercent] は普段の角丸（50 = 真円）。
 */
@Composable
fun MorphIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    cornerPercent: Float = 50f,
    pressedCornerPercent: Float = 26f,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateFloatAsState(
        targetValue = if (pressed) pressedCornerPercent else cornerPercent,
        animationSpec = ExpressiveMotion.defaultSpatialSpec(),
        label = "morphCorner"
    )
    // 押すと沈み、離すとバネで少しだけ跳ねて戻る。
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = ExpressiveMotion.pressSpec(),
        label = "morphScale"
    )
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(8.dp, RoundedCornerShape(percent = corner.coerceIn(0f, 50f).toInt()))
            .clip(RoundedCornerShape(percent = corner.coerceIn(0f, 50f).toInt()))
            .background(container)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(size * 0.43f)
        )
    }
}

// -------------------------------------------------------------- フローティング島 --

/** 下部の島の丸ボタンの直径（dp）。 */
private val ISLAND_CIRCLE_DP = 52.dp

/** 選ばれているタブが横に伸びたときの幅（dp）。ラベルが入る大きさ。 */
private val ISLAND_ONE_UI_W_DP = 108.dp
private val ISLAND_M3_W_DP = 122.dp

/**
 * 下部の島。Nowbar Hub の FloatingIsland と同じ形にした。
 *
 * 2026-12-02 本人の「横バネこの前の天気Appみたいにしてくれない？ Nowbar hubみたいな
 * やつね」を受けて、Hub（`nowbar-hub/.../HubRoot.kt` の `FloatingIsland` /
 * `IslandItem`）の作りをそのまま持ってきた:
 *
 *  - 4つの丸（One UI / Material 3 / ＋ / ⚙）を1つの面に並べる
 *  - **選ばれているタブだけ**が横に伸びてラベルが出る（ほかは正円）
 *  - 幅は硬め・高初速のばね（stiffness 700 / dampingRatio 0.64）で、触った瞬間に
 *    スパッと動き出し、最後に小気味よくプルンと弾む
 *  - 押した瞬間だけ（stiffness 800 / dampingRatio 0.60）で 0.92 倍に縮む
 *
 * 選ばれている面の色も Hub と同じ primary / onPrimary。
 *
 * 2026-12-02 本人の追加指定:「Nowbar hubのバネは触って少し経ってから反応するから嫌」。
 * Hub の `StiffnessLow`（200f）は初速が遅く、ワンテンポ遅れて動き出すように感じる
 * ため、天気アプリ（M3 Expressive）のような **即応 + 最後に弾む** 硬いばねに変えた。
 */
@Composable
fun FloatingIsland(state: AppState, modifier: Modifier = Modifier) {
    val m3 = state.style == WidgetUpdater.Style.M3
    Surface(
        modifier = modifier.padding(bottom = 22.dp),
        shape = RoundedCornerShape(34.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shadowElevation = 14.dp
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IslandItem(
                label = "One UI",
                iconRes = R.drawable.ic_m3shape_squircle,
                selected = !m3,
                expandedWidth = ISLAND_ONE_UI_W_DP,
                contentDescription = "One UI"
            ) { state.chooseStyle(WidgetUpdater.Style.ONE_UI) }
            IslandItem(
                label = "Material 3",
                iconRes = R.drawable.ic_m3shape_scallop,
                selected = m3,
                expandedWidth = ISLAND_M3_W_DP,
                contentDescription = "Material 3"
            ) { state.chooseStyle(WidgetUpdater.Style.M3) }
            IslandItem(
                label = null,
                iconRes = R.drawable.ic_add,
                selected = false,
                expandedWidth = ISLAND_CIRCLE_DP,
                contentDescription = state.activity.getString(R.string.cd_add_widget)
            ) { state.pinCurrentWidget() }
            IslandItem(
                label = null,
                iconRes = R.drawable.ic_settings,
                selected = false,
                expandedWidth = ISLAND_CIRCLE_DP,
                contentDescription = state.activity.getString(R.string.cd_open_settings)
            ) { state.sheetOpen = true }
        }
    }
}

/**
 * 島の1項目。選ばれているときだけ [expandedWidth] まで横に伸びて [label] を出す。
 * 幅と押し込みは Hub と同じスプリング。
 */
@Composable
private fun IslandItem(
    label: String?,
    iconRes: Int,
    selected: Boolean,
    expandedWidth: Dp,
    contentDescription: String,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    // 幅はばねで伸縮。硬め（700）・減衰 0.64 の高初速スプリングにして、
    // 触った瞬間にラグなく動き出し、最後に小気味よくプルンと弾んで収まる。
    // （Hub の StiffnessLow=200 は初速が遅く「少し経ってから反応する」と
    //   2026-12-02 に本人から指摘があった。）
    val width by animateDpAsState(
        targetValue = if (selected && label != null) expandedWidth else ISLAND_CIRCLE_DP,
        animationSpec = spring(
            dampingRatio = 0.64f,
            stiffness = 700f
        ),
        label = "islandWidth"
    )
    // 押した瞬間だけ少し縮む。こちらも硬く速いばねで、指に吸い付くように。
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(
            dampingRatio = 0.60f,
            stiffness = 800f
        ),
        label = "islandPress"
    )

    Surface(
        modifier = Modifier
            .width(width)
            .height(ISLAND_CIRCLE_DP)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
        else MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box(contentAlignment = Alignment.Center) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = contentDescription,
                    modifier = Modifier.size(22.dp)
                )
                if (label != null) {
                    AnimatedVisibility(
                        visible = selected,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(120))
                    ) {
                        Row {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------ サイズチップ --

/**
 * 1×2 〜 2×4 のサイズ切替。選ぶとプレビューの枠がスプリングで伸び縮みする。
 */
@Composable
fun SizeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, ExpressiveMotion.pressSpec(), label = "chipScale")
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "chipBg"
    )
    val ink by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "chipInk"
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(32.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = ink
        )
    }
}

// ------------------------------------------------------------- セグメントリスト --

/** セグメントリストの1項目。[leading] は色見本や形の見本。 */
data class SegmentOption(
    val value: String,
    val label: String,
    val caption: String? = null,
    val leading: (@Composable () -> Unit)? = null
)

/**
 * セグメントリストの角丸（dp、topStart / topEnd / bottomStart / bottomEnd）。
 *
 * 上端の行は上だけ大きく（26dp）、下端の行は下だけ大きく、中は 10dp。
 * [inflate] は「選択中」の度合い（0〜1）。選んだ行だけ内側の角が
 * 10dp → 20dp へふくらむ（外側の 26dp はそのまま）。バネで動かすので、
 * 選んだ行が「むにっ」と丸くなる。
 */
internal fun segmentCorners(index: Int, count: Int, inflate: Float): FloatArray {
    val big = 26f
    val small = 10f
    val mid = 20f
    val t = inflate.coerceIn(0f, 1f)
    fun roll(base: Float) = if (base >= mid) base else base + (mid - base) * t
    if (count <= 1) return floatArrayOf(big, big, big, big)
    val top = if (index == 0) big else small
    val bottom = if (index == count - 1) big else small
    return floatArrayOf(roll(top), roll(top), roll(bottom), roll(bottom))
}

/** 上端大丸・中は小丸・下端大丸の形（間は 2dp 空ける）。 */
fun segmentShape(index: Int, count: Int, inflate: Float = 0f): Shape {
    val corners = segmentCorners(index, count, inflate)
    return RoundedCornerShape(
        topStart = corners[0].dp,
        topEnd = corners[1].dp,
        bottomStart = corners[2].dp,
        bottomEnd = corners[3].dp
    )
}

/**
 * M3 Expressive のセグメントリスト。2dp の隙間で区切り、選んだ項目は
 * secondaryContainer で満たしてチェックを出す。
 */
@Composable
fun SegmentGroup(
    options: List<SegmentOption>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { index, option ->
            val isSelected = option.value == selected
            // 選択の変化を 0→1 のバネにして、角丸・背景・チェックの出方をそろえる。
            val morph by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0f,
                animationSpec = ExpressiveMotion.defaultSpatialSpec(),
                label = "segmentMorph"
            )
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val pressScale by animateFloatAsState(
                targetValue = if (pressed) 0.975f else 1f,
                animationSpec = ExpressiveMotion.pressSpec(),
                label = "segmentScale"
            )
            val bg by animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest,
                label = "segmentBg"
            )
            val ink by animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurface,
                label = "segmentInk"
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .clip(segmentShape(index, options.size, morph))
                    .background(bg)
                    .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                        onSelect(option.value)
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                option.leading?.let {
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { it() }
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = ink,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    option.caption?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                // チェックは幅を確保したまま、出るときだけバネでふくらむ
                // （レイアウトが押し出されないので、切り替えがガタつかない）。
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isSelected,
                        enter = androidx.compose.animation.scaleIn(
                            initialScale = 0.3f,
                            animationSpec = ExpressiveMotion.pressSpec()
                        ) + androidx.compose.animation.fadeIn(ExpressiveMotion.fastEffectsSpec()),
                        exit = androidx.compose.animation.scaleOut(
                            targetScale = 0.5f,
                            animationSpec = ExpressiveMotion.fastEffectsSpec()
                        ) + androidx.compose.animation.fadeOut(ExpressiveMotion.fastEffectsSpec())
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------ アコーディオン --

/** スプリングでぬるっと開くカード。閉じているときは今の値を1行で出す。 */
@Composable
fun ExpandableCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    // シェブロンもバネで回す（少し行き過ぎてから戻る）。
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 360f),
        label = "chevron"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.99f else 1f,
        animationSpec = ExpressiveMotion.pressSpec(),
        label = "cardScale"
    )
    Surface(
        // v2.1-beta3.0.3: animateContentSize と AnimatedVisibility の高さアニメーションを
        // 二重にかけていたため、開いた直後に中身が見切れていた。高さを動かすのは
        // AnimatedVisibility ひとつだけにして、外側はそれに追従させる。
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onToggle)
                    .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp).rotate(rotation)
                )
            }
            AnimatedVisibilityCompat(expanded) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 18.dp)) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun AnimatedVisibilityCompat(visible: Boolean, content: @Composable () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 340f),
            expandFrom = Alignment.Top
        ) + fadeIn(ExpressiveMotion.defaultEffectsSpec()),
        exit = shrinkVertically(
            animationSpec = spring(dampingRatio = 0.9f, stiffness = 480f),
            shrinkTowards = Alignment.Top
        ) + fadeOut(ExpressiveMotion.fastEffectsSpec()),
        content = { content() }
    )
}

// ------------------------------------------------------------- 行・スイッチ --

/** ラベル＋スイッチの1行。 */
@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            hint?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 濃さスライダー。0% = 透明、100% = 最大。 */
@Composable
fun LabeledSlider(
    label: String,
    value: Int,
    valueText: String,
    onChange: (Int) -> Unit,
    onChangeFinished: (Int) -> Unit,
    modifier: Modifier = Modifier,
    range: IntRange = 0..100
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            onValueChangeFinished = { onChangeFinished(value) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0)
        )
    }
}

/** セクション見出し（カードの外）。 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** 戻る矢印つきの見出し（詳細画面）。 */
@Composable
fun DetailHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(60.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val backInteraction = remember { MutableInteractionSource() }
        val backPressed by backInteraction.collectIsPressedAsState()
        val backScale by animateFloatAsState(
            targetValue = if (backPressed) 0.88f else 1f,
            animationSpec = ExpressiveMotion.pressSpec(),
            label = "backScale"
        )
        Box(
            Modifier
                .size(44.dp)
                .graphicsLayer {
                    scaleX = backScale
                    scaleY = backScale
                }
                .clip(CircleShape)
                .clickable(interactionSource = backInteraction, indication = LocalIndication.current, onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/** 通知アクセスの状態を示す小さなピル。 */
@Composable
fun StatusPill(granted: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val bg = if (granted) MaterialTheme.colorScheme.secondaryContainer
    else MaterialTheme.colorScheme.errorContainer
    val ink = if (granted) MaterialTheme.colorScheme.onSecondaryContainer
    else MaterialTheme.colorScheme.onErrorContainer
    val dot = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = ExpressiveMotion.pressSpec(),
        label = "statusPillScale"
    )
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(6.dp))
        Text(
            stringRes(if (granted) R.string.status_short_granted else R.string.status_short_denied),
            style = MaterialTheme.typography.labelMedium,
            color = ink
        )
    }
}

/**
 * v3.1.2: 右上のチップ（通知アクセスが許可済みのとき）。
 *
 *  - ふつうは **バージョン**（`v3.1.2`）を出し、押すと現在のバージョンと
 *    「もう一度確認」のダイアログへ。
 *  - 新しい版が見つかっているときは **「更新があります」** に切り替え、
 *    目立つ配色（primaryContainer）と縁取り・ドットで気づけるようにする。
 *  - 押し心地・沈み込みは [StatusPill] と同じ。
 */
@Composable
fun VersionPill(
    versionName: String,
    hasUpdate: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (hasUpdate) colors.primaryContainer else colors.secondaryContainer,
        label = "versionPillBg"
    )
    val ink by animateColorAsState(
        targetValue = if (hasUpdate) colors.onPrimaryContainer else colors.onSecondaryContainer,
        label = "versionPillInk"
    )
    val dot by animateColorAsState(
        targetValue = if (hasUpdate) colors.primary else colors.outline,
        label = "versionPillDot"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = ExpressiveMotion.pressSpec(),
        label = "versionPillScale"
    )
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .then(
                if (hasUpdate) {
                    Modifier.border(1.dp, colors.primary.copy(alpha = 0.45f), CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(6.dp))
        Text(
            if (hasUpdate) stringRes(R.string.status_update_available)
            else stringRes(R.string.status_version, versionName),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (hasUpdate) FontWeight.SemiBold else FontWeight.Medium,
            color = ink
        )
    }
}

/*
 * v2.1-beta3.0.2: 引数なしのときは「書式なし」の getString を使う。
 *
 *  - これまでは常に getString(id, *args)（Object... の書式つきオーバーロード）を
 *    呼んでいたため、args が空でも String.format が走っていた。
 *  - そのため "濃さ 0% で透明…"（bg_hint）のような % を含む引数なしの文字列が
 *    UnknownFormatConversionException: Conversion = 'で' で即クラッシュしていた。
 *  - いまは args が空なら getString(id) だけを呼ぶ。引数があるときだけ書式をかける。
 */
@Composable
fun stringRes(id: Int, vararg args: Any): String {
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    return resolveStringRes(
        id = id,
        args = args,
        raw = { resources.getString(it) },
        formatted = { target, values -> resources.getString(target, *values) }
    )
}

/**
 * stringRes の分岐そのもの。Compose を通さずにユニットテストできるよう切り出している。
 * args が空なら書式なしで読む（% を含む文字列を壊さない）。
 */
internal fun resolveStringRes(
    id: Int,
    args: Array<out Any>,
    raw: (Int) -> String,
    formatted: (Int, Array<out Any>) -> String
): String = if (args.isEmpty()) raw(id) else formatted(id, args)
