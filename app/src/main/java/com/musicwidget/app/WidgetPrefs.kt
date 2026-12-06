package com.musicwidget.app

import android.content.Context
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * User-chosen look of the widget, kept in SharedPreferences so the launcher can
 * rebuild the RemoteViews at any time (including after a reboot) with the same
 * background the user picked in [MainActivity].
 *
 * v1.2: the widget draws its background as a full-size ImageView layer behind
 * the content, so one continuous alpha value (0..255) covers all three modes:
 * 透明 = 0, 背景あり = 255, 半透明 = the percentage picked on the slider.
 */
object WidgetPrefs {

    private const val PREFS = "widget_prefs"
    private const val KEY_BG_MODE = "bg_mode"
    private const val KEY_BG_ALPHA = "bg_alpha"

    /** v2.1-beta3.0.4 で廃止（グラデーション削除）。読み書きしない。 */
    private const val KEY_BG_GRADIENT_LEGACY = "bg_gradient"
    private const val KEY_ONEUI_GLASS = "oneui_glass"
    private const val KEY_ONEUI_TEXTURE = "oneui_texture"
    private const val KEY_ONEUI_TONE = "oneui_tone"
    private const val KEY_GLASS_RIM = "glass_rim"
    private const val KEY_M3_COLOR = "m3_color"
    private const val KEY_M3_CONTAINER = "m3_container"
    private const val KEY_M3_ART_SHAPE = "m3_art_shape"
    private const val KEY_M3_BUTTON_SHAPE = "m3_button_shape"
    private const val KEY_LAST_MUSIC_APP = "last_music_package"
    private const val KEY_ENABLED_PLAYERS = "enabled_players"
    private const val KEY_TITLE_LINES = "title_lines"
    private const val KEY_SHOW_ARTIST = "show_artist"

    /** v2.1-beta5: ジャケ写ぼかし背景の彩度（0..300、100 = 控えめ、130 = これまで）。 */
    private const val KEY_BG_SATURATION = "bg_saturation"

    /** v2.1-beta5: 曲の進み具合を出す極細プログレスバー。 */
    private const val KEY_SHOW_PROGRESS = "show_progress"

    /** v3.1-beta1: M3 のスタイル（標準 / ぼかしV1 / 2色 / 円形 / レコード）。 */
    private const val KEY_M3_DESIGN = "m3_design"

    /** v3.1-beta1: M3 の背景色ソース（Material You / アルバム色 / 2色 / ぼかし / 手動）。 */
    private const val KEY_M3_BG = "m3_bg_source"

    /** v3.1-beta1: 手動カラーの色（ARGB）。 */
    private const val KEY_M3_MANUAL = "m3_manual_color"

    /**
     * v3.1.1: 前回起動したときの versionCode。
     *「v3.1.1 に更新しました」を一度だけ出すために使う（[UpdateNotice]）。
     */
    private const val KEY_LAST_SEEN_VERSION = "last_seen_version_code"

    /** No background: the wallpaper shows through. */
    const val BG_TRANSPARENT = "transparent"

    /** One UI / M3 style surface with a user-set opacity (slider). */
    const val BG_TRANSLUCENT = "translucent"

    /** Opaque surface (dark pill for One UI, M3 surface for Material 3). */
    const val BG_SOLID = "solid"

    /**
     * v2.0 ジャケ写ぼかし: the current album art, blurred and centre-cropped to the
     * pill / card shape, under a thin dark scrim. One UI only — Material 3 has its
     * own colour system, so it keeps painting its surface there.
     */
    const val BG_ALBUM = "album_blur"

    /**
     * v2.2-beta: 「透明 / 半透明 / 背景あり」の3区分をやめた。背景は
     *  **標準（スライダーの濃さ）** と **ジャケ写ぼかし** の2つだけで、
     *  濃さ 0% が完全な透明、100% が最大の濃さ。旧「透明」は 0%、
     *  旧「背景あり」は 100% として引き継ぐ（[migrate]）。
     */
    val BG_MODES = listOf(BG_TRANSLUCENT, BG_ALBUM)

    /** 濃さの初期値: 0%（何も敷かない、これまでどおりの見た目）。 */
    const val DEFAULT_ALPHA_PERCENT = 0

