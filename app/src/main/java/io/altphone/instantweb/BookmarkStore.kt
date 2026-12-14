package io.altphone.instantweb

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Persists user bookmarks, the last visited show page ("Continue Watching"),
 * and creates Android Home Screen shortcuts for quick access.
 */
object BookmarkStore {

    private const val KEY_BOOKMARKS = "saved_bookmarks_v1"
    private const val KEY_LAST_URL = "last_watched_url"
    private const val KEY_LAST_TITLE = "last_watched_title"
    private const val MAX_BOOKMARKS = 30

    data class BookmarkEntry(
        val title: String,
        val url: String,
        val savedAt: Long
    )

    fun getBookmarks(prefs: SharedPreferences): List<BookmarkEntry> {
        return parseBookmarks(prefs.getString(KEY_BOOKMARKS, "").orEmpty())
    }

    fun addOrUpdate(prefs: SharedPreferences, title: String, url: String, nowMs: Long = System.currentTimeMillis()) {
        val cleanUrl = AppConfig.normalizeUrl(url) ?: return
        val cleanTitle = title.trim().ifEmpty { cleanUrl }
        val updated = getBookmarks(prefs)
            .filterNot { it.url == cleanUrl }
            .toMutableList()
        updated.add(0, BookmarkEntry(cleanTitle, cleanUrl, nowMs))
        val trimmed = if (updated.size > MAX_BOOKMARKS) updated.take(MAX_BOOKMARKS) else updated
        prefs.edit().putString(KEY_BOOKMARKS, serializeBookmarks(trimmed)).apply()
    }

    fun remove(prefs: SharedPreferences, url: String) {
        val updated = getBookmarks(prefs).filterNot { it.url == url }
        prefs.edit().putString(KEY_BOOKMARKS, serializeBookmarks(updated)).apply()
    }

    fun saveLastVisited(prefs: SharedPreferences, title: String, url: String) {
        val cleanUrl = AppConfig.normalizeUrl(url) ?: return
        if (cleanUrl == AppConfig.DEFAULT_URL || cleanUrl == AppConfig.FALLBACK_HOME_URL) return
        val cleanTitle = title.trim().ifEmpty { cleanUrl }
        prefs.edit()
            .putString(KEY_LAST_URL, cleanUrl)
            .putString(KEY_LAST_TITLE, cleanTitle)
            .apply()
    }

    fun getLastVisited(prefs: SharedPreferences): BookmarkEntry? {
        val url = prefs.getString(KEY_LAST_URL, null)?.let { AppConfig.normalizeUrl(it) } ?: return null
        val title = prefs.getString(KEY_LAST_TITLE, null).orEmpty().ifBlank { url }
        return BookmarkEntry(title, url, 0L)
    }

    fun pinHomeShortcut(context: Context, title: String, url: String): Boolean {
        val cleanUrl = AppConfig.normalizeUrl(url) ?: return false
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val label = title.trim().ifEmpty { "InstantMirror" }.take(32)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(AppConfig.EXTRA_START_URL, cleanUrl)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val shortcut = ShortcutInfoCompat.Builder(context, "bm_${cleanUrl.hashCode()}")
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(launchIntent)
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }

    internal fun serializeBookmarks(entries: List<BookmarkEntry>): String {
        return entries.joinToString("\n") { entry ->
            val encTitle = URLEncoder.encode(entry.title, "UTF-8")
            val encUrl = URLEncoder.encode(entry.url, "UTF-8")
            "$encTitle\t$encUrl\t${entry.savedAt}"
        }
    }

    internal fun parseBookmarks(raw: String): List<BookmarkEntry> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3) return@mapNotNull null
            try {
                val title = URLDecoder.decode(parts[0], "UTF-8")
                val url = URLDecoder.decode(parts[1], "UTF-8")
                val savedAt = parts[2].toLongOrNull() ?: 0L
                if (url.isBlank()) null else BookmarkEntry(title, url, savedAt)
            } catch (_: Exception) {
                null
            }
        }.toList()
    }
}
