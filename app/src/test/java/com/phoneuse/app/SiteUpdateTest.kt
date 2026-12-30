package com.phoneuse.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The website copy's update: what its manifest is read as, and the bundle's SHA-256 check. */
class SiteUpdateTest {
    private val json = Json

    @Test
    fun `reads a manifest with a bundle`() {
        val o = json.parseToJsonElement(
            """{"version":"2","bundle":{"url":"https://api.thee.bot/v1/app-update/bundle","sha256":"${"a".repeat(64)}"}}"""
        ).jsonObject
        val m = SiteUpdate.parseManifest(o)
        assertEquals("2", m?.version)
        assertEquals("https://api.thee.bot/v1/app-update/bundle", m?.bundleUrl)
        assertEquals("a".repeat(64), m?.bundleSha256)
    }

    @Test
    fun `reads a manifest without a bundle`() {
        val m = SiteUpdate.parseManifest(json.parseToJsonElement("""{"version":"1"}""").jsonObject)
        assertEquals("1", m?.version)
        assertNull(m?.bundleUrl)
        assertNull(m?.bundleSha256)
    }

    @Test
    fun `a manifest without a version is nothing`() {
        assertNull(SiteUpdate.parseManifest(json.parseToJsonElement("""{"bundle":{"url":"https://x"}}""").jsonObject))
    }

    @Test
    fun `a bundle url that is not https is dropped`() {
        val o = json.parseToJsonElement(
            """{"version":"1","bundle":{"url":"http://x","sha256":"${"b".repeat(64)}"}}"""
        ).jsonObject
        val m = SiteUpdate.parseManifest(o)
        assertEquals("1", m?.version)
        assertNull(m?.bundleUrl)
        assertEquals("b".repeat(64), m?.bundleSha256)
    }

    @Test
    fun `the sha-256 of the bytes`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            SiteUpdate.sha256Hex("abc".toByteArray()),
        )
    }
}