    /**
     * v2.2-beta: 旧バージョンが保存した bg_mode を新しい2択へ移す。
     * 透明 → 濃さ 0%、背景あり → 濃さ 100%。何度呼んでも安全。
     */
    private fun migrate(context: Context) {
        val store = prefs(context)
        val stored = store.getString(KEY_BG_MODE, null)
        if (stored == BG_TRANSPARENT || stored == BG_SOLID) {
            store.edit()
                .putString(KEY_BG_MODE, BG_TRANSLUCENT)
                .putInt(KEY_BG_ALPHA, if (stored == BG_SOLID) 100 else 0)
                .apply()
        }
    }

    fun bgMode(context: Context): String {
        migrate(context)
        val stored = prefs(context).getString(KEY_BG_MODE, BG_TRANSLUCENT)
        return if (stored != null && BG_MODES.contains(stored)) stored else BG_TRANSLUCENT
    }

    fun setBgMode(context: Context, mode: String) {
        // 旧値も受け付ける（設定画面から来るのは 標準 / ジャケ写ぼかし だけ）。
        if (!BG_MODES.contains(mode) && mode != BG_TRANSPARENT && mode != BG_SOLID) return
        prefs(context).edit().putString(KEY_BG_MODE, mode).apply()
    }

    /** 濃さ 0..100。0 は完全に透明、100 で一番濃く塗る（v3.1-beta5 で 0〜100% に戻した）。 */
    fun alphaPercent(context: Context): Int {
        migrate(context)
        return prefs(context).getInt(KEY_BG_ALPHA, DEFAULT_ALPHA_PERCENT)
            .coerceIn(ALPHA_RANGE.first, ALPHA_RANGE.last)
    }

    fun setAlphaPercent(context: Context, percent: Int) {
        prefs(context).edit()
            .putString(KEY_BG_MODE, bgMode(context))
            .putInt(KEY_BG_ALPHA, percent.coerceIn(ALPHA_RANGE.first, ALPHA_RANGE.last))
            .apply()
    }

    /**
     * 濃さスライダーの範囲。
     *
     * v3.1-beta4 で 300% まで広げたが、本人の「濃さは100でいい 彩度が300」で
     * v3.1-beta5 は 0〜100% に戻した（100% 超の濃さは彩度側で出せる）。
     */
    val ALPHA_RANGE = 0..100

    /**
     * 100% を超えた濃さの倍率（1.0..1.8）。
     *
     * いまは 0〜100% なので常に 1。古い設定（beta4 の 300% など）を読み込んでも
     * 壊れないよう、計算だけ残しておく（alphaPercent が 100 に丸める）。
     */
    fun densityFactor(percent: Int): Float {
        val p = percent.coerceIn(ALPHA_RANGE.first, ALPHA_RANGE.last)
        if (p <= 100) return 1f
        return 1f + (p - 100) / 200f * 0.8f
    }

