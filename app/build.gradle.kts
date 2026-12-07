import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * 固定の署名鍵。v1.4 以降の APK はすべて同じ証明書で署名されるので、
 * 一度入れたアプリをアンインストールせずに上書き更新できる。
 *
 * CI (GitHub Actions) では Secrets の SIGNING_KEYSTORE_B64 / SIGNING_STORE_PASS /
 * SIGNING_KEY_ALIAS / SIGNING_KEY_PASS が env として渡る。ローカルでは
 * SIGNING_KEYSTORE_PATH で .jks を直接指してもよい。何も無いときは
 * debug の既定鍵（使い捨て）になり、リリースは未署名のままになる。
 */
val keystoreBase64: String? = System.getenv("SIGNING_KEYSTORE_B64")
val keystorePathEnv: String? = System.getenv("SIGNING_KEYSTORE_PATH")

fun fixedKeystore(): File? {
    if (!keystorePathEnv.isNullOrBlank()) {
        val direct = File(keystorePathEnv)
        if (direct.exists()) return direct
    }
    if (keystoreBase64.isNullOrBlank()) return null
    val target = layout.buildDirectory.file("signing/apple-music-oneui-widget.jks").get().asFile
    if (!target.exists() || target.length() == 0L) {
        target.parentFile?.mkdirs()
        target.writeBytes(Base64.getDecoder().decode(keystoreBase64))
    }
    return target
}

val fixedKey: File? = fixedKeystore()

