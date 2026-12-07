package com.musicwidget.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import kotlin.math.min

/**
 * Builds and pushes the RemoteViews for every placed widget, for both designs:
 *
 *  - [Style.ONE_UI] : the original One UI pill / squircle card with a circular
 *    album art (provider [MusicWidgetProvider]).
 *  - [Style.M3]     : the Material Design 3 card with rounded-square art and a
 *    play/pause FAB (provider [MaterialMusicWidgetProvider]).
 *
 * Android 12+ (One UI 5/6/7 on Galaxy) reflows widgets live during a resize
 * drag only when the provider hands the launcher a ResponsiveRemoteViews map
 * (`RemoteViews(Map<SizeF, RemoteViews>)`). So on API 31+ every size
 * (1x2 / 1x3 / 1x4 / 2x2 / 2x3 / 2x4) is pre-bound here with its own layout and
 * proportions; older versions fall back to picking a layout from the real
 * options in onAppWidgetOptionsChanged.
 *
 * v1.4: a dedicated pill-safe layout is used when カプセル is selected, and the
 * 2-row capsule uses a 44dp pill radius.
 *
 * v2.1-beta3.0.4:
 *  - グラデーションを廃止（背景は「標準のベタ塗り」と「ジャケ写ぼかし」の2択）。
 *  - M3 は「枠の形（カプセル / 角丸カード / スクエア）」と「大きさ」から
 *    ジャケ写の一辺を出し（[m3ArtDp]）、曲名もそのサイズぶん大きくする。
 *    プレビューと本番（RemoteViews）が同じ関数を通るので、寸法が必ず揃う。
 */
object WidgetUpdater {

    const val ACTION_TOGGLE = "com.musicwidget.app.action.TOGGLE"
    const val ACTION_PREVIOUS = "com.musicwidget.app.action.PREVIOUS"
    const val ACTION_NEXT = "com.musicwidget.app.action.NEXT"

    /** The two widget designs. */
    enum class Style { ONE_UI, M3 }

    private const val ART_SIZE_PX = 320

    /** M3 2×2 の外側余白（widget_m3_2x2.xml の padding と揃える）。
     *  v3.1-beta9: 案3（左に大きなジャケ写・右に縦一列のボタン）でも 6dp のまま。
     *  曲名2行＋アーティスト名を確保しつつ、ジャケ写を 94dp 前後まで大きくする値。
     *  v3.1-beta11: ▶ を 52dp に広げてもジャケ写を小さくしないよう 6 → 3dp。
     *  角丸は [m3SquareCornerInsetDp] と [m3SquareTextInsetDp] で別に逃がす
     *  （中身は縦中央寄せなので、ジャケ写の上は枠の角から十分離れる）。 */
    internal const val M3_SQUARE_PADDING_DP = 3f

    /**
     * v3.1-beta7: 2×2 で枠の角丸に中身が食い込まないための、左右の追加余白（dp）。
     *
     * カプセル（角丸 44dp）・ラウンデッド（28dp）の 2×2 では、上端から 8dp の
     * 位置で枠の内側は 18.7dp / 8.4dp しかないのに、中身を 8dp から始めていた
     * ため、左上のジャケ写の角と左下の曲名が枠からはみ出していた（2026-12-01 の
     * 実機スクショ）。角丸から逆算した値を足して、中身を内側へ寄せる。
     */
    internal fun m3SquareCornerInsetDp(container: String): Float = when (container) {
        M3Style.CONTAINER_PILL -> 6f
        // v3.1-beta11: ラウンデッドは、余白 3dp でも中身が縦中央寄せで角から
        // 離れるため、追加の余白は要らない（ジャケ写を 100dp まで広げる）。
        M3Style.CONTAINER_CARD -> 0f
        else -> 0f
    }

    /**
     * v3.1-beta10: 2×2 の右に置く「縦一列のボタン」の幅（dp）。
     *
     * 再生ボタンが 52dp になったので、列の幅も 52dp に広げる（beta10 までは
     * 44dp のボタンに合わせて 44dp だった）。
     */
    internal const val M3_SQUARE_CONTROLS_W_DP = 52f

    /** 2×2 でジャケ写とボタン列の間に空けるすき間（dp）。v3.1-beta11: 4 → 2。 */
    internal const val M3_SQUARE_ART_GAP_DP = 2f

    /**
     * v3.1: 2×2 のジャケ写を少し右へ寄せる量（dp）。
     *
     * 左余白 3dp だとジャケ写が左端に寄りすぎて見えたため、左にだけ 3dp 足す。
     * 幅 160dp のセルでは「左 3+3 + ジャケ写 97 + すき間 2 + ボタン列 52 + 右 3」で
     * ちょうど 160dp。右端の位置は変えず、中身が右へ 3dp 寄る。
     */
    internal const val M3_SQUARE_START_SHIFT_DP = 3f

    /** v3.1: 曲名とアーティスト名の間に空ける幅（dp）。XML の marginStart と揃える。 */
    internal const val INLINE_TEXT_GAP_DP = 6f

    /**
     * v3.1-beta7: 2×2 の曲名・アーティスト名にだけ足す左余白（dp）。
     *
     * 角丸 44dp のカプセルでは、下端から 8dp の位置で枠の内側が 18.7dp 必要なのに対し、
     * ジャケ写は自分の角が丸いぶん 14dp でも収まる。曲名は文字の左端がそのまま
     * 出るので、テキストだけ追加で内側へ寄せる（ジャケ写を小さくしないため）。
     */
    internal fun m3SquareTextInsetDp(container: String): Float = when (container) {
        // v3.1-beta8: 余白を 6dp に詰めたので、カプセル(角丸44dp)では曲名の
        // 左端が角の弧に 3dp はみ出していた。5 → 9dp に広げる。
        M3Style.CONTAINER_PILL -> 9f
        // v3.1-beta11: 余白が 3dp になったので、ラウンデッドでも曲名の左端が
        // 下端の角丸（28dp）に 1.5dp ほど掛かる。文字だけ 3dp 内側へ。
        M3Style.CONTAINER_CARD -> 3f
        else -> 0f
    }

    /** M3 2×2 の再生ボタンの一辺（右の縦一列の真ん中）。
     *  v3.1-beta9: 50 → 36dp（案3）。
     *  v3.1-beta10: 36 → 44dp（約 1.2 倍）。 ⏮ ⏭ はその分小さくして、縦の
     *  3つがジャケ写の高さいっぱいにちょうど収まるようにする（下の [metrics]）。
     *  v3.1-beta11: 44 → 52dp（約 1.5 倍。本人の「52〜54dp」）。ジャケ写の
     *  底辺からはみ出さないよう、⏮ ⏭ は 21dp に詰めて3つでちょうど収める。 */
    internal const val M3_SQUARE_PLAY_DP = 52f

    /** M3 2×2 の ⏮ ⏭ の一辺（dp）。v3.1-beta11: 24 → 20（▶ を広げた分）。 */
    internal const val M3_SQUARE_SKIP_DP = 20f

    /** 2×2 のボタンどうしのすき間（dp）。 */
    internal const val M3_SQUARE_SKIP_GAP_DP = 4f

    /** v3.1-beta10: 2×2 の縦一列で、▶ の上下に空ける余白（dp）。 */
    internal const val M3_SQUARE_PLAY_MARGIN_DP = 2f

    /** v3.1-beta8: 2×2 でジャケ写と曲名の間に空ける隙間（dp）。 */
    internal const val M3_SQUARE_TITLE_GAP_DP = 7f

    /** M3 1行の外側余白（v3.1-beta6: 上下左右とも同じ 6dp）。 */
    internal const val M3_ROW_PADDING_DP = 6f

    /**
     * v3.1-beta8: 1×X でジャケ写と曲名を少し右へ動かす量（dp）。
     *
     * 本人の「ジャケ写と曲名を右に移動して」を受けて、左の余白だけを増やす。
     * 上下の余白は 6dp のままなので、ジャケ写の大きさは変わらない。
     */
    internal const val M3_ROW_SHIFT_DP = 3f

    /**
     * v3.1-beta2: キャンバス（1枚絵）のビットマップの長辺の上限 px。
     * RemoteViews で6サイズぶんを同時に渡すので、大きすぎると受け渡しが重い。
     */
    private const val MAX_CANVAS_PX = 520f

    private const val RC_PREVIOUS = 11
    private const val RC_TOGGLE = 12
    private const val RC_NEXT = 13
    private const val RC_OPEN = 14

    /** v3.1.3: 更新ありドット（アプリの更新確認ダイアログを開く）。 */
    private const val RC_UPDATE = 15

    /** v3.1.4: 案内カードをタップしたときに開くリリースページ。 */
    private const val RC_LOCK = 16

    /** The white ink the widget uses on dark surfaces. */
    private const val INK_WHITE = 0xFFFFFFFF.toInt()

    /**
     * レイアウトの外側余白 (dp)。1行のピルは上下 5dp / 左右 4dp、2行のカードは
     * 左右 4dp。widget_1x2.xml 〜 widget_2x4.xml の `layout_margin*` と必ず
     * 同じ値にしておくこと（塗りとフチ線が 1dp もずれないようにするため）。
     * v2.0-beta3: 7dp → 5dp にして、ピルの高さを 64dp → 68dp にした。
     */
    internal const val PILL_INSET_H_DP = 4f
    internal const val PILL_INSET_V_DP = 5f
    internal const val CARD_INSET_H_DP = 4f

    /**
     * Size of the surface itself (what the gradient / glass bitmaps draw), i.e.
     * the layout cell minus the outer margins. Keeping the bitmaps at this size
     * means the rounded caps keep their true radius after the launcher scales
     * them instead of looking stretched.
     */
    internal fun surfaceSize(
        widthDp: Float,
        heightDp: Float,
        capsule: Boolean,
        m3: Boolean
    ): Pair<Float, Float> {
        if (m3) return widthDp to heightDp
        val insetH = if (capsule) PILL_INSET_H_DP else CARD_INSET_H_DP
        val insetV = if (capsule) PILL_INSET_V_DP else 0f
        return (widthDp - insetH * 2f) to (heightDp - insetV * 2f)
    }

    /** One variant of the widget: the size it is designed for, its layout and shape. */
    internal class Variant(
        val widthDp: Float,
        val heightDp: Float,
        val layout: Int,
        /** 1-row layouts are a full capsule (radius 999dp); 2-row ones a squircle. */
        val capsule: Boolean,
        /** 曲名の基準サイズ（sp）。アーティスト名・2行表示のぶん、ここから縮める。 */
        val titleSp: Float,
    )

