package io.altphone.instantweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigTest {

    @Test
    fun defaultUrlMatchesExtractedPrimaryUrl() {
        assertEquals("https://netmirror.app", AppConfig.DEFAULT_URL)
    }

    @Test
    fun normalizeUrlHandlesValidAndInvalidInputs() {
        assertEquals("https://netmirror.app", AppConfig.normalizeUrl("https://netmirror.app"))
        assertEquals("https://netmirror.app", AppConfig.normalizeUrl("  netmirror.app  "))
        assertEquals("http://example.com/path", AppConfig.normalizeUrl("http://example.com/path"))
        assertNull(AppConfig.normalizeUrl(""))
        assertNull(AppConfig.normalizeUrl("   "))
        assertNull(AppConfig.normalizeUrl("javascript:alert(1)"))
        assertNull(AppConfig.normalizeUrl("file:///etc/passwd"))
    }

    @Test
    fun shouldOpenExternallyAllowsWebAndRejectsAppSchemes() {
        assertFalse(AppConfig.shouldOpenExternally("https://netmirror.app/watch"))
        assertFalse(AppConfig.shouldOpenExternally("http://localhost:8080"))
        assertFalse(AppConfig.shouldOpenExternally("blob:https://netmirror.app/123"))
        assertTrue(AppConfig.shouldOpenExternally("intent://open#Intent;end"))
        assertTrue(AppConfig.shouldOpenExternally("tg://resolve?domain=test"))
        assertTrue(AppConfig.shouldOpenExternally("mailto:test@example.com"))
    }

    @Test
    fun extractedCheckDomainsAreRecordedWithoutEmptyEntries() {
        assertTrue(AppConfig.EXTRACTED_CHECK_DOMAINS.isNotEmpty())
        assertTrue(AppConfig.EXTRACTED_CHECK_DOMAINS.all { it.startsWith("https://") })
    }
}
