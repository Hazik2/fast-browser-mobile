package com.fastbrowser.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

const val HOME_SCHEME = "about:home"
const val SETTINGS_SCHEME = "about:settings"
const val DOWNLOADS_SCHEME = "about:downloads"
const val HOME_BASE_URL = "https://fastbrowser.home/"
const val SETTINGS_BASE_URL = "https://fastbrowser.settings/"
const val DOWNLOADS_BASE_URL = "https://fastbrowser.downloads/"

data class Bookmark(
    val title: String,
    val url: String
)

data class SavedTab(
    val title: String,
    val url: String
)

data class DownloadRecord(
    val id: Long,
    val systemId: Long,
    val fileName: String,
    val url: String,
    var status: String,
    var downloadedBytes: Long = 0L,
    var totalBytes: Long = -1L,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("system_id", systemId)
        put("file_name", fileName)
        put("url", url)
        put("status", status)
        put("downloaded_bytes", downloadedBytes)
        put("total_bytes", totalBytes)
        put("created_at", createdAt)
    }

    companion object {
        fun fromJson(obj: JSONObject?): DownloadRecord? {
            if (obj == null) return null
            val id = obj.optLong("id", -1L)
            val fileName = obj.optString("file_name").trim()
            val url = obj.optString("url").trim()
            if (id <= 0L || fileName.isEmpty() || url.isEmpty()) return null
            return DownloadRecord(
                id = id,
                systemId = obj.optLong("system_id", -1L),
                fileName = fileName,
                url = url,
                status = obj.optString("status", "completed"),
                downloadedBytes = obj.optLong("downloaded_bytes", 0L),
                totalBytes = obj.optLong("total_bytes", -1L),
                createdAt = obj.optLong("created_at", System.currentTimeMillis())
            )
        }
    }
}

data class WorkspaceData(
    val id: Long,
    var name: String,
    var color: String,
    val tabs: MutableList<SavedTab> = mutableListOf(),
    var activeTabIndex: Int = 0
)

data class ThemeConfig(
    var bgColor: String = "#09090d",
    var panelColor: String = "#111118",
    var textColor: String = "#e4e4e7",
    var wallpaperMode: String = "gradient",
    var wallpaperUrl: String = "",
    var wallpaperDim: Int = 45,
    var wallpaperBlur: Int = 0,
    var fontFamily: String = "system-ui, -apple-system, sans-serif",
    var fontSize: Int = 14,
    var borderRadius: Int = 12,
    var panelOpacity: Int = 92,
    var clockMode: String = "standard",
    var customCss: String = ""
) {
    fun sanitize() {
        if (!bgColor.matches(Regex("^#[0-9a-fA-F]{6}$"))) bgColor = "#09090d"
        if (!panelColor.matches(Regex("^#[0-9a-fA-F]{6}$"))) panelColor = "#111118"
        if (!textColor.matches(Regex("^#[0-9a-fA-F]{6}$"))) textColor = "#e4e4e7"
        wallpaperDim = wallpaperDim.coerceIn(0, 95)
        wallpaperBlur = wallpaperBlur.coerceIn(0, 24)
        fontSize = fontSize.coerceIn(11, 20)
        borderRadius = borderRadius.coerceIn(0, 24)
        panelOpacity = panelOpacity.coerceIn(20, 100)
        if (fontFamily.isBlank()) fontFamily = "system-ui, -apple-system, sans-serif"
        customCss = customCss.replace("</style", "", ignoreCase = true)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("bg_color", bgColor)
        put("panel_color", panelColor)
        put("text_color", textColor)
        put("wallpaper_mode", wallpaperMode)
        put("wallpaper_url", wallpaperUrl)
        put("wallpaper_dim", wallpaperDim)
        put("wallpaper_blur", wallpaperBlur)
        put("font_family", fontFamily)
        put("font_size", fontSize)
        put("border_radius", borderRadius)
        put("panel_opacity", panelOpacity)
        put("clock_mode", clockMode)
        put("custom_css", customCss)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ThemeConfig {
            if (obj == null) return ThemeConfig()
            return ThemeConfig(
                bgColor = obj.optString("bg_color", "#09090d"),
                panelColor = obj.optString("panel_color", "#111118"),
                textColor = obj.optString("text_color", "#e4e4e7"),
                wallpaperMode = obj.optString("wallpaper_mode", "gradient"),
                wallpaperUrl = obj.optString("wallpaper_url", ""),
                wallpaperDim = obj.optInt("wallpaper_dim", 45),
                wallpaperBlur = obj.optInt("wallpaper_blur", 0),
                fontFamily = obj.optString("font_family", "system-ui, -apple-system, sans-serif"),
                fontSize = obj.optInt("font_size", 14),
                borderRadius = obj.optInt("border_radius", 12),
                panelOpacity = obj.optInt("panel_opacity", 92),
                clockMode = obj.optString("clock_mode", "standard"),
                customCss = obj.optString("custom_css", "")
            ).apply { sanitize() }
        }
    }
}