    // Keys are the sizes the layouts are designed for: one row is a capsule
    // around 74dp tall, two rows a card around 165dp tall. v1.5.1: the 1-row
    // layouts keep the same cell but inset the pill by 7dp top/bottom, so the
    // capsule the user sees is a slim 64dp.
    // v2.1-beta5: 曲名をもう一段大きく（実機スクショで「若干小さくなってる」との声）。
    /**
     * v3.1-beta4: 1行は3サイズとも同じレイアウト（右を「上: 曲名 / 下: 操作列」の
     * 2段にする）。余白とジャケ写の一辺は実行時に決めるので、カプセル専用の
     * レイアウトは無くなった。
     *
     * v3.1-beta5: その1行統合は M3 だけの話。One UI まで widget_1row にした
     * ことで、ボタン位置とプレビュー幅が崩れたので、One UI の1行は v3.0 の
     * サイズ別レイアウト（widget_1x2 / 1x3 / 1x4）へ戻した。
     */
    private val ONE_UI_VARIANTS = listOf(
        Variant(170f, 78f, R.layout.widget_1x2, true, 17f),
        Variant(255f, 78f, R.layout.widget_1x3, true, 19.5f),
        Variant(340f, 78f, R.layout.widget_1x4, true, 20f),
        Variant(170f, 165f, R.layout.widget_2x2, false, 19.5f),
        Variant(255f, 165f, R.layout.widget_2x3, false, 22f),
        Variant(340f, 165f, R.layout.widget_2x4, false, 24f)
    )

    private val M3_VARIANTS = listOf(
        Variant(170f, 78f, R.layout.widget_m3_1row, true, 14.5f),
        Variant(255f, 78f, R.layout.widget_m3_1row, true, 18f),
        Variant(340f, 78f, R.layout.widget_m3_1row, true, 19f),
        // v3.1-beta7: 2×2 の実セルは 170×165 ではなく **160×184**（縦長）だった
        // （2026-12-01 の実機スクショを測って判明）。設計を実寸に合わせる。
        Variant(160f, 184f, R.layout.widget_m3_2x2, false, 17f),
        Variant(255f, 165f, R.layout.widget_m3_2x3, false, 20.5f),
        Variant(340f, 165f, R.layout.widget_m3_2x4, false, 22f)
    )

    private fun variants(style: Style): List<Variant> =
        if (style == Style.M3) M3_VARIANTS else ONE_UI_VARIANTS

    /**
     * v3.1-beta1: M3 で新しいスタイル（ぼかし・2色・円形・レコード）を
     * 選んでいるときは、ビットマップを貼る共通レイアウトを使う。
     *
     * v3.1-beta6: キャンバスが要るのは「レコード」「円形」だけ（斜めピルは削除）。
     * 円形は、ウィジェット枠の縦横が違っても円が楕円に伸びないよう、ビットマップを
     * 均等スケールで置く（fitCenter）レイアウトを使う。
     */
    private fun layoutFor(context: Context, variant: Variant, style: Style): Int {
        if (style != Style.M3) return variant.layout
        val twoRows = variant.heightDp >= 120f
        // v3.1-beta7: 狭い 1×2 は、操作列が右エリアに収まるよう詰めたレイアウト。
        if (!twoRows && variant.widthDp < 215f) return R.layout.widget_m3_1row_narrow
        val design = M3Design.resolve(WidgetPrefs.m3Design(context), variant.widthDp, twoRows)
        if (!M3Design.isCanvas(design, !twoRows)) return variant.layout
        // 円形とレコードは「円」が主役なので、スロットの縦横差で楕円に伸びない
        // よう、均等スケール（fitCenter）のレイアウトを使う。
        // v3.1: 円形 2 は外周のプログレスリングを毎秒差し替えるため、セル全体に
        // 透明なリングを重ねられるレイアウトを使う。
        if (design == M3Design.CIRCLE_ART) return R.layout.widget_m3_canvas_ring
        return if (design == M3Design.CIRCLE ||
            design == M3Design.VINYL
        ) {
            R.layout.widget_m3_canvas_round
        } else {
            R.layout.widget_m3_canvas
        }
    }

    /** プレビューで使うレイアウトと設計サイズ（本番と同じ組み合わせ）。 */
    internal class PreviewSpec(
        val layout: Int,
        val widthDp: Float,
        val heightDp: Float,
        val capsule: Boolean,
        /** 曲名の基準サイズ（sp）。プレビューでも本番と同じ規則で縮める。 */
        val titleSp: Float
    )

    /** v2.1: プレビューのサイズ切替（1×2 〜 2×4 の6種類）。 */
    internal fun previewSpec(context: Context, style: Style, index: Int): PreviewSpec {
        val list = variants(style)
        val variant = list[index.coerceIn(0, list.lastIndex)]
        return PreviewSpec(
            layoutFor(context, variant, style),
            variant.widthDp,
            variant.heightDp,
            variant.capsule,
            variant.titleSp
        )
    }

    /**
     * v3.1-beta4: 実コードレンダリング（WidgetRenderTest）用の入口。
     * 本番とまったく同じ [bind] を通した RemoteViews を返すので、テストは
     * これを実際の View に適用して描くだけでいい。
     */
    internal fun previewRemoteViews(context: Context, style: Style, index: Int): RemoteViews {
        val list = variants(style)
        val variant = list[index.coerceIn(0, list.lastIndex)]
        val views = RemoteViews(context.packageName, layoutFor(context, variant, style))
        bind(context, views, variant, style)
        return views
    }

    /**
     * v3.1-beta1: 曲名の文字サイズ（sp）。
     *
     * 1行は「右エリアを上: 曲名 / 下: 操作列の2段」にしたので、使える高さは
     * ジャケ写の一辺（＝内側の高さ）から操作列とアーティスト名を引いた分。
     * 曲名が2行のときは1行あたりの高さで割る。
     *
     * @param contentDp 右エリアの高さ（ふつうはジャケ写の一辺）。省くと 62。
     */
    internal fun titleSize(
        baseSp: Float,
        twoRows: Boolean,
        lines: Int,
        withArtist: Boolean,
        contentDp: Float = if (twoRows) 141f else 62f,
        artDp: Float = 62f
    ): Float {
        val controlsDp = controlsHeightDp(twoRows, false, lines, true, withArtist, artDp) ?: 32f
        val artistDp = if (withArtist) 11f else 0f
        val fit = (contentDp - controlsDp - artistDp) / (lines * 1.18f)
        return minOf(baseSp, fit).coerceAtLeast(if (twoRows) 11f else 9.5f)
    }

    /**
     * アーティスト名のサイズ（曲名より小さく、8.5〜12.5sp に収める）。
     *
     * v3.1-beta7: Material 3 は [large] = true でひと回り大きくする（本人の
     * 「1×x も 2×x もアーティスト名はもっとでかく」）。beta6 までは 10sp で
     * 頭打ちになっていて、実機の 2×2 で「亜咲花」が小さすぎた。
     * One UI は v3.0 の見た目を保つため、従来の値のまま。
     */
    internal fun artistSize(
        titleSp: Float,
        oneRow: Boolean = false,
        large: Boolean = false
    ): Float = if (large) {
        (titleSp * 0.85f).coerceIn(if (oneRow) 11f else 13f, if (oneRow) 13f else 15f)
    } else {
        (titleSp * 0.66f).coerceIn(8.5f, if (oneRow) 10f else 12.5f)
    }

    /** アーティスト名は曲名より一段薄く（同じ色の 70%）。 */
    internal fun artistInk(ink: Int): Int = (ink and 0x00FFFFFF) or (0xB3 shl 24)

    /**
     * v3.1-beta1: 1行の操作列の高さ（dp）。ジャケ写の一辺の 52%（26〜34dp）。
     * 大きいジャケ写ほど再生ボタンも大きくなる。
     */
    internal fun oneRowControlsDp(artDp: Float): Float =
        (artDp * 0.60f).coerceIn(27f, 34f)

    /**
     * 1行のときの内側余白（上下・左で同じ値）。ジャケ写を縦いっぱいに置いた
     * 残りを等分する（v3.1-beta1: 左だけ広い／上下と違う、をやめた）。
     */
    internal fun oneRowPaddingDp(artDp: Float, cellDp: Float = 78f): Float =
        ((cellDp - artDp) / 2f).coerceAtLeast(3f)

    /**
     * 1行で曲名の下にアーティスト名を出せるか。曲名を読める大きさ（9.5sp）
     * で2行使うと入らない場合は、アーティスト名を諦める（潰れた文字を出さない）。
     */
    internal fun artistFitsOneRow(artDp: Float, controlsDp: Float, lines: Int): Boolean =
        artDp - controlsDp - 11f >= lines * 9.5f * 1.18f

    /**
     * 操作列の高さ（dp）。1行はジャケ写の一辺から、2行はカードの形から決める。
     */
    internal fun controlsHeightDp(
        twoRows: Boolean,
        square: Boolean,
        lines: Int,
        m3: Boolean,
        withArtist: Boolean = false,
        artDp: Float = 62f
    ): Float? = when {
        !twoRows -> if (lines == 2) 26f else oneRowControlsDp(artDp)
        square -> if (m3) 46f else 38f
        else -> null
    }

    /**
     * 再生ボタンの一辺（dp）。1行は操作列いっぱい（＝大きめ）、2行は据え置き。
     */
    internal fun playSizeDp(
        twoRows: Boolean,
        square: Boolean,
        lines: Int,
        m3: Boolean,
        withArtist: Boolean = false,
        artDp: Float = 62f
    ): Float {
        if (!twoRows) {
            val controls = controlsHeightDp(false, false, lines, m3, withArtist, artDp) ?: 32f
            return controls
        }
        return if (square) 46f else 48f
    }

    /**
     * v3.1-beta1: M3 のジャケ写の一辺（dp）。
     *
     * 1行は「上下左右の余白を同じにする」ため、高さ（78dp）から余白を引いた
     * 正方形にする。1×2 は横幅が狭いので一回り小さく（56dp）して、右の
     * 「曲名 + ⏮▶⏭」の幅を確保する。カプセルは左右の端が半円なので 6dp 小さく。
     */
    internal fun m3ArtDp(widthDp: Float, twoRows: Boolean, container: String): Float {
        if (!twoRows) {
            // v3.1-beta6: 高さ 78dp から上下の余白 6dp ずつを引いた 66dp まで。
            // カプセルは端が半円なので、丸の内側（高さの 0.70）までにする
            // （v3.1-beta7: 0.64 → 0.70。「ジャケ写が少し左寄りで小さく見える」
            //  との声を受けて、角丸ジャケ写の角が丸の内側に収まる最大まで広げた）。
            val capLimit = if (container == M3Style.CONTAINER_PILL) 78f * 0.70f else 78f
            val base = minOf(78f - M3_ROW_PADDING_DP * 2f, capLimit)
            return if (widthDp < 215f) minOf(base, 58f) else base
        }
        // 2×3 / 2×4 は横並びで、右の曲名・操作列の幅を残す必要があるので据え置き
        // （v3.1-beta6 は余白だけ 12 → 10dp に詰めた）。
        val base = when {
            widthDp < 215f -> 62f
            widthDp < 300f -> 104f
            else -> 112f
        }
        return when (container) {
            M3Style.CONTAINER_PILL -> base - 4f
            M3Style.CONTAINER_SQUARE -> base + 4f
            else -> base
        }
    }

