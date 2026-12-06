package com.musicwidget.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Watches the media session of the supported players (Apple Music, Spotify,
 * Amazon Music, LINE MUSIC) and pushes a widget refresh on every metadata /
 * playback-state change.
 *
 * The service is only active while the user has granted notification access;
 * that same grant is what allows MediaSessionManager.getActiveSessions().
 */
class MusicNotificationListener : NotificationListenerService() {

    private var controller: MediaController? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * v3.1-beta1 / v3.1-beta8: 再生バーの1秒更新。
     *
     * 「再生中（STATE_PLAYING）・バー表示 ON・画面 ON・ウィジェット設置済み」を
     * 満たすときだけ 1秒ごとに動き、ウィジェット全体ではなくバー（widget_progress）
     * だけを部分的に差し替える。毎ティックで再生位置をセッションから読み直して
     * 補正し（[NowPlaying.syncPosition]）、停止した瞬間・画面が消えた瞬間に
     * [stopProgressTicker] で即座に止まる。
     */
    private val progressTicker = object : Runnable {
        override fun run() {
            if (!shouldTickProgress()) {
                stopProgressTicker()
                return
            }
            // 1秒ごとに本物の再生位置へ合わせる（ドリフト防止）。
            NowPlaying.syncPosition(controller?.playbackState)
            if (!shouldTickProgress()) {
                stopProgressTicker()
                return
            }
            WidgetUpdater.updateProgressOnly(this@MusicNotificationListener)
            mainHandler.postDelayed(this, ProgressSync.TICK_MS)
        }
    }

    /** 画面の ON / OFF で1秒更新をすぐ止める／再開する。 */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> syncProgressTicker()
                Intent.ACTION_SCREEN_OFF -> stopProgressTicker()
            }
        }
    }

    private fun isInteractive(): Boolean {
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager
        return power?.isInteractive ?: true
    }

    private fun shouldTickProgress(): Boolean = ProgressSync.shouldTick(
        playing = NowPlaying.isPlaying && NowPlaying.hasSession,
        showProgress = WidgetPrefs.showProgress(this),
        interactive = isInteractive(),
        hasPlacedWidgets = WidgetUpdater.hasPlacedWidgets(this)
    )

    /** 条件を満たすときだけ1秒ティックを走らせる（何度呼んでもよい）。 */
    private fun syncProgressTicker() {
        mainHandler.removeCallbacks(progressTicker)
        if (shouldTickProgress()) {
            mainHandler.postDelayed(progressTicker, ProgressSync.TICK_MS)
        }
    }

    private fun stopProgressTicker() {
        mainHandler.removeCallbacks(progressTicker)
    }

    override fun onCreate() {
        super.onCreate()
        // v2.1-beta5: グレースピリオドの末にジャケ写が本当に無くなったら、
        // グレーの ♪ に差し替えて塗り直す。
        NowPlaying.onArtExpired = { mainHandler.post { pushUpdate() } }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter)
        syncProgressTicker()
    }

    override fun onDestroy() {
        NowPlaying.onArtExpired = null
        stopProgressTicker()
        try {
            unregisterReceiver(screenReceiver)
        } catch (e: Exception) {
            // 登録前に落ちた場合など。
        }
        super.onDestroy()
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            NowPlaying.hasSession = true
            NowPlaying.applyMetadata(metadata)
            pushUpdate()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            NowPlaying.hasSession = true
            NowPlaying.applyPlaybackState(state)
            pushUpdate()
            // v3.1-beta1: 再生が始まったら1秒更新を開始、止まったら即停止。
            syncProgressTicker()
        }

        override fun onSessionDestroyed() {
            detach()
            NowPlaying.clear()
            pushUpdate()
        }
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener {
        mainHandler.post { bindController() }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        try {
            manager?.addOnActiveSessionsChangedListener(
                sessionsChanged,
                ComponentName(this, MusicNotificationListener::class.java),
                mainHandler
            )
        } catch (e: Exception) {
            // Access revoked between connect and registration.
        }
        bindController()
    }

    override fun onListenerDisconnected() {
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        try {
            manager?.removeOnActiveSessionsChangedListener(sessionsChanged)
        } catch (e: Exception) {
            // Ignore: listener already gone.
        }
        detach()
        NowPlaying.clear()
        pushUpdate()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!NowPlaying.isEnabled(this, sbn?.packageName)) return
        if (controller == null) {
            bindController()
        } else {
            readNow()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (!NowPlaying.isEnabled(this, sbn?.packageName)) return
        if (controller == null) {
            NowPlaying.clear()
            pushUpdate()
        }
    }

    private fun bindController() {
        val fresh = SessionAccess.activeController(this)
        if (fresh == null) {
            detach()
            NowPlaying.hasSession = false
            pushUpdate()
            return
        }
        NowPlaying.packageName = fresh.packageName
        val sameSession = controller?.sessionToken == fresh.sessionToken
        if (!sameSession) {
            detach()
            controller = fresh
            try {
                fresh.registerCallback(callback, mainHandler)
            } catch (e: Exception) {
                // Session died between lookup and registration.
            }
        }
        readNow()
    }

    private fun readNow() {
        val current = controller ?: return
        // v2.0-beta3: オフにされたアプリのセッションは読まない（選び直す）。
        if (!NowPlaying.isEnabled(this, current.packageName)) {
            detach()
            bindController()
            return
        }
        NowPlaying.hasSession = true
        NowPlaying.packageName = current.packageName
        // v2.0-beta3: 実際に鳴っているアプリだけを「最後に使ったアプリ」として覚える。
        // （止まっているセッションで上書きすると、Apple Music を落としたときに
        //   Amazon Music を選んでしまう。）
        if (NowPlaying.isPlayingState(current.playbackState?.state)) {
            WidgetPrefs.setLastMusicPackage(this, current.packageName)
        }
        NowPlaying.applyMetadata(current.metadata)
        NowPlaying.applyPlaybackState(current.playbackState)
        pushUpdate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // v2.0-beta3: ダークモードの切り替え（と文字サイズ・言語の変更）で、
        // ウィジェットの色をすぐ塗り直す。
        pushUpdate()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 設定画面で対応アプリを切り替えたとき、購読先を選び直す。
        when (intent?.action) {
            ACTION_REBIND -> bindController()
            // v3.1-beta8: ウィジェットが置かれた直後から 1秒更新を回す
            // （再生中にウィジェットを追加してもバーが止まったままにならない）。
            ACTION_SYNC_PROGRESS -> syncProgressTicker()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun detach() {
        try {
            controller?.unregisterCallback(callback)
        } catch (e: Exception) {
            // Ignore.
        }
        controller = null
    }

    private fun pushUpdate() {
        WidgetUpdater.updateAll(this)
        syncProgressTicker()
    }

    companion object {
        /** 設定画面から「対応アプリを選び直して」と頼むためのアクション。 */
        const val ACTION_REBIND = "com.musicwidget.app.action.REBIND"

        /** v3.1-beta8: ウィジェット設置時に 1秒更新を開始してもらうアクション。 */
        const val ACTION_SYNC_PROGRESS = "com.musicwidget.app.action.SYNC_PROGRESS"

        /** ウィジェットが置かれたら、リスナーに再生バーの1秒更新を始めさせる。 */
        fun requestProgressSync(context: Context) {
            try {
                context.startService(
                    Intent(context, MusicNotificationListener::class.java)
                        .setAction(ACTION_SYNC_PROGRESS)
                )
            } catch (e: Exception) {
                // 起こせない端末では、次の再生状態の変化で自然に始まる。
            }
        }
    }
}
