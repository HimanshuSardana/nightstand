package com.nightstand.app.data

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.nightstand.app.MainActivity
import com.nightstand.app.R

// Publishes narration playback to the system media controls (notification
// shade / QS media player) via a framework MediaSession + media notification.
class NarrationMediaController(
    private val context: Context,
    private val title: String,
    private val onPlayRequest: () -> Unit,
    private val onPauseRequest: () -> Unit,
    private val onStopRequest: () -> Unit,
) {
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var visible = false
    private var subtitle: String = ""

    private val session = MediaSession(context.applicationContext, "nightstand-narration").apply {
        @Suppress("DEPRECATION")
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = onPlayRequest()
            override fun onPause() = onPauseRequest()
            override fun onStop() = onStopRequest()
        })
        isActive = true
    }

    init {
        NarrationActionRouter.active = this
    }

    fun dispatchToggle() {
        if (isPlayingNow) onPauseRequest() else onPlayRequest()
    }

    fun dispatchStop() = onStopRequest()

    private var isPlayingNow = false

    fun ensurePermission(activity: Activity?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || activity == null) return
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_POST_NOTIFICATIONS,
            )
        }
    }

    fun setPlaying(playing: Boolean, subtitle: String) {
        this.subtitle = subtitle
        isPlayingNow = playing
        if (playing && !visible) ensurePermission(context as? Activity)
        if (playing) visible = true
        if (!visible) {
            session.setPlaybackState(idleState())
            return
        }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, subtitle)
                .build(),
        )
        session.setPlaybackState(if (playing) playingState() else pausedState())
        notificationManager.notify(NOTIFICATION_ID, buildNotification(playing))
    }

    fun hide() {
        visible = false
        isPlayingNow = false
        session.setPlaybackState(idleState())
        notificationManager.cancel(NOTIFICATION_ID)
    }

    fun release() {
        if (NarrationActionRouter.active === this) NarrationActionRouter.active = null
        hide()
        session.release()
    }

    private fun playingState() = PlaybackState.Builder()
        .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
        .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, ServerConfig.ttsRate)
        .build()

    private fun pausedState() = PlaybackState.Builder()
        .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
        .setState(PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
        .build()

    private fun idleState() = PlaybackState.Builder()
        .setActions(PlaybackState.ACTION_PLAY)
        .setState(PlaybackState.STATE_NONE, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
        .build()

    private fun buildNotification(playing: Boolean): Notification {
        ensureChannel()
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleAction = if (playing) {
            Notification.Action.Builder(
                android.R.drawable.ic_media_pause,
                "Pause",
                sessionActionIntent(ACTION_TOGGLE),
            ).build()
        } else {
            Notification.Action.Builder(
                android.R.drawable.ic_media_play,
                "Play",
                sessionActionIntent(ACTION_TOGGLE),
            ).build()
        }
        val stopAction = Notification.Action.Builder(
            R.drawable.ic_notification_stop,
            "Stop",
            sessionActionIntent(ACTION_STOP),
        ).build()
        val style = Notification.MediaStyle()
            .setMediaSession(session.sessionToken)
            .setShowActionsInCompactView(0)
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setStyle(style)
            .addAction(toggleAction)
            .addAction(stopAction)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .build()
    }

    private fun sessionActionIntent(action: String): PendingIntent {
        val intent = Intent(context, NarrationActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Narration", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "narration"
        private const val NOTIFICATION_ID = 4242
        private const val REQUEST_POST_NOTIFICATIONS = 4243
        const val ACTION_TOGGLE = "com.nightstand.app.NARRATION_TOGGLE"
        const val ACTION_STOP = "com.nightstand.app.NARRATION_STOP"
    }
}

object NarrationActionRouter {
    var active: NarrationMediaController? = null
}

class NarrationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val controller = NarrationActionRouter.active ?: return
        when (intent?.action) {
            NarrationMediaController.ACTION_TOGGLE -> controller.dispatchToggle()
            NarrationMediaController.ACTION_STOP -> controller.dispatchStop()
        }
    }
}