    /**
     * 2×2 のジャケ写の一辺（v3.1-beta6 → v3.1-beta7）。
     *
     * 左と上は 8dp だけ空けて左上いっぱいに置き、右には ▶（46dp）と ⏮ ⏭ の列を
     * 残す。曲名は下の全幅（2行 + 余白）を使う。
     *
     * v3.1-beta7: カプセル・ラウンデッドでは、枠の角丸からはみ出さないよう
     * 左右に [m3SquareCornerInsetDp] を足したぶんだけジャケ写が小さくなる。
     */
    internal fun m3SquareArtDp(widthDp: Float, heightDp: Float, container: String): Float {
        // v3.1-beta9: 案3。幅は「左の余白 + ジャケ写 + すき間 + 固定のボタン列」で決まる。
        // v3.1-beta11: 左右とも「余白 + 枠の角丸ぶんの追加余白」で空ける。片側だけ
        // 引いていたため、カプセル枠ではボタン列が 4dp 行からはみ出して、▶ の右端が
        // 切り取られていた（プレビューで発見）。
        val inset = m3SquareCornerInsetDp(container)
        // v3.1: 左だけ 3dp 足して、ジャケ写を少し右へ寄せる（右端は変えない）。
        val left = M3_SQUARE_PADDING_DP + inset + M3_SQUARE_START_SHIFT_DP
        val end = M3_SQUARE_PADDING_DP + inset
        val byWidth = widthDp - left - end -
            M3_SQUARE_ART_GAP_DP - M3_SQUARE_CONTROLS_W_DP
        val byHeight = heightDp - M3_SQUARE_PADDING_DP * 2f
        return minOf(104f, byWidth, byHeight).coerceAtLeast(48f)
    }

    /**
     * 実際に使う寸法（dp）。描画・プレビュー・タップ位置のすべてがこれを見る。
     *
     * v3.1-beta1:
     *  1行  : ジャケ写を縦いっぱい（上下左右の余白を同じに）、右は「曲名 / 操作列」の2段。
     *  2×2  : ジャケ写を左上に大きく、右に曲名、下に大きめの操作列。
     */
    internal class Metrics(
        val artDp: Float,
        val controlsDp: Float,
        val playDp: Float,
        /** ⏮ ⏭ の一辺（dp）。0 なら XML の値のまま。v3.1-beta6 で追加。 */
        val skipDp: Float = 0f,
        val paddingDp: Float,
        val endPaddingDp: Float,
        /** 枠の角丸からジャケ写を離すための、左だけの追加余白（dp）。 */
        val startExtraDp: Float,
        val titleSp: Float,
        val artistSp: Float,
        /** 実際にアーティスト名を出すか（1行で入らないときは false）。 */
        val showArtist: Boolean,
        /** 曲名の最大行数（v3.1-beta4: 1×2 だけ2行）。 */
        val titleLines: Int = 1,
        /**
         * v3.1-beta9: アーティスト名を曲名の**横**に出すレイアウトか。
         * true のとき、はみ出さないよう bind が setMaxWidth で幅を頭打ちにする。
         */
        val artistInline: Boolean = false,
        /**
         * v3.1-beta10: 操作列の幅（dp）。0 なら XML の値のまま（2×2 の縦一列で、
         * 再生ボタン 44dp に合わせて列の幅も広げるために使う）。
         */
        val controlsWidthDp: Float = 0f
    )

    internal fun metrics(
        variant: Variant,
        m3: Boolean,
        lines: Int,
        container: String,
        withArtist: Boolean
    ): Metrics {
        val twoRows = variant.heightDp >= 120f
        val square = twoRows && variant.widthDp < 200f

        // ------------------------------------------------------------ One UI --
        // v3.1-beta2: One UI は v3.0 の寸法に戻す。v3.1-beta1 では曲名を
        // titleSize() に通していたため、右エリアを2段にしたぶん曲名だけが
        // 小さくなっていた（1×4 で 20sp → 16sp）。One UI はレイアウトも
        // 2段のまま（元からこの形）なので、曲名は variant の基準サイズをそのまま使う。
        //
        // v3.1-beta5: 1×2 専用の縮小（11.5sp・2行・46dp）は、v3.1-beta4 の
        // 1行レイアウトに合わせたものだったので撤去。v3.0 のようにレイアウト
        // 自身の寸法に任せる（実行時の上書きは 2行設定のときのジャケ写だけ）。
        if (!m3) {
            // v3.1-beta5: v3.0 の寸法の決め方（titleSize / controlsHeightDp / artSizeDp）を
            // そのまま使う。1行の曲名は layout の textSize ではなく、v3.0 と同じく
            // 内側の高さから逆算した値（1×2 は 17sp、2行なら 14.4sp）。
            //
            // v3.1.1: アーティスト名を出したときに曲名が小さくなるバグの修正。
            //
            // 1×3 / 1×4 は v3.1-beta9 からアーティスト名を曲名の**横**に並べて
            // いるので、曲名の下に1行ぶんの高さ（11dp）を空ける必要がない。
            // それでも withArtist=true を渡していたため、曲名が基準サイズ
            // （1×3 は 19.5sp、1×4 は 20sp）ではなく 14.4sp まで縮んでいた
            // （プレビューで発覚）。横に並ぶときは曲名の高さを削らない。
            //
            // 1×2 だけは文字欄が狭く（ジャケ写を引くと約 74dp）、アーティスト名を
            // 曲名の下に置くので、曲名を基準サイズまで広げると短い曲名まで
            // 「ハルジ…」と省略されてしまう（プレビューで確認）。1×2 は従来どおり
            // 下に出すアーティスト名のぶんだけ曲名を詰める。
            val inlineArtist = !twoRows && variant.widthDp >= 215f
            val artistBelow = withArtist && !inlineArtist
            val title = titleSize(variant.titleSp, twoRows, lines, artistBelow)
            return Metrics(
                artDp = if (square && lines == 2) 64f else 0f,
                controlsDp = controlsHeightDp(twoRows, square, lines, false, withArtist) ?: 0f,
                playDp = 0f,
                paddingDp = 0f,
                endPaddingDp = 0f,
                startExtraDp = 0f,
                titleSp = title,
                artistSp = artistSize(title, oneRow = !twoRows),
                showArtist = withArtist,
                titleLines = lines,
                // v3.1-beta9: One UI の 1×3 / 1×4 はアーティスト名を曲名の横に
                // 並べる（widget_1x3 / 1x4）。1×2 と 2×2〜2×4 は文字欄が狭く、
                // 横に並べると曲名が 1〜3文字で切れてしまうため、従来どおり
                // 曲名の下に小さく置く（ボタン列は全幅なので左右には動かない）。
                artistInline = inlineArtist
            )
        }

        // ----------------------------------------------------------- Material 3 --
        val narrowRow = !twoRows && variant.widthDp < 215f
        val pill = container == M3Style.CONTAINER_PILL

        // v3.1-beta6: 1行（1×2〜1×4）。
        //  - 上下左右の余白を同じ 6dp にして、中身をセルの真ん中に置く
        //    （beta5 は下だけ +4dp していて、全体が2dp上に寄っていた）
        //  - ジャケ写は「はみ出さない最大」まで大きく（カプセルだけ丸の内側）
        //  - ⏮ ▶ ⏭ は大きくし、間隔を広げて右エリアの中央に
        if (!twoRows) {
            val pad = M3_ROW_PADDING_DP
            val capLimit = if (pill) variant.heightDp * 0.70f else variant.heightDp
            val artDp = minOf(variant.heightDp - pad * 2f, capLimit)
                .let { if (narrowRow) minOf(it, 58f) else it }
            val play = if (narrowRow) 30f else (artDp * 0.56f).coerceIn(30f, 37f)
            val skip = play * 0.78f
            // v3.1-beta7: 1×2 でも「1行」設定を守る（beta6 までは狭いので
            // 強制的に2行にしていて、1行を選んでも2行になっていた）。
            // v3.1-beta9: 狭い 1×2 でアーティスト名を出すときは、曲名の下に
            // 1行ぶん添えるので、曲名は1行に絞る（縦にはみ出さないため）。
            val titleLines = if (narrowRow && withArtist) 1 else lines.coerceIn(1, 2)
            val content = variant.heightDp - pad * 2f
            val fit = ((content - play - 2f) / (titleLines * 1.18f)).coerceAtLeast(9.5f)
            val title = minOf(if (narrowRow) 12.5f else variant.titleSp, fit)
            return Metrics(
                artDp = artDp,
                controlsDp = play,
                playDp = play,
                skipDp = skip,
                paddingDp = pad,
                // カプセルは右端も半円なので、操作列が枠の弧で切られないよう
                // 少し内側までにする（v3.1-beta7: 6 → 8dp）。
                endPaddingDp = if (pill) 8f else pad,
                // カプセルは左端が半円なので、ジャケ写を丸の中心へ寄せる。
                // v3.1-beta7: 丸の中心より 2dp 右へ（実機で「少し左寄り」に見えた）。
                // v3.1-beta8: さらに +3dp 右へ（本人の「ジャケ写と曲名を右に移動」）。
                startExtraDp = (if (pill) {
                    ((variant.heightDp - artDp) / 2f - pad + 2f).coerceAtLeast(0f)
                } else {
                    0f
                }) + M3_ROW_SHIFT_DP,
                titleSp = title,
                // v3.1-beta9: 狭い 1×2 は曲名の下に 9.5sp で小さく添える（縦 66dp に収める）。
                // 1×3 / 1×4 の、曲名の横に並べるアーティスト名は beta7 と同じ大きさ。
                artistSp = if (narrowRow) 9.5f else artistSize(title, oneRow = true, large = true),
                // v3.1-beta9: 1×2 でもアーティスト名を出せるようにした（曲名の下に
                // 小さく）。1×3 / 1×4 は曲名の横（artistInline）。
                showArtist = withArtist,
                titleLines = titleLines,
                artistInline = !narrowRow
            )
        }

        // v3.1-beta9: 2×2 は本人が選んだ案3（downloads/ideas/standard_2x2_idea_3.png）。
        //   左上: 大きなジャケ写 / 右: 縦一列の ⏮ ▶ ⏭ / 下: 全幅の曲名（+ アーティスト名）
        //   中身のブロックは縦中央なので、アーティスト名の有無で下だけ余らない。
        if (square) {
            // 曲名は 2行まで使う（1行だと長い曲名が切れる）。
            val squareLines = maxOf(lines, 2)
            val pad = M3_SQUARE_PADDING_DP
            val inner = variant.heightDp - pad * 2f
            // v3.1-beta9: 実機の CJK フォントは行高が文字サイズの約 1.45 倍。
            // 1.28 で見積もると曲名2行＋アーティスト名でセルからはみ出し、
            // 下のアーティスト名が切れていた（プレビューで確認）。
            // v3.1-beta10: アーティスト名は曲名の横に並べるので、縦の1行分が不要に
            // なった（曲名の行の右に置く）。
            val titleLineH = 1.45f
            val preferredTitle = 16.5f
            val artistSp = artistSize(preferredTitle, large = true)
            // v3.1: アーティスト名は曲名の下に1行ぶん入るので、その高さも先に引く
            // （横並びだった beta10〜beta11 では不要だった）。
            val artistBlock = if (withArtist) artistSp * titleLineH + 1f else 0f
            val byHeight = inner - M3_SQUARE_TITLE_GAP_DP - artistBlock -
                preferredTitle * squareLines * titleLineH
            val artDp = minOf(
                m3SquareArtDp(variant.widthDp, variant.heightDp, container),
                byHeight
            ).coerceAtLeast(64f)
            val titleBlock = (inner - artDp - M3_SQUARE_TITLE_GAP_DP - artistBlock)
                .coerceAtLeast(squareLines * 10.5f * titleLineH)
            val title = minOf(preferredTitle, titleBlock / (squareLines * titleLineH))
                .coerceAtLeast(10.5f)
            // ボタン（右の縦一列）はジャケ写の高さいっぱいに広げ、▶ を縦中央に。
            // v3.1-beta10: ▶ を 36 → 44dp に拡大し、⏮ ⏭ と余白はその分を詰めて
            // 縦3つがちょうどジャケ写の高さいっぱいに収まるようにする。
            // v3.1-beta11: ▶ 44 → 52dp（本人の「52〜54dp」）。幅 160dp のセルで
            // ジャケ写の底辺からはみ出さないように、⏮ ⏭ を 20dp に詰めて
            // 「20 + 2 + 52 + 2 + 20 = 96」＝ジャケ写の一辺ちょうどにする。
            val play = minOf(
                M3_SQUARE_PLAY_DP,
                artDp - 2f * 18f - M3_SQUARE_PLAY_MARGIN_DP * 2f
            ).coerceAtLeast(30f)
            val skip = minOf(
                M3_SQUARE_SKIP_DP,
                (artDp - play - M3_SQUARE_PLAY_MARGIN_DP * 2f) / 2f
            ).coerceAtLeast(18f)
            return Metrics(
                artDp = artDp,
                controlsDp = artDp,
                playDp = play,
                skipDp = skip,
                controlsWidthDp = maxOf(M3_SQUARE_CONTROLS_W_DP, play),
                paddingDp = pad,
                endPaddingDp = pad + m3SquareCornerInsetDp(container),
                // v3.1: 左だけさらに 3dp 足して、ジャケ写と曲名を少し右へ寄せる。
                startExtraDp = m3SquareCornerInsetDp(container) + M3_SQUARE_START_SHIFT_DP,
                titleSp = title,
                artistSp = artistSp,
                showArtist = withArtist,
                titleLines = squareLines,
                // v3.1: アーティスト名は曲名の下（縦並び）なので、横並びの幅計算はしない。
                artistInline = false
            )
        }

        // 2×3 / 2×4（横並び）は XML のまま。ジャケ写だけ大きくする。
        val artDp = m3ArtDp(variant.widthDp, true, container)
        val controls = controlsHeightDp(twoRows, false, lines, true, withArtist, artDp) ?: 46f
        val play = playSizeDp(twoRows, false, lines, true, withArtist, artDp)
        val title = titleSize(
            variant.titleSp, twoRows, lines, withArtist, contentDp = artDp, artDp = artDp
        )
        return Metrics(
            artDp = artDp,
            controlsDp = controls,
            playDp = play,
            paddingDp = 0f,
            endPaddingDp = 0f,
            startExtraDp = 0f,
            titleSp = title,
            artistSp = artistSize(title, oneRow = false, large = true),
            showArtist = withArtist,
            titleLines = lines
        )
    }

