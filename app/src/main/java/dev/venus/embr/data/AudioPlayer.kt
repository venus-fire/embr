package dev.venus.embr.data

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One audio post being played. */
data class AudioTrack(
    val key: String,
    val url: String,
    val title: String,
    val artist: String,
    val artUrl: String,
)

/**
 * A single audio player for the whole app. Audio posts are short and only one
 * should ever be audible, so there is no queue: playing a new track stops the
 * old one.
 *
 * [visiblePostIds] is what the feeds report from their list state. The mini
 * card only appears once the post that is playing has scrolled out of sight.
 */
object AudioPlayer {
    var current by mutableStateOf<AudioTrack?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var visiblePostIds by mutableStateOf<Set<String>>(emptySet())
    var error by mutableStateOf<String?>(null)
        private set

    private var player: MediaPlayer? = null

    fun play(track: AudioTrack) {
        if (current?.key == track.key) {
            toggle()
            return
        }
        stop()
        error = null
        current = track
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            runCatching {
                setDataSource(track.url)
                setOnPreparedListener {
                    it.start()
                    playing = true
                }
                setOnCompletionListener {
                    playing = false
                    current = null
                }
                setOnErrorListener { _, what, extra ->
                    error = "audio failed ($what/$extra)"
                    playing = false
                    true
                }
                prepareAsync()
            }.onFailure {
                error = it.message ?: "could not open the audio"
                playing = false
                current = null
            }
        }
    }

    fun toggle() {
        val mp = player ?: return
        runCatching {
            if (mp.isPlaying) {
                mp.pause()
                playing = false
            } else {
                mp.start()
                playing = true
            }
        }
    }

    fun stop() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playing = false
        current = null
    }

    /** True when the mini card should be on screen. */
    val showMini: Boolean
        get() = current != null && current?.key !in visiblePostIds
}
