package com.phoneuse.service

import android.media.AudioAttributes

/**
 * Whether a playing stream is music, a video or a game: what a run must not leave behind for the chat. Sound
 * effects and speech are not, which keeps out our own typing tick and read-aloud voice.
 */
internal object MediaPlayback {
    fun isMedia(usage: Int, contentType: Int): Boolean =
        (usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME) &&
            contentType != AudioAttributes.CONTENT_TYPE_SONIFICATION &&
            contentType != AudioAttributes.CONTENT_TYPE_SPEECH
}
