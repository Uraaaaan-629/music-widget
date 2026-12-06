# Default ProGuard rules. The debug build is not minified; the release build is
# (v2.0: isMinifyEnabled / isShrinkResources = true, which takes the APK from
# about 4.6MB to 1.9MB).
#
# Android calls these classes by name from the manifest and from the widget
# host, so neither R8 nor the resource shrinker may rename or drop them.
-keep class com.musicwidget.app.** { *; }

# The same entry points spelled out, so a package rename can never hide them.
-keep class * extends android.app.NotificationListenerService { *; }
-keep class * extends android.appwidget.AppWidgetProvider { *; }
-keep class * extends android.content.BroadcastReceiver { *; }
-keep class * extends android.content.ContentProvider { *; }
-keep class * extends androidx.core.content.FileProvider { *; }

# AppCompat inflates views through the viewInflaterClass theme attribute, and
# Material's inflater is created reflectively. (Material's AAR ships this rule
# too; repeating it keeps the intent visible here.)
-keep class com.google.android.material.theme.MaterialComponentsViewInflater { <init>(); }

# Widget layouts are inflated by the launcher process, so every View subclass
# named in a layout XML (and its Context/AttributeSet constructors) must stay.
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Resource ids are plain ints and are never looked up by name in this app
# (no getIdentifier), so the shrinker may drop unused resources safely.
-keep class com.musicwidget.app.R { *; }
-keep class com.musicwidget.app.R$* { *; }

# v2.1-beta3: 起動クラッシュ（v2.2-beta）の再発防止チェック。
#  - Manifest の Application / Activity / Service / Receiver は上の
#    `-keep class com.musicwidget.app.** { *; }` で全部残る。
#  - Compose / Material3 は各 AAR が consumer rules（Composable の
#    @Composable ラムダ・Runtime の内部クラス・Material3 の ViewInflater 等）を
#    同梱している。R8 fullMode は切ってあるので、追加の keep は要らない。
#  - ウィジェットは RemoteViews + フレームワーク API のみで、リフレクションや
#    getIdentifier() は使っていない（プロパティ名・レイアウト名で引かない）。

# v2.1-beta3.0.1: 決済 Now Bar（nowbar-pay-notifier）と同じ安全ルール。
# Material / AppCompat / Compose がリフレクション・アノテーション経由で
# 参照するもの（ViewInflater・Model クラス等）を消させない。
-keepattributes *Annotation*
-keepattributes Signature,InnerClasses,EnclosingMethod
# クラッシュ表示画面に出すスタックトレースを行番号つきで残す
# （難読化しても「どこで落ちたか」が読めるように）。
-keepattributes SourceFile,LineNumberTable

# 起動直後に触る入口（Application / Activity）は名前で呼ばれる。
-keep class com.musicwidget.app.WidgetApp { *; }
-keep class com.musicwidget.app.MainActivity { *; }
-keep class com.musicwidget.app.CrashActivity { *; }

-dontwarn org.jetbrains.annotations.**
