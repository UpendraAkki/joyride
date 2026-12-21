package com.phoneuse.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which backends are our hosted AI (unattended background jobs stay off it: AgentRunner.unattendedBackend), and
 * which have a web search tool (only those are told they do).
 */
class HostedBackendTest {
    @Test fun ourServerIsHosted() {
        val backend = ModelBackend.Chat(AuthMode.COMPATIBLE, ModelProviders.compatibleEndpoint(HostedPlan.OPENAI_BASE), "install-token")
        assertTrue(backend.hosted)
    }

    @Test fun theUsersOwnGeminiKeyIsNotHosted() {
        assertFalse(ModelBackend.Chat(AuthMode.GEMINI, ModelProviders.endpoint(AuthMode.GEMINI)!!, "own-key").hosted)
    }

    @Test fun anotherCompatibleServerIsNotHosted() {
        val backend = ModelBackend.Chat(AuthMode.COMPATIBLE, ModelProviders.compatibleEndpoint("https://example.test/v1/"), "")
        assertFalse(backend.hosted)
    }

    @Test fun geminiAndCompatibleServersHaveNoWebSearch() {
        assertFalse(ModelProviders.supportsWebSearch(AuthMode.GEMINI))
        assertFalse(ModelProviders.supportsWebSearch(AuthMode.COMPATIBLE))
    }
}