    /**
     * v3.1-beta4: 濃さに応じた面の色。100% 以下はそのまま、超えると暗く・濃くする。
     * 黒系はさらに黒く、白系はグレーへ沈む（どちらも「濃い」に見える）。
     */
    fun densityColor(base: Int, percent: Int): Int {
        val factor = densityFactor(percent)
        if (factor <= 1f) return base
        // 1.0 → 0.55 まで落とす（300%）。RGB を同じ比率で下げるので色味は保つ。
        val scale = (1f - (factor - 1f) / 0.8f * 0.45f).coerceIn(0.45f, 1f)
        fun channel(shift: Int): Int {
            val v = (base shr shift) and 0xFF
            return (v * scale).toInt().coerceIn(0, 255)
        }
        return (base and 0xFF000000.toInt()) or
            (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /**
     * v3.1-beta4: ジャケ写ぼかしに足す追加の幕（黒のアルファ）。
     * 100% で 0、300% で 0x66（40%）。
     */
    fun densityScrim(percent: Int): Int {
        val p = percent.coerceIn(ALPHA_RANGE.first, ALPHA_RANGE.last)
        if (p <= 100) return 0
        return (((p - 100) / 200f) * 0x66).toInt().coerceIn(0, 0x66)
    }

    /**
     * v1.5 One UI ガラス: which glass look the One UI widget paints with
     * (フラット / 黒ガラス / 白ガラス / ジャケ写カラー). Material 3 has its own
     * surface colours and ignores this.
     */
    /**
     * v2.1-beta3.0.4: One UI の見た目は「質感（ガラス / フラット）」と
     * 「色（自動 / 黒 / 白）」の2つに分かれた。
     *
     * 前のバージョンは `oneui_glass` 1つに auto / off / black / white を
     * 詰めていたので、初回だけ読み替えて新しい2つのキーへ移す:
     *
     *   auto  → ガラス + 自動（これまでどおり端末に合わせる）
     *   black → ガラス + 黒
     *   white → ガラス + 白
     *   off   → フラット + 自動（旧フラットは黒固定だったが、いまは端末に合わせる）
     *   album → ガラス + 黒（v2.0-beta2 で廃止したジャケ写ガラス）
     *
     * `oneui_glass` はあとから読まれないよう、移したら消す（何度呼んでも安全）。
     */
    private fun migrateGlass(context: Context) {
        val store = prefs(context)
        if (!store.contains(KEY_ONEUI_GLASS)) return
        val stored = store.getString(KEY_ONEUI_GLASS, null)
        val texture: String
        val tone: String
        when (stored) {
            GlassStyle.GLASS_OFF -> {
                texture = GlassStyle.TEXTURE_FLAT
                tone = GlassStyle.TONE_AUTO
            }

            GlassStyle.GLASS_BLACK, GlassStyle.GLASS_ALBUM_LEGACY -> {
                texture = GlassStyle.TEXTURE_GLASS
                tone = GlassStyle.TONE_BLACK
            }

            GlassStyle.GLASS_WHITE -> {
                texture = GlassStyle.TEXTURE_GLASS
                tone = GlassStyle.TONE_WHITE
            }

            else -> {
                texture = GlassStyle.TEXTURE_GLASS
                tone = GlassStyle.TONE_AUTO
            }
        }
        store.edit()
            .putString(KEY_ONEUI_TEXTURE, texture)
            .putString(KEY_ONEUI_TONE, tone)
            .remove(KEY_ONEUI_GLASS)
            .apply()
    }

    /** 質感: ガラス（ツヤ・フチ線あり）/ フラット（塗りだけ）。 */
    fun oneUiTexture(context: Context): String {
        migrateGlass(context)
        val stored = prefs(context).getString(KEY_ONEUI_TEXTURE, GlassStyle.TEXTURE_GLASS)
        return if (stored != null && GlassStyle.TEXTURES.contains(stored)) {
            stored
        } else {
            GlassStyle.TEXTURE_GLASS
        }
    }

    fun setOneUiTexture(context: Context, value: String) {
        if (!GlassStyle.TEXTURES.contains(value)) return
        migrateGlass(context)
        prefs(context).edit().putString(KEY_ONEUI_TEXTURE, value).apply()
    }

    /** 色: 自動（端末のライト / ダークに追従）/ 黒 / 白。 */
    fun oneUiTone(context: Context): String {
        migrateGlass(context)
        val stored = prefs(context).getString(KEY_ONEUI_TONE, GlassStyle.TONE_AUTO)
        return if (stored != null && GlassStyle.TONES.contains(stored)) stored else GlassStyle.TONE_AUTO
    }

    fun setOneUiTone(context: Context, value: String) {
        if (!GlassStyle.TONES.contains(value)) return
        migrateGlass(context)
        prefs(context).edit().putString(KEY_ONEUI_TONE, value).apply()
    }

    /** ガラスのフチ線: the crisp 1dp border around the glass surface. */
    fun glassRim(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GLASS_RIM, true)

    fun setGlassRim(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GLASS_RIM, enabled).apply()
    }

    /**
     * Image alpha of the background layer, 0..255.
     *
     * Applied with `ImageView.setImageAlpha()` (a @RemotableViewMethod since
     * API 16), which is what allows a continuous slider value inside
     * RemoteViews instead of a fixed set of drawables.
     */
    fun bgImageAlpha(context: Context): Int = alphaForPercent(alphaPercent(context))

    /**
     * v2.0-beta2: slider 0..100 → image alpha 0..255.
     *
     * 前の `p^0.7` カーブは上側に寄っていて、30% と 50% の見た目の差が小さく、
     * 80% と 90% では「残りの透け」が 1/3 に減って急に濃く見えていた。
     * いまは残りの透け `(1 - p)` を 2.2 乗で潰すカーブ:
     *
     *   30% → 62% / 50% → 80% / 80% → 94% / 90% → 96%（カバー率）
     *
     * 下と中はぐんと上がって 30↔50 がはっきり違い、上はゆるやかに寝るので
     * 80↔90 はなめらかに見える。0 は 0 のまま（完全に透明）。
     *
     * v3.1-beta7: 100% のときに **アルファ 255（完全不透明）** になるようにした。
     * beta6 までは上限が 0.95（242）だったため、濃さを 100% にしても壁紙が
     * うっすら透けて「半透明」に見えていた（本人の実機スクショ 2026-12-01）。
     */
    fun alphaForPercent(percent: Int): Int {
        val p = percent.coerceIn(ALPHA_RANGE.first, ALPHA_RANGE.last)
        if (p == 0) return 0
        val eased = 1f - (1f - (p.coerceAtMost(100)) / 100f).pow(2.2f)
        val value = FROST_FLOOR + (FROST_CEIL - FROST_FLOOR) * eased
        return (value * 255f).roundToInt().coerceIn(0, 255)
    }

    /** Coverage of the lightest and densest slider position (fraction). */
    private const val FROST_FLOOR = 0.12f

    /** v3.1-beta7: 100% で 255（完全な不透明）。 */
    private const val FROST_CEIL = 1.0f

    /**
     * Shape of the One UI background layer:
     *  1 row  -> perfect capsule (radius = half the height)
     *  2 rows -> 36dp squircle card
     * (Material 3 picks its container through [m3Container].)
     */
    fun bgDrawable(capsule: Boolean): Int =
        if (capsule) R.drawable.widget_bg_pill else R.drawable.widget_bg_card

    // ------------------------------------------------- Material 3 デザイン --

    /** ダイナミック / ダーク / ライト */
    fun m3Color(context: Context): String {
        val stored = prefs(context).getString(KEY_M3_COLOR, M3Style.COLOR_DYNAMIC)
        return if (stored != null && M3Style.COLORS.contains(stored)) stored else M3Style.COLOR_DYNAMIC
    }

    fun setM3Color(context: Context, value: String) {
        if (!M3Style.COLORS.contains(value)) return
        prefs(context).edit().putString(KEY_M3_COLOR, value).apply()
    }

    /** ウィジェット枠: 角丸カード / カプセル / スクエア */
    fun m3Container(context: Context): String {
        val stored = prefs(context).getString(KEY_M3_CONTAINER, M3Style.CONTAINER_CARD)
        return if (stored != null && M3Style.CONTAINERS.contains(stored)) stored else M3Style.CONTAINER_CARD
    }

    fun setM3Container(context: Context, value: String) {
        if (!M3Style.CONTAINERS.contains(value)) return
        prefs(context).edit().putString(KEY_M3_CONTAINER, value).apply()
    }

    /** ジャケ写の形: 丸 / 角丸 / スクエア */
    fun m3ArtShape(context: Context): String {
        val stored = prefs(context).getString(KEY_M3_ART_SHAPE, M3Style.ART_SQUIRCLE)
        return if (stored != null && M3Style.ART_SHAPES.contains(stored)) stored else M3Style.ART_SQUIRCLE
    }

    fun setM3ArtShape(context: Context, value: String) {
        if (!M3Style.ART_SHAPES.contains(value)) return
        prefs(context).edit().putString(KEY_M3_ART_SHAPE, value).apply()
    }

    /** ボタンの枠: 丸 / 角丸 / スクエア */
    fun m3ButtonShape(context: Context): String {
        val stored = prefs(context).getString(KEY_M3_BUTTON_SHAPE, M3Style.BUTTON_ROUND)
        return if (stored != null && M3Style.BUTTON_SHAPES.contains(stored)) stored else M3Style.BUTTON_ROUND
    }

    fun setM3ButtonShape(context: Context, value: String) {
        if (!M3Style.BUTTON_SHAPES.contains(value)) return
        prefs(context).edit().putString(KEY_M3_BUTTON_SHAPE, value).apply()
    }

    // ------------------------------------------- 曲名の行数 / アーティスト --

    /**
     * v2.1: 曲名の最大行数（1 または 2）。1行のピルでも 2行にすると、
     * 文字を一段小さくして収める（[com.musicwidget.app.WidgetUpdater.titleSize]）。
     */
    fun titleLines(context: Context): Int =
        prefs(context).getInt(KEY_TITLE_LINES, 1).coerceIn(1, 2)

    fun setTitleLines(context: Context, lines: Int) {
        prefs(context).edit().putInt(KEY_TITLE_LINES, lines.coerceIn(1, 2)).apply()
    }

    /** v2.1: 曲名の下にアーティスト名を出すか（既定は表示）。 */
    fun showArtist(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_ARTIST, true)

    fun setShowArtist(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_ARTIST, show).apply()
    }

