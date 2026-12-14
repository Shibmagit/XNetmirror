package io.altphone.instantweb

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build

/**
 * Integrates WebView video playback with Android [AudioManager] (auto-pausing on phone calls
 * or competing audio) and [MediaSession] (Bluetooth headset play/pause/skip controls).
 */
class MediaSessionController(
    context: Context,
    private val onPlayRequested: () -> Unit,
    private val onPauseRequested: () -> Unit,
    private val onToggleRequested: () -> Unit,
    private val onSeekBackRequested: () -> Unit,
    private val onSeekForwardRequested: () -> Unit
) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mediaSession = MediaSession(context, "InstantMirrorSession")
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var pausedByTransientLoss = false

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                pausedByTransientLoss = false
                onPauseRequested()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                pausedByTransientLoss = true
                onPauseRequested()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByTransientLoss) {
                    pausedByTransientLoss = false
                    onPlayRequested()
                }
            }
        }
    }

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
            override fun onMediaButtonEvent(mediaButtonIntent: android.content.Intent): Boolean {
                val handled = super.onMediaButtonEvent(mediaButtonIntent)
                if (!handled && mediaButtonIntent.action == android.content.Intent.ACTION_MEDIA_BUTTON) {
                    val event = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(
                            android.content.Intent.EXTRA_KEY_EVENT,
                            android.view.KeyEvent::class.java
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(android.content.Intent.EXTRA_KEY_EVENT)
                    }
                    if (event?.action == android.view.KeyEvent.ACTION_DOWN &&
                        event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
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
            requestFocus()
            mediaSession.isActive = true
        } else {
            abandonFocus()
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

    private fun requestFocus() {
        if (hasAudioFocus) return
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        if (!hasAudioFocus) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        }
        hasAudioFocus = false
    }

    fun release() {
        abandonFocus()
        mediaSession.isActive = false
        mediaSession.release()
    }
}