    private fun px(context: Context, dp: Float): Int =
        (dp * context.resources.displayMetrics.density).toInt()

    /**
     * v3.1-beta9: 曲名の横に並べるアーティスト名の最大幅（dp）。
     *
     * アーティスト名は wrap_content なので、長い名前だと曲名を押しつぶす。
     * テキスト列の 45% を上限にして、曲名（weight=1）の領域を必ず残す。
     * アーティスト名が長い場合は、この幅で ellipsize される。
     */
    internal fun inlineArtistMaxDp(
        widthDp: Float,
        twoRows: Boolean,
        m3: Boolean,
        artDp: Float,
        paddingDp: Float,
        startExtraDp: Float = 0f,
        endPaddingDp: Float = 0f
    ): Float {
        val text = inlineTextWidthDp(widthDp, twoRows, m3, artDp, paddingDp, startExtraDp, endPaddingDp)
        return (text * 0.45f).coerceIn(30f, 120f)
    }

    /**
     * v3.1: 曲名とアーティスト名を横に並べるときの「文字に使える幅」（dp）。
     *
     * アーティスト名の頭打ち（45%）と、曲名の setMaxWidth の両方がこの値から
     * 決まる。左の追加余白（カプセルの丸・1×X の右寄せ）も引いておかないと、
     * 実行時に曲名がジャケ写やボタンに重なる。
     */
    internal fun inlineTextWidthDp(
        widthDp: Float,
        twoRows: Boolean,
        m3: Boolean,
        artDp: Float,
        paddingDp: Float,
        startExtraDp: Float = 0f,
        endPaddingDp: Float = 0f
    ): Float {
        val endPad = if (endPaddingDp > 0f) endPaddingDp else paddingDp
        return when {
            // M3 1×3 / 1×4（ジャケ写の右、余白、ジャケ写との間 8dp）
            m3 && !twoRows -> widthDp - paddingDp - startExtraDp - artDp - 8f - endPad
            // v3.1-beta10: M3 2×2（曲名の行の全幅、左右 6dp ずつ）
            m3 && widthDp < 200f -> widthDp - paddingDp * 2f - 4f
            // One UI 1×3 / 1×4（左右余白と、ジャケ写の右の 12dp）
            !m3 && !twoRows -> widthDp - 25f - 62f - 12f
            // One UI 2×2（縦並び・左右 12dp）
            !m3 && widthDp < 200f -> widthDp - 24f
            // One UI 2×3 / 2×4（横並び）
            else -> widthDp - 26f - m3ArtDp(widthDp, true, M3Style.CONTAINER_CARD) - 14f
        }
    }

    /**
     * v3.1: 曲名（wrap_content）の setMaxWidth に渡す上限（dp）。
     *
     * 曲名が短ければ wrap_content のままアーティスト名のすぐ隣に詰まり、
     * 長ければこの幅で頭打ちになって ellipsize=end で省略される。
     * アーティスト名が消えているときは文字列いっぱいまで使う。
     *
     * @param artistWidthDp 実際に出すアーティスト名の幅（dp）。頭打ちの上限では
     *   なく「測った幅」を渡すので、短いアーティスト名のときに曲名との間に
     *   無駄な空白が残らない。
     */
    internal fun inlineTitleMaxDp(
        widthDp: Float,
        twoRows: Boolean,
        m3: Boolean,
        artDp: Float,
        paddingDp: Float,
        startExtraDp: Float,
        endPaddingDp: Float,
        artistWidthDp: Float,
        showArtist: Boolean
    ): Float {
        val text = inlineTextWidthDp(
            widthDp, twoRows, m3, artDp, paddingDp, startExtraDp, endPaddingDp
        )
        if (text <= 0f) return 0f
        val limit = if (showArtist) text - artistWidthDp - INLINE_TEXT_GAP_DP else text
        // 極端に狭いときも、曲名を 0dp にしない（読める最小だけ残す）。
        return limit.coerceIn(minOf(text, 24f), text)
    }

    /**
     * v3.1: アーティスト名の実測幅（dp）。TextView と同じ typeface・sp で測る。
     * 曲名に残す幅を決めるのに使う（短い名前で曲名が早く切れるのを防ぐ）。
     */
    internal fun artistWidthDp(context: Context, artist: String, sp: Float): Float {
        if (artist.isBlank()) return 0f
        val dm = context.resources.displayMetrics
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sp * dm.scaledDensity
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        return paint.measureText(artist) / dm.density
    }