android {
    namespace = "com.musicwidget.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.musicwidget.app"
        minSdk = 26
        targetSdk = 35
        // v3.1-beta6: 実機スクショ6枚の指摘を反映。
        //  - 1×X は余白 6dp・ジャケ写 66dp・上下中央、⏮▶⏭ は間隔を広げて中央へ。
        //  - 2×2 は余白 8dp・ジャケ写 92dp を左上に、⏮▶⏭ を広げて中央に。
        //  - 円形 2×2 は真円の中でジャケ写・曲名・ボタンを大きく。
        //  - レコードは盤とボタンを大きくし、トーンアームの軸を枠の内側へ。
        //  - 斜めピルは機能ごと削除（保存値は標準へフォールバック）。
        // v3.1-beta7: 2026-12-01 の実機スクショ9枚の指摘を反映。
        //  - 再生バーを底面ギリギリへ（One UI・M3 とも）
        //  - One UI の濃さ 100% は完全不透明（アルファ 255）
        //  - M3 1×2 でも「1行」設定を守る
        //  - 2×2 の曲名を上へ、アーティスト名を拡大、カプセル/ラウンデッドのはみ出し修正
        //  - 円形・レコードのジャケ写とボタンを拡大
        //  - カプセル 1×X のジャケ写を少し右へ拡大
        //  - 下部フローティングバーの横バネ
        // v3.1-beta8: 2026-12-01 の指摘4点＋プレビュー安定化。
        //  - 標準・ぼかし・2色: 1×X のジャケ写と曲名を右へ、2×2 は余白を詰めて
        //    ジャケ写とボタンを拡大・曲名との間に 7dp の隙間
        //  - 円形: 本人が選んだ案1（ジャケ写を円いっぱいにフル背景・下部に暗い
        //    グラデ・曲名とアーティスト名・大きなボタンを重ねる）
        //  - レコード: 盤はそのまま、レーベル 75%、針を手前に、曲名ピルとボタンを
        //    大きくして盤の下縁に重ねる
        //  - 再生バー: 再生中は 1秒ごとにセッションの位置で補正して更新
        //  - アプリ内 M3 プレビューの描画・更新を安定化（最新1枚にまとめる、
        //    バーだけを毎秒更新、設定変更のデバウンス、ウィジェット更新を裏スレッドへ）
        // v3.1-beta9: 2026-12-02 の指摘。
        //  - 2×2（標準・ぼかしV1・2色）を本人が選んだ案3へ: 左上に大きなジャケ写、
        //    右に縦一列の ⏮ ▶ ⏭、下に大きめの曲名（＋アーティスト名）。
        //    中身を縦中央に置き、アーティスト名なしでも下がスカスカにならない。
        //  - アーティスト名は曲名の横（M3 1×3/1×4・One UI の 1×3/1×4 と 2×2〜2×4）。
        //    1×2 だけは狭いので曲名の下に小さく。
        //  - ボタン列の位置を固定（アーティスト名の有無・文字数で動かない）。
        //  - 設定画面の下部バーの横バネを作り直し（Animatable・150f / 0.58＋ドラッグ追従）。
        //  - テストは Robolectric 4.16.1（キャッシュ済み・Nowbar Hub と同じ）。
        // v3.1-beta10: 2026-12-02 の指摘5点（うちレコード以外）。
        //  - 設定画面: 選んだデザインで効かない項目（枠・ジャケ写の形・背景色）を
        //    自動で隠す。説明文は1行に短縮。一番下のバージョンが下部バーに隠れないよう
        //    スクロール余白を 132 → 196dp に。
        //  - 標準・ぼかしV1・2色の 2×2: ▶ を 36 → 44dp（約 1.2 倍）に、
        //    アーティスト名を曲名の右横へ（1×3/1×4 と同じ形）。
        //  - レコード: レーベル（ジャケ写）を盤径の 75% → 80% に。
        //  - 円形: 下部の黒グラデをやめ、ジャケ写を強くぼかした「すりガラス」に。
        //    新スタイル「円形（丸ジャケ）」を追加（ぼかし円＋盤径の約62%の丸ジャケ）。
        // v3.1-beta11: 2026-12-02 の指摘4点。
        //  - 設定: 「カラー」→「テーマ色（ボタン・文字）」、「再生バー」の説明を
        //    「1秒おき」に（古い 30秒記述の解消）、背景色から「ぼかし背景」を削除
        //    （ぼかし V1 と重複。保存値はアルバム色へ安全に読み替え）。
        //  - 標準・ぼかしV1・2色の 2×2: ▶ を 44 → 52dp（約 1.5 倍）、⏮ ⏭ は 20dp、
        //    余白 4dp・すき間 2dp で「4+96+2+52+4=160」に収める。
        //  - 円形（丸ジャケ）: 背景のぼかしを弱め（芯 72px・半径 5）、内側の丸ジャケを
        //    円の直径の 60%、曲名→アーティスト名→独立した3つの丸ボタンに整理。
        // v3.1（正式版）:
        //  - M3 スタイル名を刷新（ぼかし / 2色グラデ / 円形 1 / 円形 2）。
        //  - 2×2: ジャケ写を少し右へ（左余白 6dp）、アーティスト名を曲名の下へ。
        //  - M3 1×X と One UI 1×3 / 1×4: 曲名を wrap_content にし、短い曲名では
        //    アーティスト名がすぐ右隣、長い曲名は省略（アーティスト名は潰さない）。
        // v3.1.1: One UI で一番アーティスト名を出したときに曲名が小さくなる不具合の修正、
        // プライバシーポリシーと「その他」の親項目、他機種向けの「使い方」、
        // 対応アプリ9個、更新のお知らせ。
        // v3.1.2: 最新版チェック＆更新通知。
        //  - GitHub Releases の latest を起動時に一度だけ裏で読み（4秒タイムアウト）、
        //    新しい版のときだけ右上のチップを「更新があります」に変える。
        //  - 通信は最新版の確認のみ（INTERNET はこのためだけ）。
        // v3.1.3: ウィジェットの「更新あり」ドット＆公開 URL の更新。
        //  - ウィジェット右上に赤いドット（案D・直径22dp・白フチ）を出す。
        //    One UI の 1×X / 2×2 などは ImageView、M3 の円形 1 / 円形 2 /
        //    レコードは M3Canvas が円・盤の右上に描く。タップでアプリの
        //    更新確認ダイアログを開く。
        //  - 曲の切り替わり・ウィジェットの更新のついでに、前回から 8時間
        //    以上経っていれば裏で最新版を見に行く（UpdateState）。
        //  - 設定の「対応アプリ」を「オンが上＋アルファベット → 五十音順」へ。
        //  - GitHub のユーザー名変更（Uraaaaan-629 → Uraaaaan）に合わせて
        //    UpdateChecker / README の URL を更新。
        // v3.1.4: 通知・強制アップデート・問い合わせ。
        //  - 新しい版が見つかったら、同じタグにつき1回だけ端末の通知で知らせる
        //    （POST_NOTIFICATIONS。Android 13+ は初回起動で一度だけ許可を聞く）。
        //  - リリースノートの `[必須]` / `[min: X.Y.Z]` で強制アップデート、
        //    `[min_sdk: N]` で「この版が動く最低の Android」を指定できる。
        //    強制のときはウィジェットを案内カードに切り替えて操作を無効化し、
        //    アプリ起動時はキャンセルできないダイアログを出す。
        //  - 設定の一番下に「バグ報告・お問い合わせ」（Google フォームに
        //    v3.1.4 / 端末名 / Android の版を事前入力して開く）。
        versionCode = 39
        versionName = "3.1.4"
    }

    signingConfigs {
        if (fixedKey != null) {
            create("fixed") {
                storeFile = fixedKey
                storePassword = System.getenv("SIGNING_STORE_PASS")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASS")
            }
        }
    }

    buildTypes {
        debug {
            // 同じ鍵で署名しておくと、debug ビルド同士も上書きできる。
            if (fixedKey != null) signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (fixedKey != null) signingConfig = signingConfigs.getByName("fixed")
            else signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    // 2コア / 4GB のビルド環境では lintVital が R8 と同時に走ると
    // デーモンごと落ちるので、リリースビルドでは lint を別扱いにする。
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    // v3.1-beta4: Robolectric で本物のレイアウトを描いて PNG に出す
    // （WidgetRenderTest）。リソースを読むにはこれが要る。
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

tasks.withType<Test>().configureEach {
    // Robolectric はネイティブのフォント・ライブラリを一時フォルダに書き出す。
    // /tmp が小さい環境で「No space left on device」になるので、
    // ビルドディレクトリ側に置く。
    systemProperty("java.io.tmpdir", layout.buildDirectory.dir("tmp/robolectric").get().asFile.absolutePath)
    // v3.1-beta7: 実寸プレビューの出力先を外から指定できるように（WidgetRenderTest）。
    System.getProperty("widget.render.out")?.let { systemProperty("widget.render.out", it) }
    doFirst {
        layout.buildDirectory.dir("tmp/robolectric").get().asFile.mkdirs()
    }
    // ネットワークの無い環境では、あらかじめ落とした android-all の置き場を
    // ROBOLECTRIC_DEPS_DIR で渡す（CI などネットワークのある所では不要）。
    System.getenv("ROBOLECTRIC_DEPS_DIR")?.let {
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", it)
    }
}

dependencies {
    // v2.1-beta3: the whole app UI (main screen, settings sheet, settings screens)
    // is Jetpack Compose + Material 3 Expressive.
    //
    // v2.2-beta は material3:1.4.0-alpha14（compose 1.8 世代でビルドされた AAR）に
    // compose ui/foundation 1.9.4 を混ぜていたため、実機で起動直後に落ちた
    // （バイナリ非互換）。v2.1-beta3 では、決済 Now Bar v1.1/v1.2 が実機で正常に
    // 起動している組み合わせ（material3 1.4.0 正式版 + compose 1.8.2 / foundation 1.8.1）
    // に揃える。Expressive のテーマ・モーションは 1.4.0 では internal なので、
    // ComposeTheme.kt の ExpressiveMotion（同じバネ値）で自前実装している。
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.ui:ui:1.8.2")
    implementation("androidx.compose.ui:ui-graphics:1.8.2")
    implementation("androidx.compose.foundation:foundation:1.8.1")
    implementation("androidx.activity:activity-compose:1.10.1")

    // The widget itself still draws with framework APIs only; these stay for the
    // legacy AppCompat theme + dynamic colour plumbing (AppTheme / WidgetApp).
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // バージョン比較（VersionCompare）のユニットテスト。
    testImplementation("junit:junit:4.13.2")

    // v3.1-beta4: 実コードレンダリング。本番と同じ RemoteViews を実際の
    // View に適用し、NATIVE グラフィックスで Bitmap に描いて PNG にする。
    // オフライン環境では ROBOLECTRIC_DEPS_DIR に android-all を置いておく。
    testImplementation("org.robolectric:robolectric:4.16.1")
}