    // -------------------------------------------------- 背景の彩度 --

    /** 彩度の初期値: 130%（これまでの見た目。100% は素のジャケ写の色）。 */
    const val DEFAULT_SATURATION_PERCENT = 130

    /** 彩度スライダーの範囲（0 = モノクロ、300 = かなりビビッド）。 */
    val SATURATION_RANGE = 0..300

    /**
     * ジャケ写ぼかし背景の彩度（0..300）。
     * 100% でジャケ写そのままの色、130% でこれまでの鮮やかさ、上げるほどビビッド。
     */
    fun bgSaturationPercent(context: Context): Int =
        prefs(context).getInt(KEY_BG_SATURATION, DEFAULT_SATURATION_PERCENT)
            .coerceIn(SATURATION_RANGE.first, SATURATION_RANGE.last)

    fun setBgSaturationPercent(context: Context, percent: Int) {
        prefs(context).edit()
            .putInt(KEY_BG_SATURATION, percent.coerceIn(SATURATION_RANGE.first, SATURATION_RANGE.last))
            .apply()
    }

    /**
     * 彩度スライダーの値 → `ColorMatrix.setSaturation()` に渡す倍率。
     *
     * 0% → 0（モノクロ）、100% → 1.2、130% → 1.56（v2.1-beta3.0.4 までの
     * 1.55 と同じ）、300% → 3.6 まで上げられる（v3.1-beta5 で上限を 300% へ）。
     * 1.0 を超える側できれいに鮮やかになるので、上限を高くとってある。
     */
    fun saturationFactor(percent: Int): Float {
        val p = percent.coerceIn(SATURATION_RANGE.first, SATURATION_RANGE.last)
        return p * 0.012f
    }

