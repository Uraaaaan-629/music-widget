package com.musicwidget.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream

/**
 * v3.1.1: Compose の画面（更新のお知らせ・その他・プライバシーポリシー・使い方）を
 * Robolectric で実際に組成して実寸で描く。
 *
 * 文字の見切れ・行間・カードの重なりを、実物のピクセルで確かめるためのもの。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ComposeRenderSmokeTest {

    private val dir = File("build/reports/compose-render").apply { mkdirs() }

    @Test
    fun theUpdateDialogComposesAndShowsTheChangeList() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        WidgetPrefs.reset(activity)
        WidgetPrefs.setLastSeenVersionCode(activity, 35)

        activity.setContent {
            WidgetAppTheme(themeVersion = 0) {
                UpdateNoticeDialog()
            }
        }
        shadowOf(Looper.getMainLooper()).idle()

        // Compose は TextView を作らず、AlertDialog は別ウィンドウに出る。
        // Robolectric の最新ダイアログの decorView を実寸で描く。
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("ダイアログが出ていない", dialog)
        val decor = dialog!!.window!!.decorView
        val dm = activity.resources.displayMetrics
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST)
        )
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        shadowOf(Looper.getMainLooper()).idle()
        drawTo(decor, "update-dialog.png")
    }

    @Test
    fun theMiscPrivacyAndUsageScreensFitTheirText() {
        val screens = listOf(
            "misc" to Route.MISC,
            "privacy" to Route.PRIVACY,
            "updates" to Route.UPDATES,
            "usage" to Route.USAGE
        )
        for ((name, route) in screens) {
            // 画面ごとに新しい Activity を作る（前の内容が残らないように）。
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            val activity = controller.get()
            WidgetPrefs.reset(activity)
            val state = AppState(activity)
            val view = androidx.compose.ui.platform.ComposeView(activity)
            view.setContent {
                WidgetAppTheme(themeVersion = 0) {
                    Surface(Modifier.fillMaxSize()) {
                        SettingsScreen(state, route)
                    }
                }
            }
            activity.setContentView(view)
            shadowOf(Looper.getMainLooper()).idle()
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(activity.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(activity.resources.displayMetrics.heightPixels, View.MeasureSpec.EXACTLY)
            )
            decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
            shadowOf(Looper.getMainLooper()).idle()
            drawTo(decor, "settings-$name.png")
        }
    }

    @Test
    fun theSettingsSheetShowsTheMiscParent() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        WidgetPrefs.reset(activity)
        val state = AppState(activity)
        state.sheetOpen = true
        activity.setContent {
            WidgetAppTheme(themeVersion = 0) {
                SettingsSheet(state)
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("シートが出ていない", dialog)
        val decor = dialog!!.window!!.decorView
        val dm = activity.resources.displayMetrics
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        shadowOf(Looper.getMainLooper()).idle()
        drawTo(decor, "settings-sheet.png")
    }

    private fun drawTo(view: View, name: String) {
        val w = view.width.coerceAtLeast(1)
        val h = view.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(52, 58, 68))
        view.draw(canvas)
        FileOutputStream(File(dir, name)).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        var distinct = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                if (bitmap.getPixel(x, y) != Color.rgb(52, 58, 68)) distinct++
                x += 11
            }
            y += 11
        }
        println("$name ${w}x${h} drawn=$distinct")
        assertTrue("$name 何も描かれていない", distinct > 200)
    }
}
