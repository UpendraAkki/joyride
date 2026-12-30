package com.phoneuse.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePacksTest {
    @Test fun eachLanguageHasOnePack() {
        val codes = VoicePacks.ALL.flatMap { it.codes }
        assertEquals(codes.size, codes.toSet().size)
        assertTrue(VoicePacks.ALL.all { it.sha256.matches(Regex("[0-9a-f]{64}")) && it.bytes in 25_000_000..45_000_000 })
    }

    @Test fun tagsFindTheirPack() {
        assertEquals("en-ru-uk" to "en", VoicePacks.packFor("en-IN")!!.let { it.pack.name to it.language })
        assertEquals("hi-mr-ur" to "hi", VoicePacks.packFor("hi-IN")!!.let { it.pack.name to it.language })
        assertEquals("ko", VoicePacks.packFor("ko-KR")!!.language)
        assertEquals("no", VoicePacks.packFor("nb-NO")!!.language)
        assertEquals("id", VoicePacks.packFor("in-ID")!!.language)
        assertEquals("zh", VoicePacks.packFor("zh-CN")!!.language)
        assertNull(VoicePacks.packFor("zh-TW"))
        assertNull(VoicePacks.packFor("zu-ZA"))
        assertNull(VoicePacks.packFor(""))
    }

    @Test fun nothingIsReadyBeforeTheAppStarted() {
        assertNull(VoicePacks.ready("en-US"))
        assertFalse(VoicePacks.anyReady())
        assertEquals(PackState.Unsupported, VoicePacks.state("en-US"))
    }
}
