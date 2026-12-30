package com.phoneuse.live

import com.phoneuse.live.LiveEar.Face
import com.phoneuse.live.LiveEar.Mic
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveEarTest {
    private fun listening(at: Long = 0L) = LiveEar().apply {
        hear(at, sound = false, partial = "", open = true)
        assertEquals(Face.LISTENING, face(at))
    }

    @Test fun betweenTwoSentencesItStillListens() {
        val ear = LiveEar()
        assertEquals(Mic.MAY_OPEN, ear.hear(0, false, "", false))
        assertEquals(Face.OPENING, ear.face(0))
        ear.hear(300, false, "", true)
        assertEquals(Face.LISTENING, ear.face(300))
        // The session ended with a sentence; the next one opens a moment later.
        for (t in 400L..1_200L step 100) {
            assertEquals(Mic.MAY_OPEN, ear.hear(t, false, "", false))
            assertEquals(Face.LISTENING, ear.face(t))
        }
        // It really does not open: said.
        ear.hear(300 + LiveEar.GAP_MS, false, "", false)
        assertEquals(Face.OPENING, ear.face(300 + LiveEar.GAP_MS))
    }

    @Test fun aSoundClosesTheMicrophoneAtOnceAndIsSaidOnceItLasts() {
        val ear = listening()
        assertEquals(Mic.CLOSE, ear.hear(100, true, "", true))
        assertEquals(Face.LISTENING, ear.face(100))
        assertEquals(Mic.CLOSE, ear.hear(700, true, "", false))
        assertEquals(Face.PAUSED, ear.face(700))
        // It ends: still paused until the microphone is open again, with nothing in between.
        assertEquals(Mic.REST, ear.hear(1_000, false, "", false))
        assertEquals(Face.PAUSED, ear.face(1_000))
        assertEquals(Mic.MAY_OPEN, ear.hear(1_700, false, "", false))
        assertEquals(Face.PAUSED, ear.face(1_700))
        ear.hear(1_800, false, "", true)
        assertEquals(Face.LISTENING, ear.face(1_800))
    }

    @Test fun aGapBetweenTwoVideosDoesNotOpenIt() {
        val ear = listening()
        ear.hear(100, true, "", true)
        ear.hear(9_000, true, "", false)
        assertEquals(Face.PAUSED, ear.face(9_000))
        assertEquals(Mic.REST, ear.hear(9_100, false, "", false))
        assertEquals(Mic.REST, ear.hear(10_300, false, "", false))
        assertEquals(Mic.CLOSE, ear.hear(10_400, true, "", false))
        assertEquals(Face.PAUSED, ear.face(10_400))
    }

    @Test fun aBlipDoesNotCutOffWhoSpeaks() {
        val ear = listening()
        assertEquals(Mic.KEEP, ear.hear(1_000, true, "open the", true))
        assertEquals(Mic.KEEP, ear.hear(1_200, true, "open the camera", true))
        assertEquals(Mic.MAY_OPEN, ear.hear(1_300, false, "open the camera", true))
        assertEquals(Face.LISTENING, ear.face(1_300))
    }

    @Test fun theBeepOfARecognizerDoesNotCloseIt() {
        val ear = LiveEar()
        ear.hear(0, false, "", false)
        assertEquals(Mic.KEEP, ear.hear(120, true, "", false, starting = true))
        assertEquals(Mic.KEEP, ear.hear(240, true, "", true))
        assertEquals(Mic.MAY_OPEN, ear.hear(360, false, "", true))
        assertEquals(Face.LISTENING, ear.face(360))
    }

    @Test fun whatWasSaidBeforeASoundIsKeptWithoutTheSoundsWords() {
        val ear = listening()
        ear.hear(1_000, true, "add milk to my list", true)
        assertEquals(Mic.CLOSE, ear.hear(1_500, true, "add milk to my list welcome back to the channel", true))
        assertEquals("add milk to my list", ear.saidBefore)
    }

    @Test fun musicThatWasPlayingGetsAMomentToStop() {
        val ear = LiveEar()
        assertEquals(Mic.CLOSE, ear.hear(0, true, "", false))
        assertEquals(Face.OPENING, ear.face(600))
        ear.hear(800, false, "", false)
        assertEquals(Face.OPENING, ear.face(800))
        ear.hear(1_600, false, "", true)
        assertEquals(Face.LISTENING, ear.face(1_600))
        // It does not stop: said.
        val loud = LiveEar()
        loud.hear(0, true, "", false)
        assertEquals(Face.PAUSED, loud.face(LiveEar.OPENING_MS))
        assertEquals(Face.PAUSED, LiveEar().apply { hear(0, true, "", false) }.face(0, call = true))
    }
}