    // ------------------------------------------------- v3.1 M3 スタイル --

    /** 選んでいる M3 のスタイル（保存値。サイズ対応は M3Design.resolve が見る）。 */
    fun m3Design(context: Context): String =
        M3Design.normalize(prefs(context).getString(KEY_M3_DESIGN, M3Design.CLASSIC))

    fun setM3Design(context: Context, value: String) {
        if (!M3Design.ALL.contains(value)) return
        prefs(context).edit().putString(KEY_M3_DESIGN, value).apply()
    }

    /**
     * M3 の背景色ソース。既定は Material You（これまでの見た目）。
     *
     * v3.1-beta11: 選択肢から「ぼかし背景」（[M3Background.BLUR]）を外した。
     * 保存値に残っている端末は、いちばん近い見た目の「アルバム色」へ安全に
     * 読み替える（ジャケ写から色を作るので、古い設定でも破綻しない）。
     */
    fun m3BgSource(context: Context): String =
        M3Background.normalizeChoice(prefs(context).getString(KEY_M3_BG, M3Background.DYNAMIC))

    fun setM3BgSource(context: Context, value: String) {
        if (!M3Background.ALL.contains(value)) return
        prefs(context).edit().putString(KEY_M3_BG, value).apply()
    }

    /** 手動カラー（ARGB）。不透明にそろえて返す。 */
    fun m3ManualColor(context: Context): Int =
        prefs(context).getInt(KEY_M3_MANUAL, M3Background.DEFAULT_MANUAL) or (0xFF shl 24)