data class BrowserConfig(
    var accentColor: String = "#06b6d4",
    var searchEngine: String = "brave",
    @Volatile var shieldEnabled: Boolean = true,
    @Volatile var httpsOnly: Boolean = true,
    var secureScreen: Boolean = false,
    val bookmarks: MutableList<Bookmark> = mutableListOf(
        Bookmark("YouTube", "https://m.youtube.com"),
        Bookmark("GitHub", "https://github.com"),
        Bookmark("2IP", "https://2ip.ru"),
        Bookmark("Google", "https://www.google.com")
    ),
    val downloads: MutableList<DownloadRecord> = mutableListOf(),
    val workspaces: MutableList<WorkspaceData> = mutableListOf(),
    var activeWorkspaceId: Long = 1L,
    var theme: ThemeConfig = ThemeConfig()
) {
    fun ensureValidWorkspaces() {
        if (workspaces.isEmpty()) {
            workspaces.add(
                WorkspaceData(
                    id = 1L,
                    name = "Основное",
                    color = accentColor,
                    tabs = mutableListOf(SavedTab("Новая вкладка", HOME_SCHEME)),
                    activeTabIndex = 0
                )
            )
            activeWorkspaceId = 1L
        }
        workspaces.forEach { ws ->
            if (ws.tabs.isEmpty()) {
                ws.tabs.add(SavedTab("Новая вкладка", HOME_SCHEME))
            }
            if (ws.activeTabIndex !in ws.tabs.indices) {
                ws.activeTabIndex = ws.tabs.lastIndex
            }
        }
        if (workspaces.none { it.id == activeWorkspaceId }) {
            activeWorkspaceId = workspaces.first().id
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("accent_color", accentColor)
        put("search_engine", searchEngine)
        put("shield_enabled", shieldEnabled)
        put("https_only", httpsOnly)
        put("secure_screen", secureScreen)
        put("active_workspace_id", activeWorkspaceId)
        put("theme", theme.toJson())

        val bmArr = JSONArray()
        bookmarks.forEach { bm ->
            bmArr.put(JSONObject().put("title", bm.title).put("url", bm.url))
        }
        put("bookmarks", bmArr)

        val dlArr = JSONArray()
        downloads.forEach { dl -> dlArr.put(dl.toJson()) }
        put("downloads", dlArr)

        val wsArr = JSONArray()
        workspaces.forEach { ws ->
            val tArr = JSONArray()
            ws.tabs.forEach { t ->
                tArr.put(JSONObject().put("title", t.title).put("url", t.url))
            }
            wsArr.put(
                JSONObject()
                    .put("id", ws.id)
                    .put("name", ws.name)
                    .put("color", ws.color)
                    .put("active_tab_index", ws.activeTabIndex)
                    .put("tabs", tArr)
            )
        }
        put("workspaces", wsArr)
    }

    companion object {
        fun fromJson(raw: String?): BrowserConfig {
            if (raw.isNullOrBlank()) return BrowserConfig().apply { ensureValidWorkspaces() }
            return runCatching {
                val obj = JSONObject(raw)
                val cfg = BrowserConfig(
                    accentColor = obj.optString("accent_color", "#06b6d4"),
                    searchEngine = obj.optString("search_engine", "brave"),
                    shieldEnabled = obj.optBoolean("shield_enabled", true),
                    httpsOnly = obj.optBoolean("https_only", true),
                    secureScreen = obj.optBoolean("secure_screen", false),
                    activeWorkspaceId = obj.optLong("active_workspace_id", 1L),
                    theme = ThemeConfig.fromJson(obj.optJSONObject("theme"))
                )
                if (!cfg.accentColor.matches(Regex("^#[0-9a-fA-F]{6}$"))) {
                    cfg.accentColor = "#06b6d4"
                }

                obj.optJSONArray("bookmarks")?.let { arr ->
                    cfg.bookmarks.clear()
                    for (i in 0 until arr.length()) {
                        val b = arr.optJSONObject(i) ?: continue
                        val title = b.optString("title").trim()
                        val url = b.optString("url").trim()
                        if (title.isNotEmpty() && url.isNotEmpty()) {
                            cfg.bookmarks.add(Bookmark(title, url))
                        }
                    }
                }

                obj.optJSONArray("downloads")?.let { arr ->
                    cfg.downloads.clear()
                    for (i in 0 until arr.length()) {
                        DownloadRecord.fromJson(arr.optJSONObject(i))?.let { cfg.downloads.add(it) }
                    }
                }

                obj.optJSONArray("workspaces")?.let { arr ->
                    cfg.workspaces.clear()
                    for (i in 0 until arr.length()) {
                        val w = arr.optJSONObject(i) ?: continue
                        val tabsList = mutableListOf<SavedTab>()
                        w.optJSONArray("tabs")?.let { tArr ->
                            for (j in 0 until tArr.length()) {
                                val t = tArr.optJSONObject(j) ?: continue
                                tabsList.add(
                                    SavedTab(
                                        title = t.optString("title", "Новая вкладка"),
                                        url = t.optString("url", HOME_SCHEME)
                                    )
                                )
                            }
                        }
                        cfg.workspaces.add(
                            WorkspaceData(
                                id = w.optLong("id", (i + 1).toLong()),
                                name = w.optString("name", "Основное"),
                                color = w.optString("color", "#06b6d4"),
                                tabs = tabsList,
                                activeTabIndex = w.optInt("active_tab_index", 0)
                            )
                        )
                    }
                }
                cfg.ensureValidWorkspaces()
                cfg
            }.getOrElse { BrowserConfig().apply { ensureValidWorkspaces() } }
        }
    }
}

object BrowserStorage {
    private const val PREFS_NAME = "fb_vault_v2"
    private const val KEY_ENC_CONFIG = "enc_config_aes256"
    private const val WALLPAPER_FILE = "vault_wp.enc"

    fun load(context: Context): BrowserConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enc = prefs.getString(KEY_ENC_CONFIG, null) ?: return BrowserConfig().apply { ensureValidWorkspaces() }
        val decrypted = SecurityCore.decrypt(enc)
        return BrowserConfig.fromJson(decrypted)
    }

    fun save(context: Context, config: BrowserConfig) {
        runCatching {
            val encrypted = SecurityCore.encrypt(config.toJson().toString())
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_ENC_CONFIG, encrypted).apply()
        }
    }

    fun saveWallpaper(context: Context, dataUri: String) {
        runCatching {
            val enc = SecurityCore.encrypt(dataUri)
            File(context.filesDir, WALLPAPER_FILE).writeText(enc)
        }
    }

    fun loadWallpaper(context: Context, config: BrowserConfig): String {
        if (config.theme.wallpaperMode != "file") return ""
        return runCatching {
            val f = File(context.filesDir, WALLPAPER_FILE)
            if (!f.exists()) return ""
            SecurityCore.decrypt(f.readText().trim()).orEmpty()
        }.getOrDefault("")
    }

    fun clearWallpaper(context: Context) {
        runCatching { File(context.filesDir, WALLPAPER_FILE).delete() }
    }
}

