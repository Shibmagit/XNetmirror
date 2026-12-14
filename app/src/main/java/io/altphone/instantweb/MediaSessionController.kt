package io.altphone.instantweb

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.view.KeyEvent

/**
 * Integrates WebView video playback with Android [MediaSession] for Bluetooth headset
 * play/pause/skip controls without requesting competing AudioFocus (Chromium WebView
 * manages AudioFocus natively for phone calls and competing audio).
 */
class MediaSessionController(
    context: Context,
    private val onPlayRequested: () -> Unit,
    private val onPauseRequested: () -> Unit,
    private val onToggleRequested: () -> Unit,
    private val onSeekBackRequested: () -> Unit,
    private val onSeekForwardRequested: () -> Unit
) {

    private val mediaSession = MediaSession(context, "InstantMirrorSession")

    init {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            mediaSession.setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
        }
        mediaSession.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = onPlayRequested()
            override fun onPause() = onPauseRequested()
            override fun onSkipToPrevious() = onSeekBackRequested()
            override fun onSkipToNext() = onSeekForwardRequested()
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val handled = super.onMediaButtonEvent(mediaButtonIntent)
                if (!handled && mediaButtonIntent.action == Intent.ACTION_MEDIA_BUTTON) {
                    val event = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(
                            Intent.EXTRA_KEY_EVENT,
                            KeyEvent::class.java
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (event?.action == KeyEvent.ACTION_DOWN &&
                        event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    ) {
                        onToggleRequested()
                        return true
                    }
                }
                return handled
            }
        })
        updatePlaybackState(isPlaying = false)
    }

    fun onPlaybackChanged(isPlaying: Boolean) {
        if (isPlaying) {
            mediaSession.isActive = true
        }
        updatePlaybackState(isPlaying)
    }

    private fun updatePlaybackState(isPlaying: Boolean) {
        val state = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (isPlaying) 1.0f else 0f)
            .build()
        mediaSession.setPlaybackState(playbackState)
    }

    fun release() {
        mediaSession.isActive = false
        mediaSession.release()
    }
}