    /**
     * 行数に合わせて、余白・ジャケ写・操作列・再生ボタンの寸法を実行時に調整する。
     * 寸法の変更（setViewLayoutHeight）は API 31 以降。余白（setViewPadding）は
     * どの API でも効く。
     */
    private fun applyRuntimeLayout(
        context: Context,
        views: RemoteViews,
        m3: Boolean,
        twoRows: Boolean,
        metrics: Metrics
    ) {
        // v3.1-beta7: 2×2 でも左右の余白を実行時に決める（枠の角丸に合わせて
        // カプセルは +11dp、ラウンデッドは +2dp 内側へ）。
        if (m3 && (metrics.paddingDp > 0f)) {
            val pad = px(context, metrics.paddingDp)
            val end = if (metrics.endPaddingDp > 0f) metrics.endPaddingDp else metrics.paddingDp
            views.setViewPadding(
                R.id.widget_root,
                pad + px(context, metrics.startExtraDp),
                pad,
                px(context, end),
                pad
            )
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (metrics.skipDp > 0f) {
            for (id in intArrayOf(R.id.widget_prev, R.id.widget_next)) {
                views.setViewLayoutHeight(id, metrics.skipDp, android.util.TypedValue.COMPLEX_UNIT_DIP)
                views.setViewLayoutWidth(id, metrics.skipDp, android.util.TypedValue.COMPLEX_UNIT_DIP)
            }
        }
        if (metrics.controlsDp > 0f) {
            views.setViewLayoutHeight(
                R.id.widget_controls, metrics.controlsDp, android.util.TypedValue.COMPLEX_UNIT_DIP
            )
        }
        // v3.1-beta10: 2×2 の縦一列は、再生ボタン 44dp に合わせて列の幅も広げる。
        if (metrics.controlsWidthDp > 0f) {
            views.setViewLayoutWidth(
                R.id.widget_controls, metrics.controlsWidthDp,
                android.util.TypedValue.COMPLEX_UNIT_DIP
            )
        }
        if (metrics.artDp > 0f) {
            views.setViewLayoutHeight(
                R.id.widget_art, metrics.artDp, android.util.TypedValue.COMPLEX_UNIT_DIP
            )
            views.setViewLayoutWidth(
                R.id.widget_art, metrics.artDp, android.util.TypedValue.COMPLEX_UNIT_DIP
            )
        }
        if (metrics.playDp > 0f) {
            views.setViewLayoutHeight(
                R.id.widget_play, metrics.playDp, android.util.TypedValue.COMPLEX_UNIT_DIP
            )
            views.setViewLayoutWidth(
                R.id.widget_play, metrics.playDp, android.util.TypedValue.COMPLEX_UNIT_DIP
            )
        }
    }

    /**
     * ジャケ写を何 px で作るか。小さいウィジェットに 320px の板を 6枚も
     * 載せないための上限。
     */
    internal fun artPixelSize(artDp: Float): Int {
        val px = ((artDp * 3f) / 64f).toInt() * 64 + 64
        return px.coerceIn(192, ART_SIZE_PX)
    }

    // Cached shaped album art, keyed by the source bitmap identity, shape and size.
    private var cachedSource: Bitmap? = null
    private var cachedShape: String = ""
    private var cachedPx: Int = 0
    private var cachedArt: Bitmap? = null

    /**
     * v3.1-beta1: ホームに1つでもウィジェットが置かれているか（1秒更新を回すかの判断）。
     * 毎秒 IPC しないよう、結果を5秒だけ覚えておく。
     */
    private var placedCheckedAt = 0L
    private var placedResult = false

    fun hasPlacedWidgets(context: Context): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - placedCheckedAt < 5_000L) return placedResult
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return false
        val m3 = try {
            manager.getAppWidgetIds(ComponentName(app, MaterialMusicWidgetProvider::class.java))
        } catch (e: Exception) {
            IntArray(0)
        }
        val oneUi = try {
            manager.getAppWidgetIds(ComponentName(app, MusicWidgetProvider::class.java))
        } catch (e: Exception) {
            IntArray(0)
        }
        placedResult = m3.isNotEmpty() || oneUi.isNotEmpty()
        placedCheckedAt = now
        return placedResult
    }

    /** Pushes the current state to every placed widget of BOTH designs. */
    fun updateAll(context: Context) {
        val app = context.applicationContext
        // v3.1.3: 更新の有無を、前回から6〜12時間経っていれば裏のスレッドで見に行く
        // （アプリを開かない人でもウィジェットのドットで気づけるように）。
        // ここは待たない（ディスクにある前回の結果で先に描く）。
        try {
            UpdateState.maybeCheckAsync(app)
        } catch (t: Throwable) {
            // 確認の失敗でウィジェットの更新を止めない。
        }
        val manager = AppWidgetManager.getInstance(app) ?: return
        updateProvider(app, manager, MusicWidgetProvider::class.java, Style.ONE_UI)
        updateProvider(app, manager, MaterialMusicWidgetProvider::class.java, Style.M3)
    }

    private fun updateProvider(
        context: Context,
        manager: AppWidgetManager,
        provider: Class<*>,
        style: Style
    ) {
        val ids = try {
            manager.getAppWidgetIds(ComponentName(context, provider))
        } catch (e: Exception) {
            return
        }
        for (id in ids) {
            update(context, manager, id, style)
        }
    }

    fun update(context: Context, manager: AppWidgetManager, appWidgetId: Int, style: Style) {
        val options: Bundle = try {
            manager.getAppWidgetOptions(appWidgetId)
        } catch (e: Exception) {
            Bundle()
        }
        update(context, manager, appWidgetId, options, style)
    }

    /** Uses the options handed to onAppWidgetOptionsChanged, which are fresher
     *  than getAppWidgetOptions() on some launchers. */
    fun update(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        options: Bundle,
        style: Style
    ) {
        // v3.1.4: 強制アップデートの対象なら、通常の絵の代わりに案内カードを出す。
        // 曲・操作ボタンは出さないので、ウィジェットからは何も動かせない。
        val forced = try {
            UpdateState.forced(context)
        } catch (t: Throwable) {
            null
        }
        if (forced != null) {
            manager.updateAppWidget(appWidgetId, lockedRemoteViews(context, options, forced, style))
            return
        }
        val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            responsive(context, style)
        } else {
            legacy(context, options, style)
        }
        manager.updateAppWidget(appWidgetId, views)
    }

    /**
     * v3.1.4: 強制アップデート中の案内カード。
     *
     * 1行（高さ 120dp 未満）は横並びのカプセル、2行以上は縦積みのカードにする
     * （同じ内容でも、78dp の高さに縦積みは入らないため）。Android 12 以上は
     * サイズの地図に入れておき、One UI のハンドルで大きさを変えても崩れない
     * ようにする。タップするとリリースページ（ブラウザ）が開く。
     */
    internal fun lockedRemoteViews(
        context: Context,
        options: Bundle,
        info: UpdateInfo,
        style: Style = Style.ONE_UI
    ): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val map = HashMap<SizeF, RemoteViews>()
            for (variant in variants(style)) {
                map[SizeF(variant.widthDp, variant.heightDp)] = lockedSingle(context, variant.heightDp < 120f, info)
            }
            return RemoteViews(map)
        }
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        return lockedSingle(context, height <= 0 || height < 120, info)
    }

    /** 案内カード1枚（[wide] で 1行用の横並びを選ぶ）。 */
    internal fun lockedSingle(context: Context, wide: Boolean, info: UpdateInfo): RemoteViews {
        val views = RemoteViews(
            context.packageName,
            if (wide) R.layout.widget_locked_wide else R.layout.widget_locked
        )
        views.setTextViewText(R.id.widget_lock_title, context.getString(R.string.lock_title))
        views.setTextViewText(R.id.widget_lock_action, context.getString(R.string.lock_action))
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activityIntent(context, intent, RC_LOCK)?.let {
            views.setOnClickPendingIntent(R.id.widget_lock_root, it)
        }
        return views
    }

    /** Every size pre-built, so One UI can reflow while the user drags the handle. */
    private fun responsive(context: Context, style: Style): RemoteViews {
        val list = variants(style)
        val map = HashMap<SizeF, RemoteViews>(list.size)
        for (variant in list) {
            val views = RemoteViews(context.packageName, layoutFor(context, variant, style))
            bind(context, views, variant, style)
            map[SizeF(variant.widthDp, variant.heightDp)] = views
        }
        // The map must not be touched after the RemoteViews is created.
        return RemoteViews(map)
    }

    /** API < 31: one RemoteViews, re-picked whenever the launcher reports a new size. */
    private fun legacy(context: Context, options: Bundle, style: Style): RemoteViews {
        val variant = variantFor(options, variants(style))
        val views = RemoteViews(context.packageName, layoutFor(context, variant, style))
        bind(context, views, variant, style)
        return views
    }

    private fun variantFor(options: Bundle, list: List<Variant>): Variant {
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        if (width <= 0 || height <= 0) return list[2]

        val tall = height >= 120
        val column = when {
            width < 215 -> 0
            width < 300 -> 1
            else -> 2
        }
        return list[if (tall) 3 + column else column]
    }

    private fun bind(
        context: Context,
        views: RemoteViews,
        variant: Variant,
        style: Style
    ) {
        val m3 = style == Style.M3
        val art = NowPlaying.albumArt
        // v3.1.3: 右上の「更新あり」ドットを出すか（保存値と今の版を比べる）。
        val hasUpdate = UpdateState.hasUpdate(context)
        val colorMode = WidgetPrefs.m3Color(context)
        val artShape = if (m3) WidgetPrefs.m3ArtShape(context) else M3Style.ART_CIRCLE
        val palette = if (m3) M3Style.palette(context, colorMode, art) else null
        val container = WidgetPrefs.m3Container(context)
        val twoRows = variant.heightDp >= 120f
        val design = if (m3) {
            M3Design.resolve(WidgetPrefs.m3Design(context), variant.widthDp, twoRows)
        } else {
            M3Design.CLASSIC
        }
        val title = NowPlaying.title.ifBlank { context.getString(R.string.widget_idle_title) }
        val artistText = NowPlaying.artist
        val lines = WidgetPrefs.titleLines(context)
        val requestedArtist = WidgetPrefs.showArtist(context) && artistText.isNotBlank()
        val metrics = metrics(variant, m3, lines, container, requestedArtist)
        val showArtist = metrics.showArtist
        // v3.1-beta5: ぼかし V1 / 2色グラデ / 円形（1×X）は、標準と同じ XML
        // レイアウトで背景だけ差し替える。
        val m3Bg = if (m3) {
            M3Design.forcedBackground(design, !twoRows) ?: WidgetPrefs.m3BgSource(context)
        } else {
            M3Background.DYNAMIC
        }
        // 面の色・文字色を決めるための入力（キャンバスを描かない標準でも使う）。
        val surfaceInputs = if (m3) canvasInputs(context, variant, design, palette!!,
            title, artistText, showArtist, lines, m3Bg) else null
        val m3Ink = surfaceInputs?.let { M3Canvas.inkColor(it) } ?: palette?.onSurface ?: INK_WHITE

        // v3.1-beta1: ビットマップ描画のスタイルは、共通レイアウトに1枚の
        // キャンバスを貼って終わり（クリックは透明な当たり判定）。
        if (m3 && M3Design.isCanvas(design, !twoRows)) {
            bindCanvas(context, views, variant, design, palette!!, metrics, title, artistText,
                showArtist, lines)
            return
        }
        // v2.1-beta5: M3 の面はウィジェットそのものなので、One UI の「背景の濃さ」
        // （初期値 0%）に巻き込まれない。つねに不透明で塗る。
        val alpha = if (m3) 255 else WidgetPrefs.bgImageAlpha(context)
        // v3.1-beta4: 濃さ 100% 超の「もっと濃く」。透明度は 100% で振り切れるので、
        // それを超えた分は面の色を沈めるのに使う（300% まで）。
        val densityPercent = if (m3) 100 else WidgetPrefs.alphaPercent(context)
        val saturation = WidgetPrefs.saturationFactor(WidgetPrefs.bgSaturationPercent(context))

        // v1.5 ガラス: One UI のベース色・フチ線・文字色。透明のときは面が
        // 無いのでガラスも描かず、白文字＋影のままにする。
        val glass = if (m3) null else GlassStyle.surface(context, art)
        val glassOn = glass?.glass == true && alpha > 0        // v2.1-beta3.0.4: フラット（ガラス無し）でも面の色は塗るので、文字色は
        // 面の明るさで決める（白フラット＝濃い文字、黒フラット＝白文字）。
        val surfaceOn = glass != null && alpha > 0
        val oneUiInk = if (surfaceOn) glass!!.onBase else INK_WHITE

        // v2.0 ジャケ写ぼかし: 背景の層そのものが写真になる（One UI だけ）。
        // M3 はカラーの仕組みが別なので、この選択でも M3 の面を描いたまま。
        val albumMode = !m3 && WidgetPrefs.bgMode(context) == WidgetPrefs.BG_ALBUM
        val albumBlurred = albumMode && alpha > 0
        // v3.1-beta4: ジャケ写ぼかしの上は、写真が明るいときだけ濃い文字にする
        // （明るくしたぶん、白文字が沈むジャケ写が出てきたため）。
        var albumInk = INK_WHITE

        // 塗り・ガラスのビットマップは、レイアウトの外側余白を引いた「実寸」で描く。
        val surface = surfaceSize(variant.widthDp, variant.heightDp, variant.capsule, m3)

        // 背景の層。濃さ（alpha）は透明 / 半透明 / 背景ありを1つの値で表す。
        //
        // v2.1-beta3.0.4: グラデーションを廃止した。2枚目の層（widget_bg_gradient）
        // は、いまは「ジャケ写ぼかし」の写真を敷くときだけ使う。写真をここに
        // 置くのは、ベース層に一度色フィルターが乗ると外せない（RemoteViews の
        // 制約）ため。M3 はどの選択でも自分の面（container + surface 色）を塗る。
        if (albumMode) {
            // 写真は2枚目の層に敷く。ベース層は色フィルターが残るので使わない。
            if (art != null) {
                val blurred = WidgetBackground.albumBlur(
                    surface.first,
                    surface.second,
                    if (twoRows) 36f else null,
                    art,
                    scrim = 0x12000000 or (WidgetPrefs.densityScrim(densityPercent) shl 24),
                    saturation = saturation
                )
                if (WidgetBackground.averageLuminance(blurred) > 0.42f) {
                    albumInk = 0xFF1E1C22.toInt()
                }
                views.setViewVisibility(R.id.widget_bg_gradient, View.VISIBLE)
                views.setImageViewBitmap(R.id.widget_bg_gradient, blurred)
                views.setInt(R.id.widget_bg_gradient, "setImageAlpha", alpha)
                views.setInt(R.id.widget_bg_image, "setImageAlpha", 0)
            } else {
                // ジャケットが無いときは、いちばん近い見た目（黒ガラス）に落とす。
                views.setViewVisibility(R.id.widget_bg_gradient, View.GONE)
                views.setImageViewResource(
                    R.id.widget_bg_image,
                    WidgetPrefs.bgDrawable(variant.capsule)
                )
                views.setInt(R.id.widget_bg_image, "setColorFilter", GlassStyle.FALLBACK_BASE)
                views.setInt(R.id.widget_bg_image, "setImageAlpha", alpha)
            }
        } else {
            views.setViewVisibility(R.id.widget_bg_gradient, View.GONE)
            if (m3) {
                if (m3Bg != M3Background.DYNAMIC && surfaceInputs != null) {
                    // v3.1-beta1: ぼかし / 2色 / 手動カラーは面をビットマップで描く。
                    views.setImageViewBitmap(
                        R.id.widget_bg_image,
                        M3Canvas.surfaceBitmap(context, surfaceInputs, 2f)
                    )
                    views.setInt(R.id.widget_bg_image, "setImageAlpha", 255)
                } else {
                    // A white shape tinted with the surface colour: one drawable per
                    // container shape instead of one per shape and colour.
                    views.setImageViewResource(
                        R.id.widget_bg_image,
                        M3Style.containerDrawable(container, twoRows)
                    )
                    views.setInt(R.id.widget_bg_image, "setColorFilter", palette!!.surface)
                }
            } else {
                views.setImageViewResource(
                    R.id.widget_bg_image,
                    WidgetPrefs.bgDrawable(variant.capsule)
                )
                // v1.5: 黒 / 白 / ジャケ写 のベース色を、白い形の drawable に乗せる。
                // v3.1-beta4: 濃さ 100% 超は色を沈めて濃くする。
                views.setInt(
                    R.id.widget_bg_image,
                    "setColorFilter",
                    WidgetPrefs.densityColor(
                        glass?.base ?: context.getColor(R.color.widget_bg_base),
                        densityPercent
                    )
                )
            }
            views.setInt(R.id.widget_bg_image, "setImageAlpha", alpha)
        }

        // ガラス層（フチ線＋ツヤ）。ベースとは別の層なので、スライダーで
        // ベースを薄くしても縁は残り、ガラスらしく見える。
        // 質感「フラット」では描かない（塗りだけ）。
        if (!m3) {
            if (albumBlurred || glassOn) {
                views.setViewVisibility(R.id.widget_bg_glass, View.VISIBLE)
                views.setImageViewBitmap(
                    R.id.widget_bg_glass,
                    WidgetBackground.glass(
                        surface.first,
                        surface.second,
                        if (twoRows) 36f else null,
                        if (albumMode) true else glass!!.darkSurface,
                        WidgetPrefs.glassRim(context),
                        // v2.1: ジャケ写ぼかしの上ではミルクを薄くして、写真の色を濁らせない。
                        milk = if (albumMode) 0x0FFFFFFF else null
                    )
                )
                views.setInt(R.id.widget_bg_glass, "setImageAlpha", 255)
            } else {
                views.setViewVisibility(R.id.widget_bg_glass, View.GONE)
            }
        }

        val titleSp = metrics.titleSp
        val artistSp = metrics.artistSp
        applyRuntimeLayout(context, views, m3, twoRows, metrics)
        // v3.1-beta7: 2×2 の曲名・アーティスト名だけは、枠の角丸の内側へもう少し輌せる
        // （ジャケ写は自分の角が丸いので、そのままで収まる）。
        // v3.1-beta10: アーティスト名が曲名の横に並んだので、曲名の行（title_row）
        // ごと内側へ輌す（個別に padding を入れると、右のアーティスト名だけ
        // 余計に内側へ寄ってしまう）。
        if (m3 && twoRows && variant.widthDp < 200f) {
            val extra = px(context, m3SquareTextInsetDp(container))
            if (extra > 0) {
                views.setViewPadding(R.id.widget_title_row, extra, 0, extra, 0)
            }
        }
        // v3.1-beta9: アーティスト名を曲名の横に並べるレイアウトでは、長い名前で
        // 曲名を押しつぶさないよう、テキスト列の 45% を上限にする。
        if (metrics.artistInline) {
            val artistMaxDp = inlineArtistMaxDp(
                variant.widthDp, twoRows, m3, metrics.artDp, metrics.paddingDp,
                metrics.startExtraDp, metrics.endPaddingDp
            )
            // v3.1: 実際に出すアーティスト名の幅を測って頭打ちにする（+1.5dp は
            // 端数の丸めで1文字欠けないための余裕）。長い名前は 45% の上限まで。
            val artistDp = if (showArtist) {
                minOf(
                    artistMaxDp,
                    artistWidthDp(context, artistText, metrics.artistSp) + 1.5f
                ).coerceAtLeast(8f)
            } else {
                artistMaxDp
            }
            val maxPx = px(context, artistDp)
            views.setInt(R.id.widget_artist, "setMaxWidth", maxPx)
            if (!m3) views.setInt(R.id.widget_artist_halo, "setMaxWidth", maxPx)
            // v3.1: 曲名（wrap_content）も、短ければ詰まり・長ければ省略されるよう
            // 実行時に幅を頭打ちにする（XML の weight=1 をやめたため）。
            val titleMaxPx = px(
                context,
                inlineTitleMaxDp(
                    variant.widthDp, twoRows, m3, metrics.artDp, metrics.paddingDp,
                    metrics.startExtraDp, metrics.endPaddingDp,
                    if (showArtist) artistDp else 0f, showArtist
                )
            )
            views.setInt(R.id.widget_title, "setMaxWidth", titleMaxPx)
            if (!m3) views.setInt(R.id.widget_title_halo, "setMaxWidth", titleMaxPx)
        }
        if (m3) {
            views.setTextViewText(R.id.widget_title, title)
            views.setTextColor(R.id.widget_title, m3Ink)
            views.setInt(R.id.widget_title, "setMaxLines", metrics.titleLines)
            views.setTextViewTextSize(
                R.id.widget_title,
                android.util.TypedValue.COMPLEX_UNIT_SP,
                titleSp
            )
            // v2.1: 曲名の下のアーティスト名（M3 は色だけ決める）。
            views.setTextViewText(R.id.widget_artist, artistText)
            views.setTextColor(R.id.widget_artist, artistInk(m3Ink))
            views.setTextViewTextSize(
                R.id.widget_artist,
                android.util.TypedValue.COMPLEX_UNIT_SP,
                artistSp
            )
            views.setViewVisibility(
                R.id.widget_artist,
                if (showArtist) View.VISIBLE else View.GONE
            )
        } else {
            // v1.5.1: 白文字には読みやすさのための影を、白ガラスの濃い文字には
            // 影を付けない。同じ大きさの TextView を2枚重ねて片方だけ出す
            // （TextView.setShadowLayer は RemoteViews から呼べないため）。
            val ink = if (albumMode) albumInk else oneUiInk
            val halo = ink == INK_WHITE
            views.setTextViewText(R.id.widget_title, title)
            views.setTextColor(R.id.widget_title, ink)
            views.setTextViewText(R.id.widget_title_halo, title)
            views.setTextColor(R.id.widget_title_halo, ink)
            views.setInt(R.id.widget_title, "setMaxLines", metrics.titleLines)
            views.setInt(R.id.widget_title_halo, "setMaxLines", metrics.titleLines)
            views.setTextViewTextSize(
                R.id.widget_title,
                android.util.TypedValue.COMPLEX_UNIT_SP,
                titleSp
            )
            views.setTextViewTextSize(
                R.id.widget_title_halo,
                android.util.TypedValue.COMPLEX_UNIT_SP,
                titleSp
            )
            views.setViewVisibility(
                R.id.widget_title,
                if (halo) View.GONE else View.VISIBLE
            )
            views.setViewVisibility(
                R.id.widget_title_halo,
                if (halo) View.VISIBLE else View.GONE
            )
            // v2.1: アーティスト名も影あり／なしの2枚を切り替える。
            views.setTextViewText(R.id.widget_artist, artistText)
            views.setTextColor(R.id.widget_artist, artistInk(ink))
            views.setTextViewText(R.id.widget_artist_halo, artistText)
            views.setTextColor(R.id.widget_artist_halo, artistInk(ink))
            for (id in intArrayOf(R.id.widget_artist, R.id.widget_artist_halo)) {
                views.setTextViewTextSize(
                    id,
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                    artistSp
                )
            }
            views.setViewVisibility(
                R.id.widget_artist,
                if (showArtist && !halo) View.VISIBLE else View.GONE
            )
            views.setViewVisibility(
                R.id.widget_artist_halo,
                if (showArtist && halo) View.VISIBLE else View.GONE
            )
        }

        if (art != null) {
            // v2.1-beta3.0.4: 小さいウィジェットには小さいジャケ写だけを渡す。
            // 6サイズ分の RemoteViews に 320px の板を6枚入れると 2MB を超え、
            // ランチャーへの受け渡しが重くなる（大きな実機ほど顕著）。
            val artDpForPixels = if (metrics.artDp > 0f) metrics.artDp
            else if (m3) m3ArtDp(variant.widthDp, twoRows, container) else 62f
            views.setImageViewBitmap(R.id.widget_art, shaped(art, artShape, artPixelSize(artDpForPixels)))
        } else {
            views.setImageViewResource(R.id.widget_art, M3Style.placeholder(artShape))
        }

        val playing = NowPlaying.isPlaying
        val playIcon = if (playing) R.drawable.ic_m3_pause else R.drawable.ic_m3_play
        if (m3 && palette != null) {
            // Play/Pause FAB: shape + icon drawn into one bitmap, so カプセル /
            // スクエア / 角丸 / スカラップ and any accent colour (incl. ジャケ写) work.
            views.setImageViewBitmap(
                R.id.widget_play,
                M3Fab.bitmap(
                    context,
                    WidgetPrefs.m3ButtonShape(context),
                    palette.accent,
                    playIcon,
                    palette.onAccent
                )
            )
            views.setImageViewResource(R.id.widget_prev, R.drawable.ic_m3_previous)
            views.setImageViewResource(R.id.widget_next, R.drawable.ic_m3_next)
            views.setInt(R.id.widget_prev, "setColorFilter", m3Ink)
            views.setInt(R.id.widget_next, "setColorFilter", m3Ink)
        } else {
            views.setImageViewResource(
                R.id.widget_play,
                if (playing) R.drawable.ic_pause else R.drawable.ic_play
            )
            views.setImageViewResource(R.id.widget_prev, R.drawable.ic_previous)
            views.setImageViewResource(R.id.widget_next, R.drawable.ic_next)
            // 白ガラスではアイコンを濃い色に。フラット / 黒 / ジャケ写は白。
            val iconInk = if (albumMode) albumInk else oneUiInk
            views.setInt(R.id.widget_play, "setColorFilter", iconInk)
            views.setInt(R.id.widget_prev, "setColorFilter", iconInk)
            views.setInt(R.id.widget_next, "setColorFilter", iconInk)
        }

        views.setOnClickPendingIntent(R.id.widget_prev, actionIntent(context, ACTION_PREVIOUS, RC_PREVIOUS))
        views.setOnClickPendingIntent(R.id.widget_play, actionIntent(context, ACTION_TOGGLE, RC_TOGGLE))
        views.setOnClickPendingIntent(R.id.widget_next, actionIntent(context, ACTION_NEXT, RC_NEXT))

        openIntent(context)?.let { open ->
            views.setOnClickPendingIntent(R.id.widget_art, open)
            views.setOnClickPendingIntent(R.id.widget_title, open)
            if (!m3) views.setOnClickPendingIntent(R.id.widget_title_halo, open)
            views.setOnClickPendingIntent(R.id.widget_root, open)
        }

        // v3.1.3: 右上の「更新あり」ドット（案D・直径22dp）。
        // 更新があるときだけ出し、タップでアプリの更新確認ダイアログを開く。
        bindUpdateDot(context, views, hasUpdate)

        // v2.1-beta5: 曲の進み具合の極細バー（設定で ON/OFF）。
        bindProgress(
            context, views, m3, variant,
            palette = if (m3) palette else null,
            ink = if (m3) m3Ink else (if (albumMode) INK_WHITE else oneUiInk)
        )
    }

    /**
     * v3.1-beta1: キャンバス描画スタイルの入力（プレビューと本番で同じ）。
     */
    internal fun canvasInputs(
        context: Context,
        variant: Variant,
        design: String,
        palette: M3Style.Palette,
        title: String,
        artist: String,
        showArtist: Boolean,
        lines: Int,
        /** v3.1-beta5: スタイルが背景を固定しているときの上書き。 */
        bgSource: String = WidgetPrefs.m3BgSource(context)
    ): M3Canvas.Inputs {
        val twoRows = variant.heightDp >= 120f
        val resolved = M3Design.resolve(design, variant.widthDp, twoRows)
        return M3Canvas.Inputs(
            design = resolved,
            widthDp = variant.widthDp,
            heightDp = variant.heightDp,
            twoRows = twoRows,
            palette = palette,
            bgSource = bgSource,
            manualColor = WidgetPrefs.m3ManualColor(context),
            container = WidgetPrefs.m3Container(context),
            artShape = WidgetPrefs.m3ArtShape(context),
            buttonShape = WidgetPrefs.m3ButtonShape(context),
            art = NowPlaying.albumArt,
            title = title,
            artist = artist,
            showArtist = showArtist,
            playing = NowPlaying.isPlaying,
            saturation = WidgetPrefs.saturationFactor(WidgetPrefs.bgSaturationPercent(context)),
            // v3.1.3: ウィジェットとプレビューの両方で同じ判定を見る。
            updateAvailable = UpdateState.hasUpdate(context)
        )
    }

    /**
     * キャンバスの解像度（dp あたり px）。
     *
     * v3.1-beta2: 長辺が [MAX_CANVAS_PX] を超えないようにする（1×4 などの横長で
     * density 2.8 のまま描くと 1枚 1MB を超え、6サイズぶんの受け渡しが重くなる）。
     */
    internal fun canvasScale(
        context: Context,
        widthDp: Float = 340f,
        heightDp: Float = 78f
    ): Float {
        val density = context.resources.displayMetrics.density
        val longest = maxOf(widthDp, heightDp).coerceAtLeast(1f)
        return min(min(density, 2f), MAX_CANVAS_PX / longest).coerceAtLeast(1f)
    }

    /**
     * v3.1-beta1: ビットマップ描画のスタイルを貼る。
     *
     * 見た目は [M3Canvas] が1枚に描き、タップ範囲は wrapper の padding で
     * 切り抜いた透明な View に任せる（RemoteViews でも自由な位置に置ける）。
     */
    private fun bindCanvas(
        context: Context,
        views: RemoteViews,
        variant: Variant,
        design: String,
        palette: M3Style.Palette,
        metrics: Metrics,
        title: String,
        artist: String,
        showArtist: Boolean,
        lines: Int
    ) {
        val inputs = canvasInputs(context, variant, design, palette, title, artist, showArtist, lines)
        views.setImageViewBitmap(
            R.id.widget_canvas,
            M3Canvas.renderCached(
                context, inputs, canvasScale(context, variant.widthDp, variant.heightDp)
            )
        )

        val density = context.resources.displayMetrics.density
        val wPx = (variant.widthDp * density).toInt()
        val hPx = (variant.heightDp * density).toInt()
        val hits = M3Canvas.hits(inputs)
        hits.forEach { hit ->
            // v3.1.3: 4つ目は「更新あり」ドット（絵は M3Canvas が描いている）。
            val wrapper: Int
            val child: Int
            val intent: PendingIntent?
            when (hit.action) {
                M3Canvas.ACTION_PREV -> {
                    wrapper = R.id.widget_hit_wrap_prev
                    child = R.id.widget_prev
                    intent = actionIntent(context, ACTION_PREVIOUS, RC_PREVIOUS)
                }
                M3Canvas.ACTION_TOGGLE -> {
                    wrapper = R.id.widget_hit_wrap_play
                    child = R.id.widget_play
                    intent = actionIntent(context, ACTION_TOGGLE, RC_TOGGLE)
                }
                M3Canvas.ACTION_NEXT -> {
                    wrapper = R.id.widget_hit_wrap_next
                    child = R.id.widget_next
                    intent = actionIntent(context, ACTION_NEXT, RC_NEXT)
                }
                else -> {
                    wrapper = R.id.widget_hit_wrap_update
                    child = R.id.widget_update_hit
                    intent = updateCheckIntent(context)
                }
            }
            val left = (hit.left * density).toInt().coerceAtLeast(0)
            val top = (hit.top * density).toInt().coerceAtLeast(0)
            val right = (wPx - hit.right * density).toInt().coerceAtLeast(0)
            val bottom = (hPx - hit.bottom * density).toInt().coerceAtLeast(0)
            views.setViewPadding(wrapper, left, top, right, bottom)
            intent?.let { views.setOnClickPendingIntent(child, it) }
        }
        // 更新が無いときは、ドットの当たり判定も出さない（layout の既定は GONE）。
        views.setViewVisibility(
            R.id.widget_hit_wrap_update,
            if (inputs.updateAvailable) View.VISIBLE else View.GONE
        )

        openIntent(context)?.let { open ->
            views.setOnClickPendingIntent(R.id.widget_canvas, open)
            views.setOnClickPendingIntent(R.id.widget_root, open)
        }

        bindProgress(context, views, m3 = true, variant = variant, palette = palette,
            ink = M3Canvas.inkColor(inputs), circleArtInputs = inputs)
    }

    /**
     * v3.1-beta1: 曲の進み具合のバー。
     *
     * 位置はウィジェットの底辺ぴったり（レイアウトの ImageView は 4dp・余白0）。
     * 角丸からはみ出さないよう、ビットマップの左右を少し内側にして描く。
     * バーだけは 1秒ごとに部分的に差し替える（[updateProgressOnly]）。
     */
    private fun bindProgress(
        context: Context,
        views: RemoteViews,
        m3: Boolean,
        variant: Variant,
        palette: M3Style.Palette?,
        ink: Int,
        /** v3.1: 円形 2 の外周リングを描くための入力（キャンバス経由のときだけ）。 */
        circleArtInputs: M3Canvas.Inputs? = null
    ) {
        val fraction = NowPlaying.progressFraction()
        // v3.1-beta4: 外側が透明なスタイル（円形・レコード）は、底辺の
        // まっすぐなバーが浮いて見えるので出さない。
        val design = M3Design.resolve(
            WidgetPrefs.m3Design(context), variant.widthDp, variant.heightDp >= 120f
        )
        if (!WidgetPrefs.showProgress(context) || fraction < 0f) {
            views.setViewVisibility(R.id.widget_progress, View.GONE)
            return
        }
        // v3.1: 円形 2 は底辺のバーではなく、丸ジャケの外周にリングを描く。
        if (variant.heightDp >= 120f && design == M3Design.CIRCLE_ART && circleArtInputs != null) {
            views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
            views.setImageViewBitmap(
                R.id.widget_progress,
                M3Canvas.progressRing(circleArtInputs, fraction, ringScale(context, variant))
            )
            return
        }
        val transparentStyle = variant.heightDp >= 120f &&
            (design == M3Design.CIRCLE || design == M3Design.VINYL)
        if (transparentStyle) {
            views.setViewVisibility(R.id.widget_progress, View.GONE)
            return
        }
        views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
        views.setImageViewBitmap(
            R.id.widget_progress,
            progressStrip(
                widthDp = variant.widthDp,
                fraction = fraction,
                track = if (m3) (ink and 0x00FFFFFF) or (0x38 shl 24)
                else (ink and 0x00FFFFFF) or (0x3D shl 24),
                fill = if (m3 && palette != null) palette.accent
                else (ink and 0x00FFFFFF) or (0xF2 shl 24),
                scale = progressScale(context),
                insetDp = progressInsetDp(containerRadiusDp(context, variant, m3))
            )
        )
    }

    private fun progressScale(context: Context): Float =
        min(context.resources.displayMetrics.density, 2f)

    /**
     * v3.1: 円形 2 のリングの解像度。毎秒差し替えるので、キャンバス（2倍）より
     * 一段低い 1.5 倍までにして、受け渡すビットマップを軽くする。
     */
    private fun ringScale(context: Context, variant: Variant): Float =
        min(canvasScale(context, variant.widthDp, variant.heightDp), 1.5f)

    /**
     * v3.1-beta1: 底辺のバーの左右の余白（dp）。
     *
     * バーは底辺ぴったりなので、枠の角丸に沿って内側から始めないと、角の外側に
     * はみ出して見える。y = 高さ−4dp のところで枠の内側になる x を角丸から逆算する。
     */
    internal fun progressInsetDp(cornerRadiusDp: Float): Float {
        val r = cornerRadiusDp.coerceAtLeast(8f)
        val dy = 4f
        val inside = r - kotlin.math.sqrt((2f * r * dy - dy * dy).coerceAtLeast(0f))
        return (inside + 2f).coerceIn(10f, r + 2f)
    }

    /** 底辺ぴったりのバー1枚（左右は角丸の内側に収める）。 */
    internal fun progressStrip(
        widthDp: Float,
        fraction: Float,
        track: Int,
        fill: Int,
        scale: Float = 2f,
        insetDp: Float = 14f
    ): Bitmap {
        val w = (widthDp * scale).toInt().coerceAtLeast(8)
        val h = (4f * scale).toInt().coerceAtLeast(4)
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val inset = insetDp * scale
        val rect = RectF(inset, 0f, w - inset, h.toFloat())
        val radius = h / 2f
        canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = track })
        val played = rect.width() * fraction.coerceIn(0f, 1f)
        if (played > 0f) {
            canvas.save()
            canvas.clipRect(inset, 0f, inset + played, h.toFloat())
            canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
            canvas.restore()
        }
        return output
    }

    /**
     * v3.1-beta1: 再生中の1秒更新。ウィジェット全体ではなく、進み具合のバー
     * （widget_progress）だけを partiallyUpdateAppWidget で差し替える。
     */
    fun updateProgressOnly(context: Context) {
        if (!WidgetPrefs.showProgress(context)) return
        // v3.1.4: 強制アップデート中の案内カードにはバーが無い。部分更新もしない。
        if (try { UpdateState.forced(context) } catch (t: Throwable) { null } != null) return
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return
        updateProgressProvider(app, manager, MusicWidgetProvider::class.java, Style.ONE_UI)
        updateProgressProvider(app, manager, MaterialMusicWidgetProvider::class.java, Style.M3)
    }

    private fun updateProgressProvider(
        context: Context,
        manager: AppWidgetManager,
        provider: Class<*>,
        style: Style
    ) {
        val ids = try {
            manager.getAppWidgetIds(ComponentName(context, provider))
        } catch (e: Exception) {
            return
        }
        if (ids.isEmpty()) return
        val fraction = NowPlaying.progressFraction()
        if (fraction < 0f) return
        // いま置かれているウィジェットの実寸（dp）からバーの幅を出す。
        val m3 = style == Style.M3
        for (id in ids) {
            val options: Bundle = try {
                manager.getAppWidgetOptions(id)
            } catch (e: Exception) {
                Bundle()
            }
            var widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).toFloat()
            if (widthDp <= 0f) widthDp = 255f
            widthDp = widthDp.coerceIn(120f, 480f)
            // 実際に置かれているサイズの寸法で文字色を出す（スタイルによって面の色が違う）。
            val variant = variantFor(options, variants(style))
            // v3.1-beta5: 部分更新でも、本番と同じレイアウトの widget_progress を触る。
            val views = RemoteViews(context.packageName, layoutFor(context, variant, style))
            val palette = if (m3) M3Style.palette(context, WidgetPrefs.m3Color(context), NowPlaying.albumArt) else null
            // 外側が透明な2×2スタイルは、バーを出さない（全体の更新と同じ判断）。
            var design = M3Design.CLASSIC
            if (m3) {
                design = M3Design.resolve(
                    WidgetPrefs.m3Design(context), variant.widthDp, variant.heightDp >= 120f
                )
                if (variant.heightDp >= 120f && design == M3Design.CIRCLE_ART) {
                    // v3.1: 円形 2 はリングだけを毎秒差し替える。
                    val ringInputs = canvasInputs(
                        context, variant, design, palette!!,
                        NowPlaying.title, NowPlaying.artist, WidgetPrefs.showArtist(context),
                        WidgetPrefs.titleLines(context),
                        M3Design.forcedBackground(design, false) ?: WidgetPrefs.m3BgSource(context)
                    )
                    views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                    views.setImageViewBitmap(
                        R.id.widget_progress,
                        M3Canvas.progressRing(ringInputs, fraction, ringScale(context, variant))
                    )
                    try {
                        manager.partiallyUpdateAppWidget(id, views)
                    } catch (e: Exception) {
                        // ランチャーによっては部分更新を持たない。次の全体更新で追いつく。
                    }
                    continue
                }
                if (variant.heightDp >= 120f &&
                    (design == M3Design.CIRCLE || design == M3Design.VINYL)
                ) continue
            }
            val ink = if (m3) {
                M3Canvas.inkColor(
                    canvasInputs(
                        context, variant, design, palette!!,
                        NowPlaying.title, NowPlaying.artist, WidgetPrefs.showArtist(context),
                        WidgetPrefs.titleLines(context),
                        M3Design.forcedBackground(design, variant.heightDp < 120f)
                            ?: WidgetPrefs.m3BgSource(context)
                    )
                )
            } else {
                INK_WHITE
            }
            views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
            views.setImageViewBitmap(
                R.id.widget_progress,
                progressStrip(
                    widthDp = widthDp,
                    fraction = fraction,
                    track = (ink and 0x00FFFFFF) or (if (m3) 0x38 shl 24 else 0x3D shl 24),
                    fill = if (m3 && palette != null) palette.accent
                    else (ink and 0x00FFFFFF) or (0xF2 shl 24),
                    scale = progressScale(context),
                    insetDp = progressInsetDp(containerRadiusDp(context, variant, m3))
                )
            )
            try {
                manager.partiallyUpdateAppWidget(id, views)
            } catch (e: Exception) {
                // ランチャーによっては部分更新を持たない。次の全体更新で追いつく。
            }
        }
    }

    /** そのウィジェットの枠の角丸（dp）。M3 は設定の枠、One UI はカプセル/カード。 */
    internal fun containerRadiusDp(context: Context, variant: Variant, m3: Boolean): Float {
        val twoRows = variant.heightDp >= 120f
        if (!m3) return if (variant.capsule) variant.heightDp / 2f else 36f
        return when (WidgetPrefs.m3Container(context)) {
            M3Style.CONTAINER_PILL -> if (twoRows) 44f else variant.heightDp / 2f
            M3Style.CONTAINER_SQUARE -> 12f
            else -> 28f
        }
    }

    private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MediaActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * v3.1.3: 「更新あり」ドットをタップしたときに開く、アプリの更新確認ダイアログ。
     *
     * リリースページを直接ブラウザで開いてもよいが、アプリ側のダイアログなら
     * 新しい版の内容（リリースノート）と「GitHub を開く」がその場で読める。
     * アプリは起動時に自分で最新版を見に行くので、開いた数秒後には内容が揃う。
     */
    private fun updateCheckIntent(context: Context): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_OPEN_UPDATE, true)
        return activityIntent(context, intent, RC_UPDATE)
    }

    /**
     * v3.1.3: 右上の「更新あり」ドット（案D・直径22dp）。
     * 更新が無いときは GONE（タップも受け取らない）。
     */
    private fun bindUpdateDot(context: Context, views: RemoteViews, visible: Boolean) {
        views.setViewVisibility(
            R.id.widget_update_dot,
            if (visible) View.VISIBLE else View.GONE
        )
        if (!visible) return
        updateCheckIntent(context)?.let {
            views.setOnClickPendingIntent(R.id.widget_update_dot, it)
        }
    }

    /**
     * Tapping the artwork / title / empty area opens the app that is actually
     * playing (Apple Music, Spotify, Amazon Music or LINE MUSIC).
     */
    private fun openIntent(context: Context): PendingIntent? {
        val packageName = NowPlaying.packageName
        val launch = context.packageManager
            .getLaunchIntentForPackage(packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        if (launch != null) {
            return activityIntent(context, launch)
        }

        // Not visible to this app: use the session's own activity link.
        SessionAccess.activeController(context)?.sessionActivity?.let { return it }

        val market = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=" + packageName)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return activityIntent(context, market)
    }

    private fun activityIntent(
        context: Context,
        intent: Intent,
        requestCode: Int = RC_OPEN
    ): PendingIntent? {
        return try {
            PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Center-crops the cover into the shape the user picked: a circle for One UI,
     * and 丸 / 角丸 / スクエア / スカラップ for Material 3.
     */
    internal fun shaped(source: Bitmap, shape: String, px: Int = ART_SIZE_PX): Bitmap {
        val size = px.coerceIn(96, ART_SIZE_PX)
        if (cachedArt != null && cachedSource === source && cachedShape == shape && cachedPx == size) {
            cachedArt?.let { if (it.width == size) return it }
        }
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

        val scale = size.toFloat() / min(source.width, source.height).toFloat()
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                (size - source.width * scale) / 2f,
                (size - source.height * scale) / 2f
            )
        }
        shader.setLocalMatrix(matrix)
        paint.shader = shader
        Shapes.drawShape(canvas, shape, RectF(0f, 0f, size.toFloat(), size.toFloat()), paint)

        cachedSource = source
        cachedShape = shape
        cachedPx = size
        cachedArt = output
        return output
    }
}
