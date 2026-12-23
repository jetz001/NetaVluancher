package com.netav.safelauncher.service

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import com.netav.safelauncher.util.CrashLogger
import com.netav.safelauncher.util.MediaControlHelper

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

    companion object {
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
