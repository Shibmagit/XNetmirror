package io.altphone.instantweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigTest {

    @Test
    fun defaultUrlAndUserAgentSuffixMatchExtractedValues() {
        assertEquals("https://net89.cc/mobile/home?app=1", AppConfig.DEFAULT_URL)
        assertEquals(" /OS.Gatu v3.0", AppConfig.USER_AGENT_SUFFIX)
        assertEquals("", AppConfig.DEFAULT_HEADERS["X-Requested-With"])
    }

    @Test
    fun buildUserAgentAppendsSuffixOnce() {
        val base = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Mobile Safari/537.36"
        val built = WebViewConfigurator.buildUserAgent(base)
        assertEquals("$base /OS.Gatu v3.0", built)
        assertEquals(built, WebViewConfigurator.buildUserAgent(built))
    }

    @Test
    fun extractTokenHashUrlDecodesCheckPhpJson() {
        val json = """{"token_hash":"aHR0cHM6Ly9uZXQ4OS5jYy9tb2JpbGUvaG9tZT9hcHA9MQ==","var":"1.0"}"""
        assertEquals("https://net89.cc/mobile/home?app=1", AppConfig.extractTokenHashUrl(json))
        assertNull(AppConfig.extractTokenHashUrl("""{"var":"1.0"}"""))
        assertNull(AppConfig.extractTokenHashUrl("""{"token_hash":"!!!"}"""))
    }

    @Test
    fun normalizeUrlHandlesValidAndInvalidInputs() {
        assertEquals("https://net89.cc/mobile/home?app=1", AppConfig.normalizeUrl("https://net89.cc/mobile/home?app=1"))
        assertEquals("https://netmirror.app", AppConfig.normalizeUrl("  netmirror.app  "))
        assertEquals("http://example.com/path", AppConfig.normalizeUrl("http://example.com/path"))
        assertNull(AppConfig.normalizeUrl(""))
        assertNull(AppConfig.normalizeUrl("   "))
        assertNull(AppConfig.normalizeUrl("javascript:alert(1)"))
        assertNull(AppConfig.normalizeUrl("file:///etc/passwd"))
    }

    @Test
    fun shouldOpenExternallyAllowsWebAndRejectsAppSchemes() {
        assertFalse(AppConfig.shouldOpenExternally("https://net89.cc/mobile/home?app=1"))
        assertFalse(AppConfig.shouldOpenExternally("http://localhost:8080"))
        assertFalse(AppConfig.shouldOpenExternally("blob:https://net89.cc/123"))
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