object Shield {
    private val blockedDomains = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "google-analytics.com",
        "googletagmanager.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "mc.yandex.ru",
        "an.yandex.ru",
        "connect.facebook.net",
        "taboola.com",
        "outbrain.com",
        "adnxs.com",
        "criteo.com",
        "hotjar.com",
        "mixpanel.com",
        "coinhive.com",
        "coin-hive.com",
        "cryptoloot.pro",
        "minero.cc",
        "appsflyer.com",
        "adjust.com",
        "branch.io",
        "sentry.io",
        "scorecardresearch.com",
        "quantserve.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net"
    )

    private val trackingParams = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "fbclid", "gclid", "yclid", "mc_cid", "mc_eid", "ref_src", "_hsenc", "_hsmi"
    )

    const val ANTI_TRACKER_JS: String = """
        (function() {
          try {
            Object.defineProperty(navigator, 'webdriver', { get: () => false });
            if (navigator.sendBeacon) {
              const orig = navigator.sendBeacon.bind(navigator);
              navigator.sendBeacon = function(u, d) {
                if (typeof u === 'string' && /(analytics|telemetry|doubleclick|mc\.yandex|facebook\.net|sentry)/i.test(u)) return true;
                return orig(u, d);
              };
            }
          } catch (e) {}
        })();
    """

    fun isBlocked(url: String): Boolean {
        val lower = url.lowercase()
        return blockedDomains.any { lower.contains(it) }
    }

    fun isDangerousScheme(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("file://") ||
            lower.startsWith("content://") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("intent://")
    }

    fun sanitizeUrl(url: String): String {
        val qIdx = url.indexOf('?')
        if (qIdx == -1) return url
        val base = url.substring(0, qIdx)
        val rest = url.substring(qIdx + 1)
        val hashIdx = rest.indexOf('#')
        val query = if (hashIdx == -1) rest else rest.substring(0, hashIdx)
        val frag = if (hashIdx == -1) null else rest.substring(hashIdx + 1)

        val kept = query.split('&').filter { pair ->
            val key = pair.substringBefore('=').lowercase()
            key.isNotEmpty() && key !in trackingParams
        }

        val sb = StringBuilder(base)
        if (kept.isNotEmpty()) {
            sb.append('?').append(kept.joinToString("&"))
        }
        if (frag != null) {
            sb.append('#').append(frag)
        }
        return sb.toString()
    }

    fun resolveInput(
        raw: String,
        engine: String,
        shieldEnabled: Boolean,
        httpsOnly: Boolean
    ): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals(HOME_SCHEME, ignoreCase = true)) {
            return HOME_SCHEME
        }
        if (trimmed.equals(SETTINGS_SCHEME, ignoreCase = true)) {
            return SETTINGS_SCHEME
        }
        if (trimmed.equals(DOWNLOADS_SCHEME, ignoreCase = true)) {
            return DOWNLOADS_SCHEME
        }

        var resolved = when {
            trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("http://") -> {
                val isLocal = trimmed.startsWith("http://localhost") ||
                    trimmed.startsWith("http://127.0.0.1") ||
                    trimmed.startsWith("http://192.168.")
                if (httpsOnly && !isLocal) "https://" + trimmed.removePrefix("http://") else trimmed
            }
            !trimmed.any { it.isWhitespace() } &&
                (trimmed.startsWith("localhost") || trimmed.startsWith("127.0.0.1") || trimmed.startsWith("192.168.")) ->
                "http://$trimmed"
            !trimmed.any { it.isWhitespace() } && trimmed.contains('.') ->
                "https://$trimmed"
            else -> {
                val enc = URLEncoder.encode(trimmed, "UTF-8")
                when (engine) {
                    "google" -> "https://www.google.com/search?q=$enc"
                    "yandex" -> "https://ya.ru/search/?text=$enc"
                    "duckduckgo" -> "https://duckduckgo.com/?q=$enc"
                    else -> "https://search.brave.com/search?q=$enc"
                }
            }
        }
        if (shieldEnabled) {
            resolved = sanitizeUrl(resolved)
        }
        return resolved
    }

    fun titleFromUrl(url: String): String {
        if (url == HOME_SCHEME) return "Новая вкладка"
        if (url == SETTINGS_SCHEME) return "Настройки"
        if (url == DOWNLOADS_SCHEME) return "Загрузки"
        return url
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .ifBlank { "Вкладка" }
    }
}