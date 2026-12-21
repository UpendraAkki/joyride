package com.phoneuse.phone

import android.view.KeyEvent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A volume the user can set: [id] is the tool argument and its name in tool results, [label] its Korean name in the UI. */
enum class VolumeStream(val id: String, val label: String) {
    MEDIA("media", "미디어"),
    RING("ring", "벨소리"),
    ALARM("alarm", "알람"),
    CALL("call", "통화"),
    ;

    companion object {
        fun of(id: String): VolumeStream? = entries.firstOrNull { it.id == id }
        internal fun requested(stream: String?): VolumeStream? =
            if (stream.isNullOrBlank()) MEDIA else of(stream.trim().lowercase())
    }
}

enum class RingerMode(val id: String, val label: String) {
    SOUND("sound", "소리"),
    VIBRATE("vibrate", "진동"),
    SILENT("silent", "무음"),
    ;

    companion object {
        fun of(id: String): RingerMode? = entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }
    }
}

/** A media button: [keyCode] is its KeyEvent code, [phrase] what the reply says was asked for. */
enum class MediaAction(val id: String, val keyCode: Int, val phrase: String) {
    PLAY("play", KeyEvent.KEYCODE_MEDIA_PLAY, "play"),
    PAUSE("pause", KeyEvent.KEYCODE_MEDIA_PAUSE, "pause"),
    TOGGLE("toggle", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "play/pause"),
    NEXT("next", KeyEvent.KEYCODE_MEDIA_NEXT, "next track"),
    PREVIOUS("previous", KeyEvent.KEYCODE_MEDIA_PREVIOUS, "previous track"),
    STOP("stop", KeyEvent.KEYCODE_MEDIA_STOP, "stop"),
    ;

    companion object {
        fun of(id: String): MediaAction? = entries.firstOrNull { it.id == id }
    }
}

/** What became of a torch change. */
enum class TorchResult { DONE, NO_FLASH, IN_USE, FAILED }

internal sealed interface MediaRequest {
    data class Sent(val action: MediaAction) : MediaRequest
    data class Rejected(val reply: PhoneReply.Failed) : MediaRequest
}

data class BatteryLevel(val percent: Int, val charging: Boolean)

/**
 * The phone's quick controls and state, through public APIs that need no runtime permission; Android's is
 * [AndroidControlsSource]. A status read may throw or answer null: the tool then leaves that field out.
 */
interface ControlsSource {
    /** Turns the back camera's flash on or off. */
    fun torch(on: Boolean): TorchResult

    /** True when the device has one fixed volume (a TV, some tablets): nothing below can change. */
    fun volumeFixed(): Boolean

    fun maxVolume(stream: VolumeStream): Int

    fun volume(stream: VolumeStream): Int

    /** Throws [SecurityException] when the change would switch Do Not Disturb (the app has no policy access). */
    fun setVolume(stream: VolumeStream, level: Int)

    fun ringer(): RingerMode?

    /** Throws [SecurityException] like [setVolume]. */
    fun setRinger(mode: RingerMode)

    /** Presses and releases a media button; whichever player holds the media session gets it. */
    fun mediaKey(keyCode: Int)

    fun musicActive(): Boolean

    fun battery(): BatteryLevel?

    fun doNotDisturb(): Boolean?

    fun airplaneMode(): Boolean

    /** "wifi", "cellular", "other" (connected some other way) or "none". */
    fun network(): String

    fun freeStorageBytes(): Long
}

/**
 * flashlight, set_volume, media_control and device_status: one-call controls that need no screen work. Nothing
 * here asks for confirmation, since every change is harmless and undone by the opposite call. [pause] waits for
 * a player to react before media_control reads whether sound is playing.
 */