    fun setM3ManualColor(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_M3_MANUAL, color or (0xFF shl 24)).apply()
    }

    // ------------------------------------------------- プログレスバー --

    /** v2.1-beta5: 曲の進み具合の極細バーを出すか（既定は表示）。 */
    fun showProgress(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_PROGRESS, true)

    fun setShowProgress(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_PROGRESS, show).apply()
    }

    // ------------------------------------------------ 最後に使った音楽アプリ --

    // ------------------------------------------------- 対応アプリの取捨選択 --

    /**
     * v2.0-beta3: ウィジェットが読み取り・操作してよい音楽アプリ。
     *
     * 既定は対応4アプリすべて。Apple Music だけにしたい人が、Amazon Music の
     * 止まったセッションを拾ったり、Amazon Music を開いたりしないようにする。
     */
    fun enabledPlayers(context: Context): List<String> {
        val stored = prefs(context).getStringSet(KEY_ENABLED_PLAYERS, null)
            ?: return NowPlaying.SUPPORTED_PACKAGES
        return NowPlaying.SUPPORTED_PACKAGES.filter { stored.contains(it) }
    }

    fun isPlayerEnabled(context: Context, packageName: String?): Boolean {
        if (packageName == null) return false
        return enabledPlayers(context).contains(packageName)
    }

    fun setPlayerEnabled(context: Context, packageName: String, enabled: Boolean) {
        if (!NowPlaying.SUPPORTED_PACKAGES.contains(packageName)) return
        val next = enabledPlayers(context).toMutableSet()
        if (enabled) next.add(packageName) else next.remove(packageName)
        prefs(context).edit().putStringSet(KEY_ENABLED_PLAYERS, next).apply()
    }

    /**
     * v2.0-beta2: 最後にウィジェットが操作した音楽アプリ。
     *
     * タスクキル後は MediaSession 自体が消えるので、セッションが見つからない
     * ときに「どのアプリを起こしにいくか」をここから決める。
     */
    fun lastMusicPackage(context: Context): String {
        val stored = prefs(context).getString(KEY_LAST_MUSIC_APP, null)
        val enabled = enabledPlayers(context)
        // v2.0-beta3: オフにしたアプリには戻らない（Amazon Music を開かない）。
        if (stored != null && enabled.contains(stored)) return stored
        if (enabled.contains(NowPlaying.APPLE_MUSIC_PACKAGE)) return NowPlaying.APPLE_MUSIC_PACKAGE
        return enabled.firstOrNull() ?: NowPlaying.APPLE_MUSIC_PACKAGE
    }

    fun setLastMusicPackage(context: Context, packageName: String?) {
        if (packageName == null || !NowPlaying.isSupported(packageName)) return
        prefs(context).edit().putString(KEY_LAST_MUSIC_APP, packageName).apply()
    }

    /**
     * v2.0 リセット: back to the look a fresh install paints.
     * The notification-access grant and the placed widgets are not touched.
     */
    fun reset(context: Context) {
        prefs(context).edit()
            .putString(KEY_BG_MODE, BG_TRANSLUCENT)
            .putInt(KEY_BG_ALPHA, DEFAULT_ALPHA_PERCENT)
            .remove(KEY_BG_GRADIENT_LEGACY)
            .remove(KEY_ONEUI_GLASS)
            .putString(KEY_ONEUI_TEXTURE, GlassStyle.TEXTURE_GLASS)
            .putString(KEY_ONEUI_TONE, GlassStyle.TONE_AUTO)
            .putBoolean(KEY_GLASS_RIM, true)
            .putString(KEY_M3_COLOR, M3Style.COLOR_DYNAMIC)
            .putString(KEY_M3_CONTAINER, M3Style.CONTAINER_CARD)
            .putString(KEY_M3_ART_SHAPE, M3Style.ART_SQUIRCLE)
            .putString(KEY_M3_BUTTON_SHAPE, M3Style.BUTTON_ROUND)
            .putInt(KEY_TITLE_LINES, 1)
            .putBoolean(KEY_SHOW_ARTIST, true)
            .putInt(KEY_BG_SATURATION, DEFAULT_SATURATION_PERCENT)
            .putBoolean(KEY_SHOW_PROGRESS, true)
            .putString(KEY_M3_DESIGN, M3Design.CLASSIC)
            .putString(KEY_M3_BG, M3Background.DYNAMIC)
            .putInt(KEY_M3_MANUAL, M3Background.DEFAULT_MANUAL)
            .remove(KEY_ENABLED_PLAYERS)
            .apply()
    }

    /**
     * v3.1.1: 前回起動したときの versionCode（未保存なら 0）。
     */
    fun lastSeenVersionCode(context: Context): Int =
        prefs(context).getInt(KEY_LAST_SEEN_VERSION, 0)

    fun setLastSeenVersionCode(context: Context, versionCode: Int) {
        prefs(context).edit().putInt(KEY_LAST_SEEN_VERSION, versionCode).apply()
    }

    /**
     * v3.1.1: このアプリが設定を一度でも保存したか。
     *
     * 新規インストール直後（何も保存されていない）は「更新しました」を出さない、
     * という判定に使う。旧バージョンから上書きした端末は既に設定があるので、
     * `last_seen_version_code` が無くても更新として扱える。
     */
    fun hasStoredSettings(context: Context): Boolean =
        prefs(context).all.isNotEmpty()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** v2.1-beta5: プレビューが変更通知を受け取るための入り口（読み取り専用の用途）。 */
    internal fun store(context: Context) = prefs(context)
}
