package com.phoneuse.service

import android.media.AudioAttributes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPlaybackTest {
    @Test fun musicVideosAndGamesCount() {
        assertTrue(MediaPlayback.isMedia(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC))
        assertTrue(MediaPlayback.isMedia(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MOVIE))
        assertTrue(MediaPlayback.isMedia(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_UNKNOWN))
        assertTrue(MediaPlayback.isMedia(AudioAttributes.USAGE_GAME, AudioAttributes.CONTENT_TYPE_UNKNOWN))
    }

    @Test fun ourTypingTickAndReadAloudDoNot() {
        assertFalse(MediaPlayback.isMedia(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SONIFICATION))
        assertFalse(MediaPlayback.isMedia(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SPEECH))
    }

    @Test fun notificationsAndAlarmsDoNot() {
        assertFalse(MediaPlayback.isMedia(AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.CONTENT_TYPE_SONIFICATION))
        assertFalse(MediaPlayback.isMedia(AudioAttributes.USAGE_ALARM, AudioAttributes.CONTENT_TYPE_MUSIC))
    }
}
