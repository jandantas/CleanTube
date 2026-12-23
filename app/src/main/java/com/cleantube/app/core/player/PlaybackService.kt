package com.cleantube.app.core.player

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.cleantube.app.BuildConfig
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject
    lateinit var playerManager: PlayerManager

    private var mediaSession: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "ForegroundServiceStartNotAllowedException while updating media notification")
                }
            }
        })

        val activityIntent = Intent().apply {
            setClassName(packageName, "com.cleantube.app.MainActivity")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            SESSION_ACTIVITY_REQUEST_CODE,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, playerManager.exoPlayer)
            .setId(MEDIA_SESSION_ID)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            player?.stop()
            stopSelf()
        }
    }

    override fun onDestroy() {
        // Release only the session; the singleton ExoPlayer in PlayerManager
        // remains alive across service restarts and configuration changes.
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CleanTubeService"
        private const val MEDIA_SESSION_ID = "cleantube_media_session"
        private const val SESSION_ACTIVITY_REQUEST_CODE = 1001
    }
}
