package com.musicwidget.app

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * v3.1.4（公開用）の要件のうち、計算・XML・文字列で確かめられるもの。
 *
 *  1. リリース本文の指定（`[min: X.Y.Z]` / `[必須]` / `[min_sdk: N]`）の読み取りと、
 *     端末の SDK による「対象外」の判定
 *  2. 強制アップデートの判定（今の版との数値比較）
 *  3. 新しい版の通知（同じタグにつき1回・タイトル・本文の要約）
 *  4. 問い合わせ URL（entry.955151478 にエンコードした環境情報）
 *  5. 通知権限の聞き方（Android 13 以上・一度だけ）
 *  6. 案内カードのレイアウトと文面、versionCode 39 / versionName 3.1.4
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetV314Test {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() {
        // ほかのテストに持ち越さない（通知済みタグ・更新の保存）。
        context.getSharedPreferences("update_notice", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("update_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun json(
        tag: String,
        body: String,
        draft: Boolean = false,
        prerelease: Boolean = false
    ): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return """
            {
              "tag_name": "${esc(tag)}",
              "html_url": "https://github.com/Uraaaaan/music-widget/releases/tag/${esc(tag)}",
              "body": "${esc(body)}",
              "draft": $draft,
              "prerelease": $prerelease
            }
        """.trimIndent()
    }

    // ------------------------------------------- 1. 本文の指定の読み取り ----

    @Test
    fun minVersionTagIsRead() {
        assertEquals("3.1.5", UpdateChecker.minVersion("更新メモ\n[min: 3.1.5]\n本文"))
        // `v` 付き・前後の空白・全角の空白までは許す。
        assertEquals("3.2.0", UpdateChecker.minVersion("[ min : v3.2.0 ]"))
        assertEquals("3.1.10", UpdateChecker.minVersion("・不具合修正 [min:3.1.10]"))
        assertNull(UpdateChecker.minVersion("指定なしのリリースノート"))
    }

    @Test
    fun minSdkTagIsRead() {
        assertEquals(33, UpdateChecker.minSdk("[min_sdk: 33]"))
        assertEquals(26, UpdateChecker.minSdk("本文\n[ min_sdk : 26 ]\n本文"))
        assertNull(UpdateChecker.minSdk("[min: 3.1.5]"))
        // 数字でないものは「指定なし」として扱う（落ちない）。
        assertNull(UpdateChecker.minSdk("[min_sdk: abc]"))
    }

    @Test
    fun mandatoryTagIsRead() {
        assertTrue(UpdateChecker.isMandatory("[必須] この版から…"))
        assertTrue(UpdateChecker.isMandatory("[ 必須 ]"))
        assertFalse(UpdateChecker.isMandatory("必須ではありません"))
        assertFalse(UpdateChecker.isMandatory("[min: 3.1.5]"))
    }

    @Test
    fun unsupportedDevicesAreSkippedEntirely() {
        val body = "大きな変更\n[min_sdk: 40]"
        // Android 14（API 34）には出さない = 新しい版として扱わない。
        assertNull(UpdateChecker.parse(json("v3.1.5", body), "3.1.4", deviceSdk = 34))
        // API 40 の端末には、ふつうに新しい版として出る。
        val info = UpdateChecker.parse(json("v3.1.5", body), "3.1.4", deviceSdk = 40)
        assertNotNull(info)
        assertEquals("v3.1.5", info!!.tagName)

        assertTrue(UpdateChecker.supportedOn(null, 26))
        assertTrue(UpdateChecker.supportedOn(26, 33))
        assertTrue(UpdateChecker.supportedOn(34, 34))
        assertFalse(UpdateChecker.supportedOn(35, 34))
    }

    @Test
    fun minSdkDoesNotBlockOlderReleasesWithoutTheTag() {
        val info = UpdateChecker.parse(json("v3.1.5", "・修正"), "3.1.4", deviceSdk = 26)
        assertNotNull(info)
        assertEquals("3.1.4", BuildConfig.VERSION_NAME)
    }

    // --------------------------------------------- 2. 強制アップデート ------

    @Test
    fun forceRequiredReadsMinAndMandatory() {
        // [min: 3.1.5] は「3.1.5 未満なら強制」。
        assertTrue(UpdateChecker.forceRequired("[min: 3.1.5]", "3.1.4"))
        assertFalse(UpdateChecker.forceRequired("[min: 3.1.5]", "3.1.5"))
        assertFalse(UpdateChecker.forceRequired("[min: 3.1.5]", "3.2.0"))
        // 数値で比べる（3.1.10 は 3.1.9 より新しい）。
        assertTrue(UpdateChecker.forceRequired("[min: 3.1.10]", "3.1.9"))
        assertFalse(UpdateChecker.forceRequired("[min: 3.1.9]", "3.1.10"))
        // [必須] は今の版に関係なく強制（新しい版がある前提で呼ばれる）。
        assertTrue(UpdateChecker.forceRequired("[必須] セキュリティ修正", "99.0.0"))
        // 指定が無ければ任意の更新のまま。
        assertFalse(UpdateChecker.forceRequired("・不具合修正", "3.1.4"))
    }

    @Test
    fun forcedUpdateIsOnlyForPendingAndSupportedReleases() {
        saveUpdate("v9.9.9", "9.9.9", "[必須] 重要な修正", now = 1_000L)
        assertEquals("9.9.9", UpdateState.forced(context)?.versionName)

        saveUpdate("v9.9.9", "9.9.9", "[min: 3.1.5]", now = 1_000L)
        assertEquals("9.9.9", UpdateState.forced(context)?.versionName)

        saveUpdate("v9.9.9", "9.9.9", "・ふつうの更新", now = 1_000L)
        assertNull(UpdateState.forced(context))
        assertNotNull(UpdateState.pending(context))

        // 端末が対応していない版は、赤ドットも強制も出さない。
        saveUpdate("v9.9.9", "9.9.9", "[必須] [min_sdk: 40]", now = 1_000L)
        assertNull(UpdateState.pending(context))
        assertNull(UpdateState.forced(context))
        assertFalse(UpdateState.hasUpdate(context))

        // すでに更新済み（今の版以上）なら何も出ない。
        saveUpdate("v${BuildConfig.VERSION_NAME}", BuildConfig.VERSION_NAME, "[必須]", now = 1_000L)
        assertNull(UpdateState.forced(context))
    }

    private fun saveUpdate(tag: String, version: String, body: String, now: Long) {
        UpdateState.save(
            context,
            UpdateCheckResult(
                UpdateInfo(tag, version, body, "https://example.com/release"),
                false
            ),
            now = now
        )
    }

    // ------------------------------------------------- 3. 通知 -------------

    @Test
    fun notificationTitleAndBodyFollowTheSpec() {
        assertEquals(
            "Music Widget v3.1.5 が公開されました",
            UpdateNotifier.titleFor("v3.1.5")
        )

        val body = """
            ## 変更点
            - 新しい通知の仕組みを追加
            - 強制アップデートと [min_sdk: 33] の判定
            - 問い合わせボタン
        """.trimIndent()
        val text = UpdateNotifier.bodyFor(body)
        // 見出しは落ち、先頭2行だけ。制御用の記号は出さない。
        assertEquals("・新しい通知の仕組みを追加\n・強制アップデートと の判定", text)
        assertFalse(text.contains("[min_sdk"))
        assertFalse(text.contains("##"))

        // 本文が空・記号だけなら定型文。
        assertEquals("タップするとリリースページが開きます。", UpdateNotifier.bodyFor("[必須]"))
        assertEquals("タップするとリリースページが開きます。", UpdateNotifier.bodyFor(""))

        // 冒頭が「公開しました」の文でも、通知には箇条書きの中身を出す。
        assertEquals(
            "・修正A\n・修正B",
            UpdateNotifier.bodyFor("Music Widget v3.1.4 を公開しました。\n\n【新しいこと】\n- 修正A\n- 修正B")
        )
        // 箇条書きが無ければ、先頭の行をそのまま使う。
        assertEquals("短いお知らせ", UpdateNotifier.bodyFor("短いお知らせ"))

        // 長すぎるときは切って「…」。
        val long = UpdateNotifier.bodyFor("あ".repeat(400), maxLines = 1, maxChars = 20)
        assertTrue(long.length <= 21)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun notificationIsBuiltWithReleaseLink() {
        val info = UpdateInfo(
            "v3.1.5",
            "3.1.5",
            "・テスト用の新しい版",
            "https://github.com/Uraaaaan/music-widget/releases/tag/v3.1.5"
        )
        val notification: Notification = UpdateNotifier.buildNotification(context, info)
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        assertEquals("Music Widget v3.1.5 が公開されました", title)
        assertEquals("・テスト用の新しい版", text)
        assertNotNull(notification.contentIntent)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    @Test
    fun notifiedTagsRememberEachReleaseOnce() {
        assertFalse(UpdateNotifier.alreadyNotified(context, "v3.1.5"))
        UpdateNotifier.markNotified(context, "v3.1.5")
        assertTrue(UpdateNotifier.alreadyNotified(context, "v3.1.5"))
        // 別の版はまた知らせられる。
        assertFalse(UpdateNotifier.alreadyNotified(context, "v3.1.6"))
        UpdateNotifier.markNotified(context, "v3.1.6")
        assertTrue(UpdateNotifier.alreadyNotified(context, "v3.1.6"))
    }

    @Test
    fun notifyOnceRespectsPermissionAndRepeat() {
        val info = UpdateInfo("v3.1.5", "3.1.5", "・新しい版", "https://example.com/r")
        // 許可が無い（Robolectric の既定）ときは、何も残さない。
        if (!UpdateNotifier.canPost(context)) {
            UpdateNotifier.notifyOnce(context, info)
            assertFalse(UpdateNotifier.alreadyNotified(context, "v3.1.5"))
        }
        // 許可を出したあとは1回だけ出る（2回目はタグで止まる）。
        try {
            org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication())
                .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        } catch (t: Throwable) {
            // 古い Robolectric では付与方法が違う。以降は判定だけ確認する。
        }
        if (UpdateNotifier.canPost(context)) {
            UpdateNotifier.notifyOnce(context, info)
            assertTrue(UpdateNotifier.alreadyNotified(context, "v3.1.5"))
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            assertNotNull(manager.activeNotifications.firstOrNull {
                it.id == UpdateNotifier.NOTIFICATION_ID
            })
        }
    }

    // ------------------------------------------- 4. 問い合わせ URL --------

    @Test
    fun environmentLineLooksLikeTheSpec() {
        assertEquals(
            "v3.1.4 / samsung SM-S901B / Android 14",
            SupportForm.environment("3.1.4", "samsung", "SM-S901B", "14")
        )
        // 端末名が空でも区切りの「/」を残さない。
        assertEquals(
            "v3.1.4 / Android 14",
            SupportForm.environment("3.1.4", "", "", "14")
        )
    }

    @Test
    fun inquiryUrlEncodesTheEnvironmentIntoTheEntryField() {
        val value = SupportForm.environment("3.1.4", "samsung", "SM-S901B", "14")
        val url = SupportForm.url(value)
        assertEquals(
            "https://docs.google.com/forms/d/e/1FAIpQLSdtTevh3ZQK3loVg1bBM6EMDW9ldraga1OeDzlydY57enFkIw/viewform" +
                "?usp=pp_url&entry.955151478=" +
                "v3.1.4%20%2F%20samsung%20SM-S901B%20%2F%20Android%2014",
            url
        )
        // フォーム ID・事前入力の指定・欄の ID は仕様どおり。
        assertTrue(url.contains("1FAIpQLSdtTevh3ZQK3loVg1bBM6EMDW9ldraga1OeDzlydY57enFkIw"))
        assertTrue(url.contains("usp=pp_url"))
        assertTrue(url.contains("entry.955151478="))
        // 日本語や記号も壊さない。
        assertEquals("a%20b%2Fc%28d%29", SupportForm.encode("a b/c(d)"))
    }

    @Test
    fun inquiryButtonIsOnTheSettingsScreen() {
        val source = File("src/main/java/com/musicwidget/app/SettingsScreens.kt").let {
            if (it.isFile) it else File("app/src/main/java/com/musicwidget/app/SettingsScreens.kt")
        }.readText()
        assertTrue(source.contains("R.string.inquiry_title"))
        assertTrue(source.contains("state.openInquiry()"))
        assertEquals("バグ報告・お問い合わせ", string("inquiry_title"))
        assertEquals("サポート", string("support_label"))
        assertTrue(string("inquiry_subtitle").contains("Google フォーム"))
    }

    // ---------------------------------------------- 5. 通知権限 -------------

    @Test
    fun notificationPermissionIsAskedOnceOnAndroid13AndLater() {
        // Android 13+ の未許可・未確認 → 聞く。
        assertTrue(NotificationPermission.shouldAsk(33, granted = false, alreadyAsked = false))
        assertTrue(NotificationPermission.shouldAsk(34, granted = false, alreadyAsked = false))
        // 許可済み・一度聞いた・Android 12 以下では聞かない。
        assertFalse(NotificationPermission.shouldAsk(34, granted = true, alreadyAsked = false))
        assertFalse(NotificationPermission.shouldAsk(34, granted = false, alreadyAsked = true))
        assertFalse(NotificationPermission.shouldAsk(32, granted = false, alreadyAsked = false))

        // 端末の状態からも同じ判定になる（Robolectric では未許可）。
        NotificationPermission.markAsked(context)
        assertFalse(NotificationPermission.shouldAsk(context))
    }

    @Test
    fun manifestDeclaresPostNotifications() {
        val manifest = File("src/main/AndroidManifest.xml").let {
            if (it.isFile) it else File("app/src/main/AndroidManifest.xml")
        }.readText()
        assertTrue(manifest.contains("android.permission.POST_NOTIFICATIONS"))
        // アプリ内インストールは今も持たない（Play プロテクト対策のまま）。
        // コメントに名前が出てくるので、実際の uses-permission の行で見る。
        assertFalse(manifest.contains("name=\"android.permission.REQUEST_INSTALL_PACKAGES\""))
    }

    // -------------------------------------- 6. 案内カード・文面・版 -------

    @Test
    fun forcedUpdateStringsAndLockLayoutsExist() {
        assertEquals("アップデートが必要です", string("lock_title"))
        assertEquals("タップして更新", string("lock_action"))
        assertTrue(string("forced_body").contains("更新"))

        // 1行用・2行用の案内カードが、RemoteViews で使える形で存在する。
        for (layout in listOf(R.layout.widget_locked, R.layout.widget_locked_wide)) {
            val view = android.view.LayoutInflater.from(context).inflate(layout, null)
            val title = view.findViewById<TextView>(R.id.widget_lock_title)
            val action = view.findViewById<TextView>(R.id.widget_lock_action)
            assertNotNull(title)
            // 中では2行に分けているが、読む文字は同じ。
            assertEquals(
                "アップデートが必要です",
                title.text.toString().replace("\n", "")
            )
            assertEquals(2, title.text.toString().split("\n").size)
            assertNotNull(action)
            assertEquals("タップして更新", action.text.toString())
            assertNotNull(view.findViewById<android.view.View>(R.id.widget_lock_root))
        }
    }

    @Test
    fun lockRemoteViewsCarriesTheCardForEveryStyle() {
        val info = UpdateInfo("v9.9.9", "9.9.9", "[必須]", "https://example.com/r")
        // Android 12 以上はサイズの地図（1行用と2行用の両方）を返す。
        val views = WidgetUpdater.lockedRemoteViews(context, android.os.Bundle(), info)
        assertNotNull(views)
        // API < 31 の経路（オプションの高さで選ぶ）も落ちない。
        @Suppress("DEPRECATION")
        val single = WidgetUpdater.lockedSingle(context, wide = true, info = info)
        assertNotNull(single)
    }

    @Test
    fun theUpdateNotesDescribeThisRelease() {
        val changes = string("update_314_changes")
        for (word in listOf("通知", "強制アップデート", "min_sdk", "バグ報告", "Google フォーム")) {
            assertTrue("更新内容に「$word」が無い", changes.contains(word))
        }
        assertEquals("v3.1.4 の変更点", string("updates_subtitle"))
        assertTrue(string("update_dialog_body").contains("v3.1.3"))
        // 問い合わせで端末情報が Google フォームに入ることを、ポリシーにも書く。
        val privacy = string("privacy_body")
        assertTrue(privacy.contains("Google フォーム"))
        assertTrue(privacy.contains("自動で入力"))
        // 従来の「6〜12時間」の説明は残す（実装と同じ）。
        assertTrue(privacy.contains("6〜12時間"))
    }

    @Test
    fun theVersionIsTheNotificationRelease() {
        val gradle = File("build.gradle.kts").let {
            if (it.isFile) it else File("app/build.gradle.kts")
        }.readText()
        assertTrue(gradle.contains("versionCode = 39"))
        assertTrue(gradle.contains("versionName = \"3.1.4\""))
        assertEquals("3.1.4", BuildConfig.VERSION_NAME)
        assertEquals(39, BuildConfig.VERSION_CODE)
    }

    @Test
    fun postedNotificationPermissionMatchesGrantedState() {
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        assertEquals(granted, UpdateNotifier.canPost(context))
    }

    // ------------------------------------------------------ helpers ---------

    private fun string(name: String): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        assertTrue("文字列 $name が無い", id != 0)
        return context.getString(id)
    }
}
