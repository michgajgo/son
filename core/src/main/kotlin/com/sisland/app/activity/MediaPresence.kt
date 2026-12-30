package com.sisland.app.activity

enum class MediaPlayback { PLAYING, PAUSED, LOADING, INACTIVE }

/** Android can restore a paused session even when nothing has played since the overlay was enabled. */
class MediaPresence {
    private var observedPlayback = false
    var playing = false
        private set
    var retainedPause = false
        private set

    fun update(playback: MediaPlayback) {
        if (playback == MediaPlayback.PLAYING) observedPlayback = true
        if (playback == MediaPlayback.INACTIVE) observedPlayback = false
        playing = playback == MediaPlayback.PLAYING || (playback == MediaPlayback.LOADING && observedPlayback)
        retainedPause = playback == MediaPlayback.PAUSED && observedPlayback
    }
}
