package com.musicwidget.app

import android.content.Context
import android.graphics.Bitmap

/**
 * The look the user picked for the Material 3 widget: colours, the container
 * (ウィジェット枠), the album-art shape and the play/pause button frame.
 *
 * v1.4 adds two Material You Expressive ideas:
 *  - ジャケ写カラー: the surface and accent are derived from the current album art
 *    ([AlbumColors]), so every song paints the widget in its own colour.
 *  - スカラップ (scallop): the 12-lobe flower shape of Material 3 Expressive, for
 *    both the jacket and the FAB.
 */
object M3Style {

    // ------------------------------------------------------------- colours --
    /** System palette: Material You on Android 12+, the app's M3 palette below. */
    const val COLOR_DYNAMIC = "dynamic"

    /** Colours extracted from the current album art. */
    const val COLOR_ALBUM = "album"

    /** v2.0-beta3: 端末のダークモードに合わせて M3 のダーク / ライトを選ぶ。 */
    const val COLOR_AUTO = "auto"
    const val COLOR_DARK = "dark"
    const val COLOR_LIGHT = "light"

    val COLORS = listOf(COLOR_DYNAMIC, COLOR_AUTO, COLOR_ALBUM, COLOR_DARK, COLOR_LIGHT)

    // ------------------------------------------------------ container shape --
    const val CONTAINER_CARD = "card"
    const val CONTAINER_PILL = "pill"
    const val CONTAINER_SQUARE = "square"

    val CONTAINERS = listOf(CONTAINER_CARD, CONTAINER_PILL, CONTAINER_SQUARE)

    // ------------------------------------------------------ album art shape --
    const val ART_CIRCLE = "circle"
    const val ART_SQUIRCLE = "squircle"
    const val ART_SQUARE = "square"
    const val ART_SCALLOP = "scallop"

    val ART_SHAPES = listOf(ART_CIRCLE, ART_SQUIRCLE, ART_SQUARE, ART_SCALLOP)

    // --------------------------------------------------------- button frame --
    const val BUTTON_CIRCLE = "circle"
    const val BUTTON_ROUND = "round"
    const val BUTTON_SQUARE = "square"
    const val BUTTON_SCALLOP = "scallop"

    val BUTTON_SHAPES = listOf(BUTTON_CIRCLE, BUTTON_ROUND, BUTTON_SQUARE, BUTTON_SCALLOP)

    /** Corner radius of a rounded-square album art, as a fraction of its size. */
    const val ART_SQUIRCLE_RATIO = 0.2f
    const val ART_SQUARE_RATIO = 0.06f

    /** The colour roles the widget paints with. */
    data class Palette(
        val surface: Int,
        val onSurface: Int,
        val accent: Int,
        val onAccent: Int,
        /** 近い色の2つ目（v2.1-beta3.0.4 でグラデーションを廃止したので、未使用）。 */
        val alt: Int = surface
    )

    /**
     * ダイナミック reads the theme-aware resources (values-v31 / values-night), so
     * it follows both the wallpaper palette and light/dark. ダーク and ライト are
     * fixed M3 baselines and stay the same whatever the system theme is.
     * ジャケ写 derives every role from [art] and falls back to ダーク when there is
     * no artwork (or the cover is basically grayscale).
     */
    fun palette(context: Context, mode: String, art: Bitmap? = null): Palette = when (mode) {
        COLOR_DARK -> darkPalette(context)

        COLOR_LIGHT -> lightPalette(context)

        // v2.0-beta3: 自動は端末のダークモードで M3 のダーク / ライトを選ぶ。
        COLOR_AUTO -> if (SystemTheme.isNight(context)) darkPalette(context) else lightPalette(context)

        COLOR_ALBUM -> AlbumColors.palette(art) ?: darkPalette(context)

        else -> Palette(
            surface = context.getColor(R.color.m3_surface),
            onSurface = context.getColor(R.color.m3_on_surface),
            accent = context.getColor(R.color.m3_accent),
            onAccent = context.getColor(R.color.m3_on_accent),
            alt = mix(
                context.getColor(R.color.m3_surface),
                context.getColor(R.color.m3_accent),
                0.28f
            )
        )
    }

    private fun lightPalette(context: Context) = Palette(
        surface = context.getColor(R.color.m3_light_surface),
        onSurface = context.getColor(R.color.m3_light_on_surface),
        accent = context.getColor(R.color.m3_light_accent),
        onAccent = context.getColor(R.color.m3_light_on_accent),
        alt = mix(
            context.getColor(R.color.m3_light_surface),
            context.getColor(R.color.m3_light_accent),
            0.28f
        )
    )

    private fun darkPalette(context: Context) = Palette(
        surface = context.getColor(R.color.m3_dark_surface),
        onSurface = context.getColor(R.color.m3_dark_on_surface),
        accent = context.getColor(R.color.m3_dark_accent),
        onAccent = context.getColor(R.color.m3_dark_on_accent),
        alt = mix(
            context.getColor(R.color.m3_dark_surface),
            context.getColor(R.color.m3_dark_accent),
            0.34f
        )
    )

    /**
     * Container drawable: a white shape whose corners carry the radius the user
     * picked. The surface colour is applied as a colour filter in
     * [WidgetUpdater], which keeps one drawable per shape instead of one per
     * shape and colour.
     */
    fun containerDrawable(container: String, twoRows: Boolean = false): Int = when (container) {
        CONTAINER_PILL ->
            if (twoRows) R.drawable.widget_bg_m3_pill_2row else R.drawable.widget_bg_m3_pill

        CONTAINER_SQUARE -> R.drawable.widget_bg_m3_square
        else -> R.drawable.widget_bg_m3_card
    }

    /** Placeholder jacket drawn while nothing is playing. */
    fun placeholder(shape: String): Int = when (shape) {
        ART_CIRCLE -> R.drawable.art_placeholder
        ART_SQUARE -> R.drawable.art_placeholder_m3_square
        ART_SCALLOP -> R.drawable.art_placeholder_m3_scallop
        else -> R.drawable.art_placeholder_m3
    }


    /** Blends two ARGB colours; [ratio] is how much of [to] the result carries. */
    fun mix(from: Int, to: Int, ratio: Float): Int {
        val r = ratio.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * r).toInt().coerceIn(0, 255)
        }
        return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
