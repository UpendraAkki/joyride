package com.phoneuse.app

import android.app.NotificationManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.phoneuse.live.LiveVoice

/**
 * When the app may make a sound nobody asked for at that very moment, so that it never speaks up in a meeting, at night
 * or into a phone call. What somebody taps for ("Read aloud" in the chat) always plays.
 */
object SoundManners {
    /** What the phone is set to, and what it is doing right now. */
    data class Phone(
        /** On silent or vibrate, or with Do Not Disturb on. */
        val quiet: Boolean = false,
        val inCall: Boolean = false,
        /** Music, a video or a game is playing. */
        val playing: Boolean = false,
        /** The phone's own setting for sounds on touch. */
        val touchSounds: Boolean = true,
        /** Sound reaches only the person's own ears. Not Bluetooth audio: that may as well be a speaker or a car. */
        val earsOnly: Boolean = false,
        val screenReader: Boolean = false,
    )

    /** The soft typing sound beside the cursor: only where the phone's own keys would click as well. */
    fun mayTick(p: Phone): Boolean = p.touchSounds && !p.quiet && !p.inCall && !p.playing

    /** Reading an answer aloud by itself, for someone who switched that on. */
    fun mayRead(p: Phone): Boolean = !p.inCall && (!p.quiet || p.earsOnly || p.screenReader)

    /** Reading a question or an approval aloud. A screen reader already says it. */
    fun mayAsk(p: Phone): Boolean = mayRead(p) && !p.screenReader

    private val OWN_EARS = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_HEARING_AID,
    )

    fun phone(context: Context): Phone {
        val audio = context.getSystemService(AudioManager::class.java)
        val filter = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        val mode = audio?.mode
        return Phone(
            quiet = (audio != null && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) ||
                (filter != null && filter > NotificationManager.INTERRUPTION_FILTER_ALL),
            // Some speech recognizers switch to the communication mode themselves: that is Live listening, no call.
            inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE ||
                (mode == AudioManager.MODE_IN_COMMUNICATION && !LiveVoice.listening.value),
            playing = audio?.isMusicActive == true,
            touchSounds = Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0,
            earsOnly = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in OWN_EARS } == true,
            screenReader = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true,
        )
    }
}