class ControlsTool(
    private val source: ControlsSource,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) {
    fun flashlight(on: Boolean): PhoneReply = when (source.torch(on)) {
        TorchResult.DONE -> PhoneReply.Ok(if (on) "OK: turned the flashlight on" else "OK: turned the flashlight off", outcome = PhoneOutcome.flashlightRequested(on))
        TorchResult.NO_FLASH -> PhoneReply.Failed("this phone has no flashlight (camera flash)")
        TorchResult.IN_USE -> PhoneReply.Failed("another app is using the camera, so the flashlight can't change. Close the app using the camera and try again.")
        TorchResult.FAILED -> PhoneReply.Failed("couldn't change the flashlight")
    }

    /** Sets [stream]'s level to [percent] of its maximum and/or the ringer mode; a blank [stream] is media. */
    fun volume(stream: String?, percent: Int?, ringer: String?): PhoneReply {
        val target = VolumeStream.requested(stream)
            ?: return PhoneReply.Failed("stream must be one of ${VolumeStream.entries.map { it.id }}")
        val mode = ringer?.takeIf(String::isNotBlank)?.let {
            RingerMode.of(it) ?: return PhoneReply.Failed("ringer must be one of ${RingerMode.entries.map { m -> m.id }}")
        }
        if (percent == null && mode == null) return PhoneReply.Failed("percent or ringer required")
        if (percent != null && percent !in 0..100) return PhoneReply.Failed("percent must be 0-100")
        if (source.volumeFixed()) return PhoneReply.Failed("this device has a fixed volume that can't be changed")

        var levelNow: String? = null
        var ringerBeforeFailure: PhoneOutcome? = null
        var reportedLevel: Int? = null
        var reportedRinger: RingerMode? = null
        try {
            if (mode != null) {
                source.setRinger(mode)
                reportedRinger = read { source.ringer() }
                if (reportedRinger != null && reportedRinger != mode) return PhoneReply.Failed(
                    "the ringer mode didn't change (now: ${reportedRinger.id}). $USE_QUICK_SETTINGS",
                    PhoneOutcome.volumeReadback(null, null, mode, reportedRinger),
                )
                ringerBeforeFailure = PhoneOutcome.ringerBeforeVolumeFailure(mode, verified = reportedRinger == mode)
            }
            if (percent != null) {
                val max = read { source.maxVolume(target) }?.takeIf { it > 0 } ?: return PhoneReply.Failed(
                    "couldn't read the ${target.id} volume",
                    ringerBeforeFailure,
                )
                val wanted = level(percent, max)
                source.setVolume(target, wanted)
                // Read back: the phone may keep a minimum (alarm, call) or refuse the change in its current mode.
                val now = read { source.volume(target) }?.takeIf { it in 0..max }
                levelNow = if (now == null) {
                    "asked to set the ${target.id} volume to $percent% but couldn't check the current volume"
                } else {
                    reportedLevel = percentOf(now, max)
                    "${target.id} volume $reportedLevel% ($now/$max)" +
                        if (now == wanted) "" else " — not the requested $percent% (this volume's allowed range or the current mode may be why)"
                }
            }
        } catch (e: SecurityException) {
            return PhoneReply.Failed(
                DND_BLOCKED + when {
                    ringerBeforeFailure == null -> ""
                    reportedRinger == null -> " (asked to change the ringer mode but couldn't check the current mode)"
                    else -> " (the ringer mode was changed to ${reportedRinger.id})"
                },
                ringerBeforeFailure,
            )
        }
        // The ringer is read last: a ring level of 0 or above 0 moves it too.
        if (mode != null && percent != null) reportedRinger = read { source.ringer() }
        val ringerNow = when {
            mode == null -> null
            reportedRinger == null -> "ringer mode ${mode.id} requested (current mode unknown)"
            else -> "ringer mode ${reportedRinger.id}"
        }
        return PhoneReply.Ok(
            "OK: " + listOfNotNull(ringerNow, levelNow).joinToString(", "),
            outcome = PhoneOutcome.volumeReadback(reportedLevel, percent, mode, reportedRinger),
        )
    }

    /**
     * Sends a media button. Nothing tells the app whether a player took it, so the reply says only that it was
     * asked for, plus whether sound is playing a moment later.
     */
    fun media(action: String): PhoneReply = when (val request = requestMedia(action)) {
        is MediaRequest.Sent -> readMedia(request)
        is MediaRequest.Rejected -> request.reply
    }

    internal fun requestMedia(action: String): MediaRequest {
        val a = action.wire()?.let { MediaAction.of(it) }
            ?: return MediaRequest.Rejected(PhoneReply.Failed("action must be one of ${MediaAction.entries.map { it.id }}"))
        return try {
            source.mediaKey(a.keyCode)
            MediaRequest.Sent(a)
        } catch (e: RuntimeException) {
            MediaRequest.Rejected(PhoneReply.Failed("couldn't send the media button"))
        }
    }

    internal fun readMedia(request: MediaRequest.Sent): PhoneReply {
        val a = request.action
        pause(SETTLE_MS)
        val playing = runCatching { source.musicActive() }.getOrNull()
        val state = when {
            playing == null -> ""
            a == MediaAction.PLAY && !playing -> " No sound yet: maybe no player took it; if needed, open a music app and play there."
            (a == MediaAction.PAUSE || a == MediaAction.STOP) && playing -> " Sound is still playing: the app may ignore media buttons."
            playing -> " Sound is playing now."
            else -> " No sound is playing now."
        }
        return PhoneReply.Ok("OK: sent the ${a.phrase} button (can't tell whether a player took it).$state", outcome = PhoneOutcome.mediaReadback(playing))
    }

    /** The phone's state as compact JSON; a value the phone would not give is left out. */
    fun status(): PhoneReply {
        val json = buildJsonObject {
            read { source.battery() }?.let { b ->
                putJsonObject("battery") {
                    put("percent", b.percent)
                    put("charging", b.charging)
                }
            }
            val volumes = STATUS_STREAMS.mapNotNull { s -> read { percentOrNull(source.volume(s), source.maxVolume(s)) }?.let { s.id to it } }
            if (volumes.isNotEmpty()) putJsonObject("volume") { volumes.forEach { (id, percent) -> put(id, percent) } }
            read { source.ringer() }?.let { put("ringer", it.id) }
            read { source.doNotDisturb() }?.let { put("do_not_disturb", it) }
            read { source.airplaneMode() }?.let { put("airplane_mode", it) }
            read { source.network() }?.let { put("network", it) }
            // Decimal gigabytes with one decimal, as the phone's own storage screen counts.
            read { source.freeStorageBytes() }?.takeIf { it >= 0 }?.let { put("storage_free_gb", (it / 1e8).roundToLong() / 10.0) }
        }
        if (json.isEmpty()) return PhoneReply.Failed("couldn't read the phone's state")
        return PhoneReply.Ok(json.toString())
    }

    private inline fun <T : Any> read(block: () -> T?): T? = try {
        block()
    } catch (e: Exception) {
        null
    }

    /** A tool argument as its lower-case id; blank reads as not given. */
    private fun String?.wire(): String? = this?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun percentOrNull(level: Int, max: Int): Int? = if (max > 0) percentOf(level, max) else null

    companion object {
        /** How long a player gets to react before media_control reads whether sound is playing. */
        const val SETTLE_MS = 400L

        private val STATUS_STREAMS = listOf(VolumeStream.MEDIA, VolumeStream.RING, VolumeStream.ALARM)

        private const val USE_QUICK_SETTINGS = "Open quick settings on the screen and change it there."

        /** For the model: Android refused because the change would switch Do Not Disturb, which only the user can allow. */
        const val DND_BLOCKED = "This change would switch Do Not Disturb, which the app can do only after the user allows it under " +
            "'Do Not Disturb access' in the phone's settings. Until then: $USE_QUICK_SETTINGS"

        /** [percent] of [max] as a volume step, rounded; anything above 0% is at least step 1 (never silent). */
        fun level(percent: Int, max: Int): Int {
            val scaled = (percent * max / 100.0).roundToInt()
            return if (percent > 0 && scaled == 0) 1 else scaled
        }

        fun percentOf(level: Int, max: Int): Int = (level * 100.0 / max).roundToInt().coerceIn(0, 100)
    }
}
