package com.netav.safelauncher.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.netav.safelauncher.util.CrashLogger
import com.netav.safelauncher.util.MediaControlHelper

data class LineNotificationMsg(
    val sender: String,
    val text: String,
    val timestampMs: Long
)

data class ActiveMediaInfo(
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val sourcePackage: String = ""
)

/**
 * Optional NotificationListenerService reading active MediaSession metadata
 * (Brave background YouTube, Spotify, SmartTube, NewPipe, RadioDroid, etc.).
 * Degrades cleanly to AudioManager keyevents if Notification Access is not granted.
 */
class MediaSessionListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        CrashLogger.info(this, "MediaSessionListenerService connected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (!lineReaderEnabled || sbn == null) return
        if (sbn.packageName != "jp.naver.line.android") return
        val extras = sbn.notification?.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.contains("ข้อความใหม่")) return
        recordLineMessage(sender.ifEmpty { "LINE" }, text.take(120), sbn.postTime)
    }

    companion object {
        private const val MAX_LINE_BUFFER = 8
        private val lineBuffer = ArrayDeque<LineNotificationMsg>()

        @Volatile
        var lineReaderEnabled: Boolean = false

        @Synchronized
        fun recordLineMessage(sender: String, text: String, timestampMs: Long = System.currentTimeMillis()) {
            val last = lineBuffer.firstOrNull()
            if (last != null && last.sender == sender && last.text == text && (timestampMs - last.timestampMs) < 5_000L) {
                return
            }
            lineBuffer.addFirst(LineNotificationMsg(sender, text, timestampMs))
            while (lineBuffer.size > MAX_LINE_BUFFER) {
                lineBuffer.removeLast()
            }
        }

        @Synchronized
        fun getRecentLineMessages(): List<LineNotificationMsg> = lineBuffer.toList()

        @Synchronized
        fun clearLineMessages() {
            lineBuffer.clear()
        }

        fun isNotificationAccessEnabled(context: Context): Boolean {
            return try {
                val flat = Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ) ?: return false
                val comp = ComponentName(context, MediaSessionListenerService::class.java).flattenToString()
                flat.contains(comp)
            } catch (_: Exception) {
                false
            }
        }

        private fun getActiveController(context: Context): MediaController? {
            if (!isNotificationAccessEnabled(context)) return null
            return try {
                val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                    ?: return null
                val comp = ComponentName(context, MediaSessionListenerService::class.java)
                val sessions = mgr.getActiveSessions(comp) ?: return null
                sessions.firstOrNull {
                    it.playbackState?.state == PlaybackState.STATE_PLAYING
                } ?: sessions.firstOrNull()
            } catch (_: Exception) {
                null
            }
        }

        fun queryCurrentMedia(context: Context): ActiveMediaInfo? {
            val ctrl = getActiveController(context) ?: return null
            val meta = ctrl.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim().orEmpty()
            val playing = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
            if (title.isEmpty() && artist.isEmpty()) return null
            return ActiveMediaInfo(
                title = title,
                artist = artist,
                isPlaying = playing,
                sourcePackage = ctrl.packageName.orEmpty()
            )
        }

        fun playPause(context: Context): Boolean {
            val ctrl = getActiveController(context)
            if (ctrl != null) {
                return try {
                    val state = ctrl.playbackState?.state
                    if (state == PlaybackState.STATE_PLAYING) {
                        ctrl.transportControls.pause()
                    } else {
                        ctrl.transportControls.play()
                    }
                    true
                } catch (_: Exception) {
                    MediaControlHelper.sendPlayPause(context)
                }
            }
            return MediaControlHelper.sendPlayPause(context)
        }

        fun next(context: Context): Boolean {
            val ctrl = getActiveController(context)
            if (ctrl != null) {
                return try {
                    ctrl.transportControls.skipToNext()
                    true
                } catch (_: Exception) {
                    MediaControlHelper.sendNext(context)
                }
            }
            return MediaControlHelper.sendNext(context)
        }

        fun previous(context: Context): Boolean {
            val ctrl = getActiveController(context)
            if (ctrl != null) {
                return try {
                    ctrl.transportControls.skipToPrevious()
                    true
                } catch (_: Exception) {
                    MediaControlHelper.sendPrevious(context)
                }
            }
            return MediaControlHelper.sendPrevious(context)
        }
    }
}
