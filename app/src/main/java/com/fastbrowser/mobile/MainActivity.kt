package com.fastbrowser.mobile

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Base64
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs

enum class PageKind { WEB, HOME, SETTINGS }

enum class VectorGlyph {
    BACK, FORWARD, HOME, RELOAD, MENU, PLUS, CLOSE,
    STAR_OUTLINE, STAR_FILLED, DESKTOP, FIND, SHIELD, SETTINGS, SHARE, COPY
}

data class TabItem(
    val id: Long,
    val workspaceId: Long,
    var title: String,
    var url: String,
    var kind: PageKind,
    var desktopMode: Boolean = false,
    var webView: WebView? = null
)

class MainActivity : AppCompatActivity() {

    private lateinit var config: BrowserConfig
    private val tabs = mutableListOf<TabItem>()
    private val closedHistory = mutableListOf<SavedTab>()
    private var activeWorkspaceId: Long = 1L
    private var activeTabId: Long = 1L
    private var nextTabId: Long = 1L
    private var blockedCount: Int = 0
    private var settingsSection: String = "appearance"

    private lateinit var rootFrame: FrameLayout
    private lateinit var mainColumn: LinearLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCounter: TextView
    private lateinit var bottomBar: LinearLayout
    private lateinit var urlInput: EditText
    private lateinit var reloadBtn: ImageView
    private lateinit var backBtn: ImageView
    private lateinit var fwdBtn: ImageView
    private lateinit var homeBtn: ImageView
    private lateinit var tabsCountBtn: TextView
    private lateinit var menuBtn: ImageView
    private lateinit var tabsOverlay: FrameLayout
    private lateinit var menuOverlay: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout

    private var customVideoView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val mobileUserAgent: String by lazy { WebSettings.getDefaultUserAgent(this) }
    private val desktopUserAgent =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    private val roleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private val pickWallpaperLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                encodeWallpaperUri(uri)?.let { dataUri ->
                    BrowserStorage.saveWallpaper(this, dataUri)
                    config.theme.wallpaperMode = "file"
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        config = BrowserStorage.load(this)
        activeWorkspaceId = config.activeWorkspaceId

        applyWindowSecurity()
        restoreTabsFromConfig()
        buildUi()
        applyChromeColors()
        ensureTabLoaded(activeTabId)
        updateVisibleTab()
        handleIncomingIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customVideoView != null) {
                    hideCustomVideoView()
                    return
                }
                if (menuOverlay.visibility == View.VISIBLE) {
                    menuOverlay.visibility = View.GONE
                    return
                }
                if (tabsOverlay.visibility == View.VISIBLE) {
                    tabsOverlay.visibility = View.GONE
                    return
                }
                if (findBar.visibility == View.VISIBLE) {
                    closeFindBar()
                    return
                }
                val wv = activeTab()?.webView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                    return
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val url = intent?.dataString ?: return
        if (url.startsWith("http://") || url.startsWith("https://")) {
            openNewTab(url)
        }
    }

    override fun onPause() {
        super.onPause()
        persistSession()
    }

    override fun onDestroy() {
        persistSession()
        tabs.forEach { it.webView?.destroy() }
        super.onDestroy()
    }

    private fun applyWindowSecurity() {
        if (config.secureScreen) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    private fun parseHex(hex: String, fallback: Int): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)

    private fun makePill(bgHex: String, strokeHex: String, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(parseHex(bgHex, Color.parseColor("#14141c")))
            setStroke(dp(1), parseHex(strokeHex, Color.parseColor("#262633")))
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun makeRipplePill(bgHex: String, strokeHex: String, radiusDp: Int): RippleDrawable {
        val base = makePill(bgHex, strokeHex, radiusDp)
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), base, base)
    }

    private fun makeGlyphDrawable(glyph: VectorGlyph, sizeDp: Int, color: Int): BitmapDrawable {
        val px = dp(sizeDp).coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = dpf(2.0f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val u = px / 24f

        when (glyph) {
            VectorGlyph.BACK -> {
                c.drawPath(Path().apply {
                    moveTo(15 * u, 5 * u)
                    lineTo(8 * u, 12 * u)
                    lineTo(15 * u, 19 * u)
                }, p)
            }
            VectorGlyph.FORWARD -> {
                c.drawPath(Path().apply {
                    moveTo(9 * u, 5 * u)
                    lineTo(16 * u, 12 * u)
                    lineTo(9 * u, 19 * u)
                }, p)
            }
            VectorGlyph.HOME -> {
                c.drawPath(Path().apply {
                    moveTo(4 * u, 11 * u)
                    lineTo(12 * u, 4 * u)
                    lineTo(20 * u, 11 * u)
                    moveTo(6 * u, 10 * u)
                    lineTo(6 * u, 20 * u)
                    lineTo(18 * u, 20 * u)
                    lineTo(18 * u, 10 * u)
                }, p)
            }
            VectorGlyph.RELOAD -> {
                c.drawArc(4.5f * u, 4.5f * u, 19.5f * u, 19.5f * u, -45f, 290f, false, p)
                c.drawPath(Path().apply {
                    moveTo(16 * u, 4 * u)
                    lineTo(20 * u, 7 * u)
                    lineTo(16 * u, 9.5f * u)
                }, p)
            }
            VectorGlyph.MENU -> {
                p.style = Paint.Style.FILL
                c.drawCircle(12 * u, 5.5f * u, 1.8f * u, p)
                c.drawCircle(12 * u, 12 * u, 1.8f * u, p)
                c.drawCircle(12 * u, 18.5f * u, 1.8f * u, p)
            }
            VectorGlyph.PLUS -> {
                c.drawLine(12 * u, 5 * u, 12 * u, 19 * u, p)
                c.drawLine(5 * u, 12 * u, 19 * u, 12 * u, p)
            }
            VectorGlyph.CLOSE -> {
                c.drawLine(6 * u, 6 * u, 18 * u, 18 * u, p)
                c.drawLine(18 * u, 6 * u, 6 * u, 18 * u, p)
            }
            VectorGlyph.STAR_OUTLINE, VectorGlyph.STAR_FILLED -> {
                if (glyph == VectorGlyph.STAR_FILLED) p.style = Paint.Style.FILL_AND_STROKE
                c.drawPath(Path().apply {
                    moveTo(12 * u, 3.5f * u)
                    lineTo(14.6f * u, 8.8f * u)
                    lineTo(20.5f * u, 9.6f * u)
                    lineTo(16.2f * u, 13.8f * u)
                    lineTo(17.2f * u, 19.6f * u)
                    lineTo(12 * u, 16.9f * u)
                    lineTo(6.8f * u, 19.6f * u)
                    lineTo(7.8f * u, 13.8f * u)
                    lineTo(3.5f * u, 9.6f * u)
                    lineTo(9.4f * u, 8.8f * u)
                    close()
                }, p)
            }
            VectorGlyph.DESKTOP -> {
                c.drawRoundRect(3.5f * u, 4.5f * u, 20.5f * u, 15.5f * u, 2 * u, 2 * u, p)
                c.drawLine(8.5f * u, 19.5f * u, 15.5f * u, 19.5f * u, p)
                c.drawLine(12 * u, 15.5f * u, 12 * u, 19.5f * u, p)
            }
            VectorGlyph.FIND -> {
                c.drawCircle(10.5f * u, 10.5f * u, 6 * u, p)
                c.drawLine(15 * u, 15 * u, 20 * u, 20 * u, p)
            }
            VectorGlyph.SHIELD -> {
                c.drawPath(Path().apply {
                    moveTo(12 * u, 3.5f * u)
                    lineTo(19 * u, 6.5f * u)
                    lineTo(19 * u, 12 * u)
                    quadTo(19 * u, 17.5f * u, 12 * u, 20.5f * u)
                    quadTo(5 * u, 17.5f * u, 5 * u, 12 * u)
                    lineTo(5 * u, 6.5f * u)
                    close()
                }, p)
            }
            VectorGlyph.SETTINGS -> {
                c.drawCircle(12 * u, 12 * u, 3.2f * u, p)
                c.drawCircle(12 * u, 12 * u, 7.8f * u, p)
            }
            VectorGlyph.SHARE -> {
                c.drawPath(Path().apply {
                    moveTo(12 * u, 4 * u)
                    lineTo(12 * u, 15 * u)
                    moveTo(8 * u, 8 * u)
                    lineTo(12 * u, 4 * u)
                    lineTo(16 * u, 8 * u)
                    moveTo(5 * u, 14 * u)
                    lineTo(5 * u, 19.5f * u)
                    lineTo(19 * u, 19.5f * u)
                    lineTo(19 * u, 14 * u)
                }, p)
            }
            VectorGlyph.COPY -> {
                c.drawRoundRect(8.5f * u, 8.5f * u, 19.5f * u, 19.5f * u, 2 * u, 2 * u, p)
                c.drawPath(Path().apply {
                    moveTo(5.5f * u, 15.5f * u)
                    lineTo(4.5f * u, 15.5f * u)
                    lineTo(4.5f * u, 4.5f * u)
                    lineTo(15.5f * u, 4.5f * u)
                    lineTo(15.5f * u, 5.5f * u)
                }, p)
            }
        }
        return BitmapDrawable(resources, bmp)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(parseHex(config.theme.bgColor, Color.parseColor("#09090d")))
        }

        mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        webContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        mainColumn.addView(webContainer)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.INVISIBLE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
        }
        mainColumn.addView(progressBar)

        findBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setBackgroundColor(Color.parseColor("#161620"))
        }

        findInput = EditText(this).apply {
            hint = "Найти на странице..."
            setHintTextColor(Color.parseColor("#71718a"))
            setTextColor(Color.WHITE)
            textSize = 13f
            isSingleLine = true
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = makePill("#0e0e14", "#2a2a38", 8)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val q = s?.toString().orEmpty()
                    val wv = activeTab()?.webView ?: return
                    if (q.isEmpty()) {
                        wv.clearMatches()
                        findCounter.text = ""
                    } else {
                        wv.findAllAsync(q)
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        findCounter = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#9ca3af"))
            setPadding(dp(8), 0, dp(6), 0)
        }

        val prevMatch = makeMiniTextBtn("↑") { activeTab()?.webView?.findNext(false) }
        val nextMatch = makeMiniTextBtn("↓") { activeTab()?.webView?.findNext(true) }
        val closeFind = makeMiniTextBtn("x") { closeFindBar() }

        findBar.addView(findInput)
        findBar.addView(findCounter)
        findBar.addView(prevMatch)
        findBar.addView(nextMatch)
        findBar.addView(closeFind)
        mainColumn.addView(findBar)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val urlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        urlInput = EditText(this).apply {
            hint = "Поиск или адрес сайта..."
            setHintTextColor(Color.parseColor("#71718a"))
            setTextColor(Color.parseColor("#f4f4f5"))
            textSize = 14f
            isSingleLine = true
            selectAllOnFocus = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    val raw = text.toString()
                    clearFocus()
                    hideKeyboard()
                    navigateActiveTab(raw)
                    true
                } else false
            }
        }

        var downX = 0f
        var downY = 0f
        var swiped = false
        urlInput.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    swiped = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!swiped && !urlInput.hasFocus()) {
                        val dx = ev.rawX - downX
                        val dy = ev.rawY - downY
                        if (abs(dx) > dp(46) && abs(dx) > abs(dy) * 1.4f) {
                            swiped = true
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            switchAdjacentTab(if (dx < 0) 1 else -1)
                        } else if (dy < -dp(42) && abs(dy) > abs(dx) * 1.4f) {
                            swiped = true
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            showTabsOverlay()
                        }
                    }
                }
            }
            swiped
        }

        reloadBtn = makeGlyphButton(VectorGlyph.RELOAD, 42) {
            val tab = activeTab() ?: return@makeGlyphButton
            when (tab.kind) {
                PageKind.HOME -> loadInternalPage(tab, PageKind.HOME)
                PageKind.SETTINGS -> loadInternalPage(tab, PageKind.SETTINGS)
                PageKind.WEB -> tab.webView?.reload()
            }
        }
        (reloadBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)

        urlRow.addView(urlInput)
        urlRow.addView(reloadBtn)
        bottomBar.addView(urlRow)

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }

        backBtn = makeBarGlyph(VectorGlyph.BACK) {
            activeTab()?.webView?.let { if (it.canGoBack()) it.goBack() }
        }
        fwdBtn = makeBarGlyph(VectorGlyph.FORWARD) {
            activeTab()?.webView?.let { if (it.canGoForward()) it.goForward() }
        }
        homeBtn = makeBarGlyph(VectorGlyph.HOME) {
            navigateActiveTab(HOME_SCHEME)
        }
        tabsCountBtn = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                showTabsOverlay()
            }
        }
        menuBtn = makeBarGlyph(VectorGlyph.MENU) {
            showQuickMenuSheet()
        }

        listOf(backBtn, fwdBtn, homeBtn, tabsCountBtn, menuBtn).forEach { navRow.addView(it) }
        bottomBar.addView(navRow)
        mainColumn.addView(bottomBar)
        rootFrame.addView(mainColumn)

        tabsOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#EB09090d"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { visibility = View.GONE }
        }
        rootFrame.addView(tabsOverlay)

        menuOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#99000000"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { visibility = View.GONE }
        }
        rootFrame.addView(menuOverlay)

        fullscreenContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(fullscreenContainer)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setContentView(rootFrame)
    }

    private fun makeMiniTextBtn(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = makeRipplePill("#22222e", "#323244", 8)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(4) }
            setOnClickListener { onClick() }
        }

    private fun makeGlyphButton(glyph: VectorGlyph, boxDp: Int, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(makeGlyphDrawable(glyph, 20, Color.parseColor("#e4e4e7")))
            background = makeRipplePill("#16161f", "#262633", 12)
            layoutParams = LinearLayout.LayoutParams(dp(boxDp), dp(boxDp))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }

    private fun makeBarGlyph(glyph: VectorGlyph, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(makeGlyphDrawable(glyph, 21, Color.parseColor("#d4d4d8")))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }

    private fun applyChromeColors() {
        val bg = parseHex(config.theme.bgColor, Color.parseColor("#09090d"))
        val panel = parseHex(config.theme.panelColor, Color.parseColor("#111118"))
        val accent = parseHex(config.accentColor, Color.parseColor("#06b6d4"))
        val textCol = parseHex(config.theme.textColor, Color.parseColor("#e4e4e7"))

        window.statusBarColor = bg
        window.navigationBarColor = panel
        rootFrame.setBackgroundColor(bg)
        bottomBar.setBackgroundColor(panel)
        urlInput.background = makePill("#14141d", "#2a2a38", config.theme.borderRadius.coerceAtMost(18))
        urlInput.setTextColor(textCol)
        progressBar.progressDrawable?.setTint(accent)

        reloadBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.RELOAD, 19, textCol))
        homeBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.HOME, 21, textCol))
        menuBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.MENU, 21, textCol))
        updateNavButtonsState()
        updateTabCounterBadge()
    }

    private fun updateNavButtonsState() {
        val wv = activeTab()?.webView
        val activeCol = parseHex(config.theme.textColor, Color.parseColor("#e4e4e7"))
        val dimCol = Color.parseColor("#4a4a5e")
        val canBack = wv?.canGoBack() == true
        val canFwd = wv?.canGoForward() == true
        backBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.BACK, 21, if (canBack) activeCol else dimCol))
        fwdBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.FORWARD, 21, if (canFwd) activeCol else dimCol))
    }

    private fun updateTabCounterBadge() {
        val count = tabs.count { it.workspaceId == activeWorkspaceId }
        val wsColor = config.workspaces.find { it.id == activeWorkspaceId }?.color ?: config.accentColor
        tabsCountBtn.text = count.toString()
        tabsCountBtn.setTextColor(parseHex(wsColor, Color.parseColor("#06b6d4")))
        tabsCountBtn.background = makePill("#16161f", wsColor, 8)
    }

    private fun restoreTabsFromConfig() {
        tabs.clear()
        nextTabId = 1L
        activeTabId = 1L
        for (ws in config.workspaces) {
            ws.tabs.forEachIndexed { idx, saved ->
                val id = nextTabId++
                val trimmed = saved.url.trim()
                val (kind, url) = when {
                    trimmed.isEmpty() || trimmed == HOME_SCHEME -> PageKind.HOME to HOME_SCHEME
                    trimmed == SETTINGS_SCHEME -> PageKind.SETTINGS to SETTINGS_SCHEME
                    else -> PageKind.WEB to trimmed
                }
                val title = saved.title.ifBlank { Shield.titleFromUrl(url) }
                if (ws.id == activeWorkspaceId && idx == ws.activeTabIndex) {
                    activeTabId = id
                }
                tabs.add(TabItem(id, ws.id, title, url, kind))
            }
        }
    }

    private fun activeTab(): TabItem? = tabs.find { it.id == activeTabId }

    private fun switchAdjacentTab(delta: Int) {
        val wsTabs = tabs.filter { it.workspaceId == activeWorkspaceId }
        if (wsTabs.size <= 1) return
        val curIdx = wsTabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
        val nextIdx = (curIdx + delta + wsTabs.size) % wsTabs.size
        activeTabId = wsTabs[nextIdx].id
        ensureTabLoaded(activeTabId)
        persistSession()
        updateVisibleTab()
    }

    private fun closeFindBar() {
        findBar.visibility = View.GONE
        findInput.setText("")
        hideKeyboard()
        activeTab()?.webView?.clearMatches()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebViewForTab(tabId: Long): WebView {
        val wv = WebView(this)
        wv.setBackgroundColor(parseHex(config.theme.bgColor, Color.parseColor("#09090d")))
        wv.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        with(wv.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = mobileUserAgent
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
        }

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(wv, !config.shieldEnabled)

        wv.setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
            if (isDoneCounting) {
                findCounter.text = if (numberOfMatches > 0) "${activeMatchOrdinal + 1}/$numberOfMatches" else "0/0"
            }
        }

        wv.addJavascriptInterface(JsBridge(tabId, wv), "AndroidBridge")

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                if (config.shieldEnabled && Shield.isBlocked(url)) {
                    blockedCount++
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (Shield.isDangerousScheme(url)) return true

                if (url == HOME_SCHEME || url == SETTINGS_SCHEME) {
                    navigateTab(tabId, url)
                    return true
                }
                if (url.startsWith(HOME_BASE_URL) || url.startsWith(SETTINGS_BASE_URL)) {
                    return false
                }
                if (url.startsWith("http://")) {
                    val isLocal = url.startsWith("http://localhost") ||
                        url.startsWith("http://127.0.0.1") ||
                        url.startsWith("http://192.168.")
                    if (config.httpsOnly && !isLocal) {
                        view?.loadUrl("https://" + url.removePrefix("http://"))
                        return true
                    }
                }
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    return true
                }
                if (config.shieldEnabled && Shield.isBlocked(url)) {
                    blockedCount++
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (url == null || url.startsWith(HOME_BASE_URL) || url.startsWith(SETTINGS_BASE_URL) || url.startsWith("about:")) {
                    return
                }
                val tab = tabs.find { it.id == tabId } ?: return
                tab.kind = PageKind.WEB
                tab.url = url
                if (tab.title == "Новая вкладка") tab.title = Shield.titleFromUrl(url)
                if (config.shieldEnabled) {
                    view?.evaluateJavascript(Shield.ANTI_TRACKER_JS, null)
                }
                if (tab.id == activeTabId) {
                    syncAddressBar()
                    updateNavButtonsState()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url == null || url.startsWith(HOME_BASE_URL) || url.startsWith(SETTINGS_BASE_URL) || url.startsWith("about:")) {
                    return
                }
                val tab = tabs.find { it.id == tabId } ?: return
                tab.kind = PageKind.WEB
                tab.url = url
                val pageTitle = view?.title?.trim().orEmpty()
                if (pageTitle.isNotEmpty()) tab.title = pageTitle
                persistSession()
                if (tab.id == activeTabId) {
                    syncAddressBar()
                    updateNavButtonsState()
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                val clean = title?.trim().orEmpty()
                val tab = tabs.find { it.id == tabId } ?: return
                if (tab.kind == PageKind.WEB && clean.isNotEmpty()) {
                    tab.title = clean
                }
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (tabId != activeTabId) return
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.INVISIBLE
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (!isUserGesture) return false
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val newTab = openNewTab(null, loadImmediately = false)
                val newWv = newTab.webView ?: return false
                transport.webView = newWv
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                hideCustomVideoView()
                customVideoView = view
                customViewCallback = callback
                fullscreenContainer.addView(view)
                fullscreenContainer.visibility = View.VISIBLE
            }

            override fun onHideCustomView() {
                hideCustomVideoView()
            }
        }

        webContainer.addView(wv)
        return wv
    }

    private fun hideCustomVideoView() {
        customVideoView?.let { fullscreenContainer.removeView(it) }
        customVideoView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        fullscreenContainer.visibility = View.GONE
    }

    private fun loadInternalPage(tab: TabItem, kind: PageKind) {
        val wp = BrowserStorage.loadWallpaper(this, config)
        val fp = SecurityCore.getSigningCertSha256(this).ifEmpty { "LOCAL" }
        val (baseUrl, html) = when (kind) {
            PageKind.SETTINGS -> SETTINGS_BASE_URL to PagesHtml.renderSettingsHtml(config, wp, settingsSection, fp)
            else -> HOME_BASE_URL to PagesHtml.renderHomeHtml(config, wp, blockedCount)
        }
        tab.kind = kind
        tab.url = if (kind == PageKind.SETTINGS) SETTINGS_SCHEME else HOME_SCHEME
        tab.title = if (kind == PageKind.SETTINGS) "Настройки" else "Новая вкладка"
        tab.webView?.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", baseUrl)
        if (tab.id == activeTabId) {
            syncAddressBar()
            updateNavButtonsState()
        }
    }

    private fun ensureTabLoaded(tabId: Long) {
        val tab = tabs.find { it.id == tabId } ?: return
        if (tab.webView != null) return
        val wv = createWebViewForTab(tab.id)
        tab.webView = wv
        when (tab.kind) {
            PageKind.HOME -> loadInternalPage(tab, PageKind.HOME)
            PageKind.SETTINGS -> loadInternalPage(tab, PageKind.SETTINGS)
            PageKind.WEB -> wv.loadUrl(tab.url)
        }
    }

    private fun updateVisibleTab() {
        tabs.forEach { tab ->
            val wv = tab.webView ?: return@forEach
            if (tab.workspaceId == activeWorkspaceId && tab.id == activeTabId) {
                wv.visibility = View.VISIBLE
                wv.onResume()
            } else {
                wv.visibility = View.GONE
                wv.onPause()
            }
        }
        syncAddressBar()
        updateNavButtonsState()
        updateTabCounterBadge()
    }

    private fun syncAddressBar() {
        val tab = activeTab() ?: return
        if (!urlInput.hasFocus()) {
            urlInput.setText(if (tab.kind == PageKind.HOME) "" else tab.url)
        }
    }

    private fun openNewTab(rawUrl: String?, loadImmediately: Boolean = true): TabItem {
        val id = nextTabId++
        val resolved = rawUrl?.let {
            Shield.resolveInput(it, config.searchEngine, config.shieldEnabled, config.httpsOnly)
        } ?: if (loadImmediately) HOME_SCHEME else ""
        val kind = when {
            !loadImmediately -> PageKind.WEB
            resolved == HOME_SCHEME -> PageKind.HOME
            resolved == SETTINGS_SCHEME -> PageKind.SETTINGS
            else -> PageKind.WEB
        }
        val tab = TabItem(
            id = id,
            workspaceId = activeWorkspaceId,
            title = if (resolved.isEmpty()) "Загрузка..." else Shield.titleFromUrl(resolved),
            url = resolved.ifEmpty { HOME_SCHEME },
            kind = kind
        )
        tab.webView = createWebViewForTab(id)
        if (loadImmediately) {
            when (kind) {
                PageKind.HOME -> loadInternalPage(tab, PageKind.HOME)
                PageKind.SETTINGS -> loadInternalPage(tab, PageKind.SETTINGS)
                PageKind.WEB -> tab.webView?.loadUrl(resolved)
            }
        }
        tabs.add(tab)
        activeTabId = id
        persistSession()
        updateVisibleTab()
        return tab
    }

    private fun closeTabById(targetId: Long) {
        val wsTabs = tabs.filter { it.workspaceId == activeWorkspaceId }
        if (wsTabs.size <= 1) {
            val only = wsTabs.firstOrNull() ?: return
            if (only.kind == PageKind.WEB) closedHistory.add(SavedTab(only.title, only.url))
            loadInternalPage(only, PageKind.HOME)
            persistSession()
            updateVisibleTab()
            return
        }

        val idx = tabs.indexOfFirst { it.id == targetId }
        if (idx == -1) return
        val removed = tabs.removeAt(idx)
        if (removed.kind == PageKind.WEB) closedHistory.add(SavedTab(removed.title, removed.url))
        removed.webView?.let {
            webContainer.removeView(it)
            it.destroy()
        }

        if (activeTabId == targetId) {
            val remaining = tabs.filter { it.workspaceId == activeWorkspaceId }
            activeTabId = remaining.last().id
            ensureTabLoaded(activeTabId)
        }
        persistSession()
        updateVisibleTab()
    }

    private fun navigateActiveTab(raw: String) {
        navigateTab(activeTabId, raw)
    }

    private fun navigateTab(tabId: Long, raw: String) {
        val tab = tabs.find { it.id == tabId } ?: return
        val target = Shield.resolveInput(raw, config.searchEngine, config.shieldEnabled, config.httpsOnly)
        when (target) {
            HOME_SCHEME -> loadInternalPage(tab, PageKind.HOME)
            SETTINGS_SCHEME -> loadInternalPage(tab, PageKind.SETTINGS)
            else -> {
                tab.kind = PageKind.WEB
                tab.url = target
                tab.title = Shield.titleFromUrl(target)
                tab.webView?.loadUrl(target)
            }
        }
        persistSession()
        if (tabId == activeTabId) {
            syncAddressBar()
            updateNavButtonsState()
        }
    }

    private fun openOrFocusSettings(section: String) {
        settingsSection = section
        val existing = tabs.find { it.workspaceId == activeWorkspaceId && it.kind == PageKind.SETTINGS }
        if (existing != null) {
            activeTabId = existing.id
            ensureTabLoaded(existing.id)
            loadInternalPage(existing, PageKind.SETTINGS)
            persistSession()
            updateVisibleTab()
        } else {
            openNewTab(SETTINGS_SCHEME)
        }
    }

    private fun rerenderInternalTabs() {
        tabs.forEach { tab ->
            if (tab.webView != null && (tab.kind == PageKind.HOME || tab.kind == PageKind.SETTINGS)) {
                loadInternalPage(tab, tab.kind)
            }
        }
    }

    private fun persistSession() {
        config.activeWorkspaceId = activeWorkspaceId
        config.workspaces.forEach { ws ->
            val wsTabs = tabs.filter { it.workspaceId == ws.id }
            if (wsTabs.isNotEmpty()) {
                ws.tabs.clear()
                wsTabs.forEach { ws.tabs.add(SavedTab(it.title, it.url)) }
                if (ws.id == activeWorkspaceId) {
                    val pos = wsTabs.indexOfFirst { it.id == activeTabId }
                    if (pos >= 0) ws.activeTabIndex = pos
                }
                ws.activeTabIndex = ws.activeTabIndex.coerceIn(0, ws.tabs.lastIndex)
            }
        }
        BrowserStorage.save(this, config)
    }

    private fun showQuickMenuSheet() {
        menuOverlay.removeAllViews()
        val tab = activeTab() ?: return
        val accentHex = config.accentColor
        val isBookmarked = tab.kind == PageKind.WEB && config.bookmarks.any { it.url == tab.url }

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(16))
            background = makePill(config.theme.panelColor, "#2c2c3c", 18)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply { setMargins(dp(10), 0, dp(10), dp(10)) }
            setOnClickListener { }
        }

        if (tab.kind == PageKind.WEB) {
            val urlCard = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(8), dp(8))
                background = makePill("#181822", "#282838", 12)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }

            val urlMeta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tTv = TextView(this).apply {
                text = tab.title
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val uTv = TextView(this).apply {
                text = tab.url
                textSize = 11f
                setTextColor(Color.parseColor("#8e8ea0"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            urlMeta.addView(tTv)
            urlMeta.addView(uTv)

            val copyBtn = makeGlyphButton(VectorGlyph.COPY, 36) {
                val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("URL", tab.url))
                Toast.makeText(this, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
                menuOverlay.visibility = View.GONE
            }
            val shareBtn = makeGlyphButton(VectorGlyph.SHARE, 36) {
                menuOverlay.visibility = View.GONE
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, tab.title)
                    putExtra(Intent.EXTRA_TEXT, tab.url)
                }
                startActivity(Intent.createChooser(intent, "Поделиться"))
            }
            (shareBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)

            urlCard.addView(urlMeta)
            urlCard.addView(copyBtn)
            urlCard.addView(shareBtn)
            sheet.addView(urlCard)
        }

        data class MenuTile(
            val glyph: VectorGlyph,
            val title: String,
            val active: Boolean,
            val onClick: () -> Unit
        )

        val tiles = listOf(
            MenuTile(
                if (isBookmarked) VectorGlyph.STAR_FILLED else VectorGlyph.STAR_OUTLINE,
                if (isBookmarked) "В закладках" else "В закладки",
                isBookmarked
            ) {
                menuOverlay.visibility = View.GONE
                if (tab.kind == PageKind.WEB) {
                    if (isBookmarked) {
                        config.bookmarks.removeAll { it.url == tab.url }
                        Toast.makeText(this, "Удалено из закладок", Toast.LENGTH_SHORT).show()
                    } else {
                        config.bookmarks.add(Bookmark(tab.title.take(24), tab.url))
                        Toast.makeText(this, "Добавлено в закладки", Toast.LENGTH_SHORT).show()
                    }
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            },
            MenuTile(
                VectorGlyph.DESKTOP,
                if (tab.desktopMode) "ПК-версия: ВКЛ" else "Версия для ПК",
                tab.desktopMode
            ) {
                menuOverlay.visibility = View.GONE
                if (tab.kind == PageKind.WEB) {
                    tab.desktopMode = !tab.desktopMode
                    tab.webView?.settings?.userAgentString =
                        if (tab.desktopMode) desktopUserAgent else mobileUserAgent
                    tab.webView?.reload()
                }
            },
            MenuTile(VectorGlyph.FIND, "Поиск на стр.", false) {
                menuOverlay.visibility = View.GONE
                findBar.visibility = View.VISIBLE
                findInput.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT)
            },
            MenuTile(
                VectorGlyph.SHIELD,
                if (config.shieldEnabled) "Shield: $blockedCount" else "Shield: OFF",
                config.shieldEnabled
            ) {
                config.shieldEnabled = !config.shieldEnabled
                tabs.forEach { t ->
                    t.webView?.let { CookieManager.getInstance().setAcceptThirdPartyCookies(it, !config.shieldEnabled) }
                }
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
                showQuickMenuSheet()
            },
            MenuTile(VectorGlyph.PLUS, "Новая вкладка", false) {
                menuOverlay.visibility = View.GONE
                openNewTab(HOME_SCHEME)
            },
            MenuTile(VectorGlyph.SETTINGS, "Настройки", false) {
                menuOverlay.visibility = View.GONE
                openOrFocusSettings("appearance")
            }
        )

        tiles.chunked(3).forEachIndexed { rowIdx, rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (rowIdx > 0) topMargin = dp(8) }
            }
            rowItems.forEachIndexed { colIdx, item ->
                val tileView = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(12), dp(6), dp(12))
                    background = makeRipplePill(
                        if (item.active) "#1e1e2d" else "#16161f",
                        if (item.active) accentHex else "#262634",
                        12
                    )
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx > 0) marginStart = dp(8)
                    }
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        item.onClick()
                    }
                }
                val iconCol = if (item.active) parseHex(accentHex, Color.CYAN) else Color.parseColor("#e4e4e7")
                val iv = ImageView(this).apply {
                    setImageDrawable(makeGlyphDrawable(item.glyph, 22, iconCol))
                }
                val tv = TextView(this).apply {
                    text = item.title
                    textSize = 11f
                    typeface = if (item.active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (item.active) Color.WHITE else Color.parseColor("#cbd5e1"))
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, 0)
                }
                tileView.addView(iv)
                tileView.addView(tv)
                row.addView(tileView)
            }
            sheet.addView(row)
        }

        menuOverlay.addView(sheet)
        menuOverlay.visibility = View.VISIBLE
    }

    private fun showTabsOverlay() {
        tabsOverlay.removeAllViews()
        val accentHex = config.accentColor

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { setMargins(dp(8), dp(16), dp(8), dp(8)) }
            background = makePill(config.theme.panelColor, "#2a2a38", 18)
            setOnClickListener { }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, dp(10))
        }
        val titleTv = TextView(this).apply {
            text = "Вкладки"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeOverlayBtn = makeGlyphButton(VectorGlyph.CLOSE, 36) { tabsOverlay.visibility = View.GONE }
        header.addView(titleTv)
        header.addView(closeOverlayBtn)
        sheet.addView(header)

        val wsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(12))
        }
        val wsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        config.workspaces.forEach { ws ->
            val isActive = ws.id == activeWorkspaceId
            val chip = TextView(this).apply {
                text = ws.name
                textSize = 12f
                typeface = if (isActive) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (isActive) Color.WHITE else Color.parseColor("#9ca3af"))
                setPadding(dp(13), dp(7), dp(13), dp(7))
                background = makeRipplePill(
                    if (isActive) "#222232" else "#15151e",
                    if (isActive) ws.color else "#2a2a38",
                    18
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    if (!isActive) {
                        switchWorkspace(ws.id)
                        showTabsOverlay()
                    }
                }
                setOnLongClickListener {
                    showWorkspaceOptionsDialog(ws)
                    true
                }
            }
            wsRow.addView(chip)
        }

        val addWsChip = TextView(this).apply {
            text = "+ Пространство"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(parseHex(accentHex, Color.parseColor("#06b6d4")))
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = makeRipplePill("#15151e", "#2a2a38", 18)
            setOnClickListener { showCreateWorkspaceDialog() }
        }
        wsRow.addView(addWsChip)
        wsScroll.addView(wsRow)
        sheet.addView(wsScroll)

        val gridScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val gridCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val wsTabs = tabs.filter { it.workspaceId == activeWorkspaceId }
        val cardBadges = listOf("#06b6d4", "#6366f1", "#a855f7", "#10b981", "#f59e0b", "#ec4899")

        wsTabs.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            pair.forEachIndexed { idxInRow, tab ->
                val isAct = tab.id == activeTabId
                val badgeHex = if (isAct) accentHex else cardBadges[(tab.id % cardBadges.size).toInt()]
                val badgeCol = parseHex(badgeHex, Color.CYAN)

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(11), dp(10), dp(10), dp(12))
                    background = makeRipplePill(
                        if (isAct) "#1c1c2a" else "#14141d",
                        if (isAct) accentHex else "#262635",
                        14
                    )
                    layoutParams = LinearLayout.LayoutParams(0, dp(122), 1f).apply {
                        if (idxInRow == 1) marginStart = dp(10)
                    }
                    setOnClickListener {
                        activeTabId = tab.id
                        ensureTabLoaded(tab.id)
                        persistSession()
                        updateVisibleTab()
                        tabsOverlay.visibility = View.GONE
                    }
                }

                val cardTop = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val mono = TextView(this).apply {
                    text = (tab.title.firstOrNull() ?: 'F').uppercaseChar().toString()
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(badgeCol)
                    background = GradientDrawable().apply {
                        setColor(Color.argb(45, Color.red(badgeCol), Color.green(badgeCol), Color.blue(badgeCol)))
                        setStroke(dp(1), Color.argb(120, Color.red(badgeCol), Color.green(badgeCol), Color.blue(badgeCol)))
                        cornerRadius = dp(10).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                }

                val spacer = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                }

                val closeTabBtn = makeGlyphButton(VectorGlyph.CLOSE, 30) {
                    closeTabById(tab.id)
                    showTabsOverlay()
                }

                cardTop.addView(mono)
                cardTop.addView(spacer)
                cardTop.addView(closeTabBtn)
                card.addView(cardTop)

                val tTv = TextView(this).apply {
                    text = tab.title
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(10), 0, dp(2))
                }
                val uTv = TextView(this).apply {
                    text = tab.url.removePrefix("https://").removePrefix("http://")
                    textSize = 10f
                    setTextColor(Color.parseColor("#8e8ea0"))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                card.addView(tTv)
                card.addView(uTv)
                row.addView(card)
            }

            if (pair.size == 1) {
                val emptySlot = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(10) }
                }
                row.addView(emptySlot)
            }
            gridCol.addView(row)
        }
        gridScroll.addView(gridCol)
        sheet.addView(gridScroll)

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        if (closedHistory.isNotEmpty()) {
            val reopenBtn = TextView(this).apply {
                text = "Вернуть"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#e4e4e7"))
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = makeRipplePill("#181822", "#2e2e3e", 12)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
                setOnClickListener {
                    val last = closedHistory.removeAt(closedHistory.lastIndex)
                    openNewTab(last.url)
                    tabsOverlay.visibility = View.GONE
                }
            }
            footer.addView(reopenBtn)
        }

        val newTabBtn = TextView(this).apply {
            text = "+ Новая вкладка"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#09090d"))
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = makeRipplePill(accentHex, accentHex, 12)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                openNewTab(HOME_SCHEME)
                tabsOverlay.visibility = View.GONE
            }
        }
        footer.addView(newTabBtn)

        sheet.addView(footer)
        tabsOverlay.addView(sheet)
        tabsOverlay.visibility = View.VISIBLE
    }

    private fun switchWorkspace(wsId: Long) {
        persistSession()
        activeWorkspaceId = wsId
        val ws = config.workspaces.find { it.id == wsId }
        val wsTabs = tabs.filter { it.workspaceId == wsId }
        val idx = (ws?.activeTabIndex ?: 0).coerceIn(0, (wsTabs.size - 1).coerceAtLeast(0))
        if (wsTabs.isNotEmpty()) {
            activeTabId = wsTabs[idx].id
            ensureTabLoaded(activeTabId)
        } else {
            openNewTab(HOME_SCHEME)
        }
        persistSession()
        updateVisibleTab()
    }

    private fun showCreateWorkspaceDialog() {
        val input = EditText(this).apply { hint = "Название (например, Учёба)" }
        val colors = listOf("#06b6d4", "#6366f1", "#a855f7", "#ef4444", "#10b981", "#f59e0b")
        AlertDialog.Builder(this)
            .setTitle("Новое пространство")
            .setView(input)
            .setPositiveButton("Создать") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    persistSession()
                    val newId = (config.workspaces.maxOfOrNull { it.id } ?: 0L) + 1L
                    val color = colors[config.workspaces.size % colors.size]
                    config.workspaces.add(
                        WorkspaceData(
                            id = newId,
                            name = name,
                            color = color,
                            tabs = mutableListOf(SavedTab("Новая вкладка", HOME_SCHEME))
                        )
                    )
                    activeWorkspaceId = newId
                    openNewTab(HOME_SCHEME)
                    tabsOverlay.visibility = View.GONE
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showWorkspaceOptionsDialog(ws: WorkspaceData) {
        val items = if (config.workspaces.size > 1) {
            arrayOf("Переименовать", "Удалить пространство")
        } else {
            arrayOf("Переименовать")
        }
        AlertDialog.Builder(this)
            .setTitle(ws.name)
            .setItems(items) { _, which ->
                if (which == 0) {
                    val input = EditText(this).apply { setText(ws.name) }
                    AlertDialog.Builder(this)
                        .setTitle("Новое название")
                        .setView(input)
                        .setPositiveButton("OK") { _, _ ->
                            val clean = input.text.toString().trim()
                            if (clean.isNotEmpty()) {
                                ws.name = clean
                                persistSession()
                                showTabsOverlay()
                            }
                        }
                        .setNegativeButton("Отмена", null)
                        .show()
                } else if (which == 1 && config.workspaces.size > 1) {
                    config.workspaces.removeAll { it.id == ws.id }
                    val toRemove = tabs.filter { it.workspaceId == ws.id }
                    toRemove.forEach { t ->
                        t.webView?.let { webContainer.removeView(it); it.destroy() }
                    }
                    tabs.removeAll { it.workspaceId == ws.id }
                    if (activeWorkspaceId == ws.id) {
                        switchWorkspace(config.workspaces.first().id)
                    } else {
                        persistSession()
                    }
                    showTabsOverlay()
                }
            }
            .show()
    }

    private fun promptDefaultBrowser() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                return
            }
        }
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }
    }

    private fun encodeWallpaperUri(uri: Uri): String? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (opts.outWidth / sample > 1440 || opts.outHeight / sample > 1440) {
            sample *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decOpts)
        } ?: return null

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        bmp.recycle()
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        "data:image/jpeg;base64,$b64"
    }.getOrNull()

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(urlInput.windowToken, 0)
    }

    private inner class JsBridge(
        private val tabId: Long,
        private val webView: WebView
    ) {
        @JavascriptInterface
        fun postMessage(rawJson: String) {
            runOnUiThread {
                val cur = webView.url.orEmpty()
                if (!cur.startsWith(HOME_BASE_URL) && !cur.startsWith(SETTINGS_BASE_URL)) {
                    return@runOnUiThread
                }
                handleJsCommand(tabId, rawJson)
            }
        }
    }

    private fun handleJsCommand(tabId: Long, rawJson: String) {
        val tab = tabs.find { it.id == tabId } ?: return
        if (tab.kind == PageKind.WEB) return
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        when (obj.optString("action")) {
            "navigate" -> navigateTab(tabId, obj.optString("url"))
            "open_settings" -> openOrFocusSettings(obj.optString("section", "appearance"))
            "set_default_browser" -> promptDefaultBrowser()
            "set_engine" -> {
                config.searchEngine = obj.optString("engine", "brave")
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
            "add_bookmark" -> {
                val title = obj.optString("title").trim()
                val url = Shield.resolveInput(obj.optString("url"), config.searchEngine, false, config.httpsOnly)
                if (title.isNotEmpty() && url != HOME_SCHEME) {
                    config.bookmarks.add(Bookmark(title, url))
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            }
            "remove_bookmark" -> {
                val idx = obj.optInt("index", -1)
                if (idx in config.bookmarks.indices) {
                    config.bookmarks.removeAt(idx)
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            }
            "save_theme" -> {
                val accent = obj.optString("accent_color")
                if (accent.matches(Regex("^#[0-9a-fA-F]{6}$"))) {
                    config.accentColor = accent
                }
                config.theme = ThemeConfig.fromJson(obj.optJSONObject("theme"))
                BrowserStorage.save(this, config)
                applyChromeColors()
                rerenderInternalTabs()
            }
            "reset_theme" -> {
                config.accentColor = "#06b6d4"
                config.theme = ThemeConfig()
                BrowserStorage.clearWallpaper(this)
                BrowserStorage.save(this, config)
                applyChromeColors()
                rerenderInternalTabs()
            }
            "pick_wallpaper" -> pickWallpaperLauncher.launch("image/*")
            "toggle_shield" -> {
                config.shieldEnabled = !config.shieldEnabled
                tabs.forEach { t ->
                    t.webView?.let { CookieManager.getInstance().setAcceptThirdPartyCookies(it, !config.shieldEnabled) }
                }
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
            "toggle_https_only" -> {
                config.httpsOnly = !config.httpsOnly
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
            "toggle_secure_screen" -> {
                config.secureScreen = !config.secureScreen
                applyWindowSecurity()
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
        }
    }
}package com.fastbrowser.mobile

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Base64
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs

enum class PageKind { WEB, HOME, SETTINGS }

enum class VectorGlyph {
    BACK, FORWARD, HOME, RELOAD, MENU, PLUS, CLOSE,
    STAR_OUTLINE, STAR_FILLED, DESKTOP, FIND, SHIELD, SETTINGS, SHARE, COPY
}

data class TabItem(
    val id: Long,
    val workspaceId: Long,
    var title: String,
    var url: String,
    var kind: PageKind,
    var desktopMode: Boolean = false,
    var webView: WebView? = null
)

class MainActivity : AppCompatActivity() {

    private lateinit var config: BrowserConfig
    private val tabs = mutableListOf<TabItem>()
    private val closedHistory = mutableListOf<SavedTab>()
    private var activeWorkspaceId: Long = 1L
    private var activeTabId: Long = 1L
    private var nextTabId: Long = 1L
    private var blockedCount: Int = 0
    private var settingsSection: String = "appearance"

    private lateinit var rootFrame: FrameLayout
    private lateinit var mainColumn: LinearLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCounter: TextView
    private lateinit var bottomBar: LinearLayout
    private lateinit var urlInput: EditText
    private lateinit var reloadBtn: ImageView
    private lateinit var backBtn: ImageView
    private lateinit var fwdBtn: ImageView
    private lateinit var homeBtn: ImageView
    private lateinit var tabsCountBtn: TextView
    private lateinit var menuBtn: ImageView
    private lateinit var tabsOverlay: FrameLayout
    private lateinit var menuOverlay: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout

    private var customVideoView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val mobileUserAgent: String by lazy { WebSettings.getDefaultUserAgent(this) }
    private val desktopUserAgent =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    private val roleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private val pickWallpaperLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                encodeWallpaperUri(uri)?.let { dataUri ->
                    BrowserStorage.saveWallpaper(this, dataUri)
                    config.theme.wallpaperMode = "file"
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        config = BrowserStorage.load(this)
        activeWorkspaceId = config.activeWorkspaceId

        applyWindowSecurity()
        restoreTabsFromConfig()
        buildUi()
        applyChromeColors()
        ensureTabLoaded(activeTabId)
        updateVisibleTab()
        handleIncomingIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customVideoView != null) {
                    hideCustomVideoView()
                    return
                }
                if (menuOverlay.visibility == View.VISIBLE) {
                    menuOverlay.visibility = View.GONE
                    return
                }
                if (tabsOverlay.visibility == View.VISIBLE) {
                    tabsOverlay.visibility = View.GONE
                    return
                }
                if (findBar.visibility == View.VISIBLE) {
                    closeFindBar()
                    return
                }
                val wv = activeTab()?.webView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                    return
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val url = intent?.dataString ?: return
        if (url.startsWith("http://") || url.startsWith("https://")) {
            openNewTab(url)
        }
    }

    override fun onPause() {
        super.onPause()
        persistSession()
    }

    override fun onDestroy() {
        persistSession()
        tabs.forEach { it.webView?.destroy() }
        super.onDestroy()
    }

    private fun applyWindowSecurity() {
        if (config.secureScreen) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    private fun parseHex(hex: String, fallback: Int): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)

    private fun makePill(bgHex: String, strokeHex: String, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(parseHex(bgHex, Color.parseColor("#14141c")))
            setStroke(dp(1), parseHex(strokeHex, Color.parseColor("#262633")))
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun makeRipplePill(bgHex: String, strokeHex: String, radiusDp: Int): RippleDrawable {
        val base = makePill(bgHex, strokeHex, radiusDp)
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), base, base)
    }

    private fun makeGlyphDrawable(glyph: VectorGlyph, sizeDp: Int, color: Int): BitmapDrawable {
        val px = dp(sizeDp).coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = dpf(2.0f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val u = px / 24f

        when (glyph) {
            VectorGlyph.BACK -> {
                c.drawPath(Path().apply {
                    moveTo(15 * u, 5 * u)
                    lineTo(8 * u, 12 * u)
                    lineTo(15 * u, 19 * u)
                }, p)
            }
            VectorGlyph.FORWARD -> {
                c.drawPath(Path().apply {
                    moveTo(9 * u, 5 * u)
                    lineTo(16 * u, 12 * u)
                    lineTo(9 * u, 19 * u)
                }, p)
            }
            VectorGlyph.HOME -> {
                c.drawPath(Path().apply {
                    moveTo(4 * u, 11 * u)
                    lineTo(12 * u, 4 * u)
                    lineTo(20 * u, 11 * u)
                    moveTo(6 * u, 10 * u)
                    lineTo(6 * u, 20 * u)
                    lineTo(18 * u, 20 * u)
                    lineTo(18 * u, 10 * u)
                }, p)
            }
            VectorGlyph.RELOAD -> {
                c.drawArc(4.5f * u, 4.5f * u, 19.5f * u, 19.5f * u, -45f, 290f, false, p)
                c.drawPath(Path().apply {
                    moveTo(16 * u, 4 * u)
                    lineTo(20 * u, 7 * u)
                    lineTo(16 * u, 9.5f * u)
                }, p)
            }
            VectorGlyph.MENU -> {
                p.style = Paint.Style.FILL
                c.drawCircle(12 * u, 5.5f * u, 1.8f * u, p)
                c.drawCircle(12 * u, 12 * u, 1.8f * u, p)
                c.drawCircle(12 * u, 18.5f * u, 1.8f * u, p)
            }
            VectorGlyph.PLUS -> {
                c.drawLine(12 * u, 5 * u, 12 * u, 19 * u, p)
                c.drawLine(5 * u, 12 * u, 19 * u, 12 * u, p)
            }
            VectorGlyph.CLOSE -> {
                c.drawLine(6 * u, 6 * u, 18 * u, 18 * u, p)
                c.drawLine(18 * u, 6 * u, 6 * u, 18 * u, p)
            }
            VectorGlyph.STAR_OUTLINE, VectorGlyph.STAR_FILLED -> {
                if (glyph == VectorGlyph.STAR_FILLED) p.style = Paint.Style.FILL_AND_STROKE
                c.drawPath(Path().apply {
                    moveTo(12 * u, 3.5f * u)
                    lineTo(14.6f * u, 8.8f * u)
                    lineTo(20.5f * u, 9.6f * u)
                    lineTo(16.2f * u, 13.8f * u)
                    lineTo(17.2f * u, 19.6f * u)
                    lineTo(12 * u, 16.9f * u)
                    lineTo(6.8f * u, 19.6f * u)
                    lineTo(7.8f * u, 13.8f * u)
                    lineTo(3.5f * u, 9.6f * u)
                    lineTo(9.4f * u, 8.8f * u)
                    close()
                }, p)
            }
            VectorGlyph.DESKTOP -> {
                c.drawRoundRect(3.5f * u, 4.5f * u, 20.5f * u, 15.5f * u, 2 * u, 2 * u, p)
                c.drawLine(8.5f * u, 19.5f * u, 15.5f * u, 19.5f * u, p)
                c.drawLine(12 * u, 15.5f * u, 12 * u, 19.5f * u, p)
            }
            VectorGlyph.FIND -> {
                c.drawCircle(10.5f * u, 10.5f * u, 6 * u, p)
                c.drawLine(15 * u, 15 * u, 20 * u, 20 * u, p)
            }
            VectorGlyph.SHIELD -> {
                c.drawPath(Path().apply {
                    moveTo(12 * u, 3.5f * u)
                    lineTo(19 * u, 6.5f * u)
                    lineTo(19 * u, 12 * u)
                    quadTo(19 * u, 17.5f * u, 12 * u, 20.5f * u)
                    quadTo(5 * u, 17.5f * u, 5 * u, 12 * u)
                    lineTo(5 * u, 6.5f * u)
                    close()
                }, p)
            }
            VectorGlyph.SETTINGS -> {
                c.drawCircle(12 * u, 12 * u, 3.2f * u, p)
                c.drawCircle(12 * u, 12 * u, 7.8f * u, p)
            }
            VectorGlyph.SHARE -> {
                c.drawPath(Path().apply {
                    moveTo(12 * u, 4 * u)
                    lineTo(12 * u, 15 * u)
                    moveTo(8 * u, 8 * u)
                    lineTo(12 * u, 4 * u)
                    lineTo(16 * u, 8 * u)
                    moveTo(5 * u, 14 * u)
                    lineTo(5 * u, 19.5f * u)
                    lineTo(19 * u, 19.5f * u)
                    lineTo(19 * u, 14 * u)
                }, p)
            }
            VectorGlyph.COPY -> {
                c.drawRoundRect(8.5f * u, 8.5f * u, 19.5f * u, 19.5f * u, 2 * u, 2 * u, p)
                c.drawPath(Path().apply {
                    moveTo(5.5f * u, 15.5f * u)
                    lineTo(4.5f * u, 15.5f * u)
                    lineTo(4.5f * u, 4.5f * u)
                    lineTo(15.5f * u, 4.5f * u)
                    lineTo(15.5f * u, 5.5f * u)
                }, p)
            }
        }
        return BitmapDrawable(resources, bmp)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(parseHex(config.theme.bgColor, Color.parseColor("#09090d")))
        }

        mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        webContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        mainColumn.addView(webContainer)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.INVISIBLE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
        }
        mainColumn.addView(progressBar)

        findBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setBackgroundColor(Color.parseColor("#161620"))
        }

        findInput = EditText(this).apply {
            hint = "Найти на странице..."
            setHintTextColor(Color.parseColor("#71718a"))
            setTextColor(Color.WHITE)
            textSize = 13f
            isSingleLine = true
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = makePill("#0e0e14", "#2a2a38", 8)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val q = s?.toString().orEmpty()
                    val wv = activeTab()?.webView ?: return
                    if (q.isEmpty()) {
                        wv.clearMatches()
                        findCounter.text = ""
                    } else {
                        wv.findAllAsync(q)
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        findCounter = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#9ca3af"))
            setPadding(dp(8), 0, dp(6), 0)
        }

        val prevMatch = makeMiniTextBtn("↑") { activeTab()?.webView?.findNext(false) }
        val nextMatch = makeMiniTextBtn("↓") { activeTab()?.webView?.findNext(true) }
        val closeFind = makeMiniTextBtn("x") { closeFindBar() }

        findBar.addView(findInput)
        findBar.addView(findCounter)
        findBar.addView(prevMatch)
        findBar.addView(nextMatch)
        findBar.addView(closeFind)
        mainColumn.addView(findBar)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val urlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        urlInput = EditText(this).apply {
            hint = "Поиск или адрес сайта..."
            setHintTextColor(Color.parseColor("#71718a"))
            setTextColor(Color.parseColor("#f4f4f5"))
            textSize = 14f
            isSingleLine = true
            selectAllOnFocus = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    val raw = text.toString()
                    clearFocus()
                    hideKeyboard()
                    navigateActiveTab(raw)
                    true
                } else false
            }
        }

        var downX = 0f
        var downY = 0f
        var swiped = false
        urlInput.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    swiped = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!swiped && !urlInput.hasFocus()) {
                        val dx = ev.rawX - downX
                        val dy = ev.rawY - downY
                        if (abs(dx) > dp(46) && abs(dx) > abs(dy) * 1.4f) {
                            swiped = true
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            switchAdjacentTab(if (dx < 0) 1 else -1)
                        } else if (dy < -dp(42) && abs(dy) > abs(dx) * 1.4f) {
                            swiped = true
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            showTabsOverlay()
                        }
                    }
                }
            }
            swiped
        }

        reloadBtn = makeGlyphButton(VectorGlyph.RELOAD, 42) {
            val tab = activeTab() ?: return@makeGlyphButton
            when (tab.kind) {
                PageKind.HOME -> loadInternalPage(tab, PageKind.HOME)
                PageKind.SETTINGS -> loadInternalPage(tab, PageKind.SETTINGS)
                PageKind.WEB -> tab.webView?.reload()
            }
        }
        (reloadBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)

        urlRow.addView(urlInput)
        urlRow.addView(reloadBtn)
        bottomBar.addView(urlRow)

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }

        backBtn = makeBarGlyph(VectorGlyph.BACK) {
            activeTab()?.webView?.let { if (it.canGoBack()) it.goBack() }
        }
        fwdBtn = makeBarGlyph(VectorGlyph.FORWARD) {
            activeTab()?.webView?.let { if (it.canGoForward()) it.goForward() }
        }
        homeBtn = makeBarGlyph(VectorGlyph.HOME) {
            navigateActiveTab(HOME_SCHEME)
        }
        tabsCountBtn = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                showTabsOverlay()
            }
        }
        menuBtn = makeBarGlyph(VectorGlyph.MENU) {
            showQuickMenuSheet()
        }

        listOf(backBtn, fwdBtn, homeBtn, tabsCountBtn, menuBtn).forEach { navRow.addView(it) }
        bottomBar.addView(navRow)
        mainColumn.addView(bottomBar)
        rootFrame.addView(mainColumn)

        tabsOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#EB09090d"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { visibility = View.GONE }
        }
        rootFrame.addView(tabsOverlay)

        menuOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#99000000"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { visibility = View.GONE }
        }
        rootFrame.addView(menuOverlay)

        fullscreenContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(fullscreenContainer)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setContentView(rootFrame)
    }

    private fun makeMiniTextBtn(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = makeRipplePill("#22222e", "#323244", 8)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(4) }
            setOnClickListener { onClick() }
        }

    private fun makeGlyphButton(glyph: VectorGlyph, boxDp: Int, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(makeGlyphDrawable(glyph, 20, Color.parseColor("#e4e4e7")))
            background = makeRipplePill("#16161f", "#262633", 12)
            layoutParams = LinearLayout.LayoutParams(dp(boxDp), dp(boxDp))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }

    private fun makeBarGlyph(glyph: VectorGlyph, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(makeGlyphDrawable(glyph, 21, Color.parseColor("#d4d4d8")))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }

    private fun applyChromeColors() {
        val bg = parseHex(config.theme.bgColor, Color.parseColor("#09090d"))
        val panel = parseHex(config.theme.panelColor, Color.parseColor("#111118"))
        val accent = parseHex(config.accentColor, Color.parseColor("#06b6d4"))
        val textCol = parseHex(config.theme.textColor, Color.parseColor("#e4e4e7"))

        window.statusBarColor = bg
        window.navigationBarColor = panel
        rootFrame.setBackgroundColor(bg)
        bottomBar.setBackgroundColor(panel)
        urlInput.background = makePill("#14141d", "#2a2a38", config.theme.borderRadius.coerceAtMost(18))
        urlInput.setTextColor(textCol)
        progressBar.progressDrawable?.setTint(accent)

        reloadBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.RELOAD, 19, textCol))
        homeBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.HOME, 21, textCol))
        menuBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.MENU, 21, textCol))
        updateNavButtonsState()
        updateTabCounterBadge()
    }

    private fun updateNavButtonsState() {
        val wv = activeTab()?.webView
        val activeCol = parseHex(config.theme.textColor, Color.parseColor("#e4e4e7"))
        val dimCol = Color.parseColor("#4a4a5e")
        val canBack = wv?.canGoBack() == true
        val canFwd = wv?.canGoForward() == true
        backBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.BACK, 21, if (canBack) activeCol else dimCol))
        fwdBtn.setImageDrawable(makeGlyphDrawable(VectorGlyph.FORWARD, 21, if (canFwd) activeCol else dimCol))
    }

    private fun updateTabCounterBadge() {
        val count = tabs.count { it.workspaceId == activeWorkspaceId }
        val wsColor = config.workspaces.find { it.id == activeWorkspaceId }?.color ?: config.accentColor
        tabsCountBtn.text = count.toString()
        tabsCountBtn.setTextColor(parseHex(wsColor, Color.parseColor("#06b6d4")))
        tabsCountBtn.background = makePill("#16161f", wsColor, 8)
    }

    private fun restoreTabsFromConfig() {
        tabs.clear()
        nextTabId = 1L
        activeTabId = 1L
        for (ws in config.workspaces) {
            ws.tabs.forEachIndexed { idx, saved ->
                val id = nextTabId++
                val trimmed = saved.url.trim()
                val (kind, url) = when {
                    trimmed.isEmpty() || trimmed == HOME_SCHEME -> PageKind.HOME to HOME_SCHEME
                    trimmed == SETTINGS_SCHEME -> PageKind.SETTINGS to SETTINGS_SCHEME
                    else -> PageKind.WEB to trimmed
                }
                val title = saved.title.ifBlank { Shield.titleFromUrl(url) }
                if (ws.id == activeWorkspaceId && idx == ws.activeTabIndex) {
                    activeTabId = id
                }
                tabs.add(TabItem(id, ws.id, title, url, kind))
            }
        }
    }

    private fun activeTab(): TabItem? = tabs.find { it.id == activeTabId }

    private fun switchAdjacentTab(delta: Int) {
        val wsTabs = tabs.filter { it.workspaceId == activeWorkspaceId }
        if (wsTabs.size <= 1) return
        val curIdx = wsTabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
        val nextIdx = (curIdx + delta + wsTabs.size) % wsTabs.size
        activeTabId = wsTabs[nextIdx].id
        ensureTabLoaded(activeTabId)
        persistSession()
        updateVisibleTab()
    }

    private fun closeFindBar() {
        findBar.visibility = View.GONE
        findInput.setText("")
        hideKeyboard()
        activeTab()?.webView?.clearMatches()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebViewForTab(tabId: Long): WebView {
        val wv = WebView(this)
        wv.setBackgroundColor(parseHex(config.theme.bgColor, Color.parseColor("#09090d")))
        wv.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        with(wv.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = mobileUserAgent
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
        }

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(wv, !config.shieldEnabled)

        wv.setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
            if (isDoneCounting) {
                findCounter.text = if (numberOfMatches > 0) "${activeMatchOrdinal + 1}/$numberOfMatches" else "0/0"
            }
        }

        wv.addJavascriptInterface(JsBridge(tabId, wv), "AndroidBridge")

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                if (config.shieldEnabled && Shield.isBlocked(url)) {
                    blockedCount++
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (Shield.isDangerousScheme(url)) return true

                if (url == HOME_SCHEME || url == SETTINGS_SCHEME) {
                    navigateTab(tabId, url)
                    return true
                }
                if (url.startsWith(HOME_BASE_URL) || url.startsWith(SETTINGS_BASE_URL)) {
                    return false
                }
                if (url.startsWith("http://")) {
                    val isLocal = url.startsWith("http://localhost") ||
                        url.startsWith("http://127.0.0.1") ||
                        url.startsWith("http://192.168.")
                    if (config.httpsOnly && !isLocal) {
                        view?.loadUrl("https://" + url.removePrefix("http://"))
                        return true
                    }
                }
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    return true
                }
                if (config.shieldEnabled && Shield.isBlocked(url)) {
                    blockedCount++
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (url == null || url.startsWith(HOME_BASE_URL) || url.startsWith(SETTINGS_BASE_URL) || url.startsWith("about:")) {
                    return
                }
                val tab = tabs.find { it.id == tabId } ?: return
                tab.kind = PageKind.WEB
                tab.url = url
                if (tab.title == "Новая вкладка") tab.title = Shield.titleFromUrl(url)
                if (config.shieldEnabled) {
                    view?.evaluateJavascript(Shield.ANTI_TRACKER_JS, null)
                }
                if (tab.id == activeTabId) {
                    syncAddressBar()
                    updateNavButtonsState()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url == null || url.startsWith(HOME_BASE_URL) || url.startsWith(SETTINGS_BASE_URL) || url.startsWith("about:")) {
                    return
                }
                val tab = tabs.find { it.id == tabId } ?: return
                tab.kind = PageKind.WEB
                tab.url = url
                val pageTitle = view?.title?.trim().orEmpty()
                if (pageTitle.isNotEmpty()) tab.title = pageTitle
                persistSession()
                if (tab.id == activeTabId) {
                    syncAddressBar()
                    updateNavButtonsState()
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                val clean = title?.trim().orEmpty()
                val tab = tabs.find { it.id == tabId } ?: return
                if (tab.kind == PageKind.WEB && clean.isNotEmpty()) {
                    tab.title = clean
                }
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (tabId != activeTabId) return
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.INVISIBLE
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (!isUserGesture) return false
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val newTab = openNewTab(null, loadImmediately = false)
                val newWv = newTab.webView ?: return false
                transport.webView = newWv
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                hideCustomVideoView()
                customVideoView = view
                customViewCallback = callback
                fullscreenContainer.addView(view)
                fullscreenContainer.visibility = View.VISIBLE
            }

            override fun onHideCustomView() {
                hideCustomVideoView()
            }
        }

        webContainer.addView(wv)
        return wv
    }

    private fun hideCustomVideoView() {
        customVideoView?.let { fullscreenContainer.removeView(it) }
        customVideoView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        fullscreenContainer.visibility = View.GONE
    }

    private fun loadInternalPage(tab: TabItem, kind: PageKind) {
        val wp = BrowserStorage.loadWallpaper(this, config)
        val fp = SecurityCore.getSigningCertSha256(this).ifEmpty { "LOCAL" }
        val (baseUrl, html) = when (kind) {
            PageKind.SETTINGS -> SETTINGS_BASE_URL to PagesHtml.renderSettingsHtml(config, wp, settingsSection, fp)
            else -> HOME_BASE_URL to PagesHtml.renderHomeHtml(config, wp, blockedCount)
        }
        tab.kind = kind
        tab.url = if (kind == PageKind.SETTINGS) SETTINGS_SCHEME else HOME_SCHEME
        tab.title = if (kind == PageKind.SETTINGS) "Настройки" else "Новая вкладка"
        tab.webView?.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", baseUrl)
        if (tab.id == activeTabId) {
            syncAddressBar()
            updateNavButtonsState()
        }
    }

    private fun ensureTabLoaded(tabId: Long) {
        val tab = tabs.find { it.id == tabId } ?: return
        if (tab.webView != null) return
        val wv = createWebViewForTab(tab.id)
        tab.webView = wv
        when (tab.kind) {
            PageKind.HOME -> loadInternalPage(tab, PageKind.HOME)
            PageKind.SETTINGS -> loadInternalPage(tab, PageKind.SETTINGS)
            PageKind.WEB -> wv.loadUrl(tab.url)
        }
    }

    private fun updateVisibleTab() {
        tabs.forEach { tab ->
            val wv = tab.webView ?: return@forEach
            if (tab.workspaceId == activeWorkspaceId && tab.id == activeTabId) {
                wv.visibility = View.VISIBLE
                wv.onResume()
            } else {
                wv.visibility = View.GONE
                wv.onPause()
            }
        }
        syncAddressBar()
        updateNavButtonsState()
        updateTabCounterBadge()
    }

    private fun syncAddressBar() {
        val tab = activeTab() ?: return
        if (!urlInput.hasFocus()) {
            urlInput.setText(if (tab.kind == PageKind.HOME) "" else tab.url)
        }
    }

    private fun openNewTab(rawUrl: String?, loadImmediately: Boolean = true): TabItem {
        val id = nextTabId++
        val resolved = rawUrl?.let {
            Shield.resolveInput(it, config.searchEngine, config.shieldEnabled, config.httpsOnly)
        } ?: if (loadImmediately) HOME_SCHEME else ""
        val kind = when {
            !loadImmediately -> PageKind.WEB
            resolved == HOME_SCHEME -> PageKind.HOME
            resolved == SETTINGS_SCHEME -> PageKind.SETTINGS
            else -> PageKind.WEB
        }
        val tab = TabItem(
            id = id,
            workspaceId = activeWorkspaceId,
            title = if (resolved.isEmpty()) "Загрузка..." else Shield.titleFromUrl(resolved),
            url = resolved.ifEmpty { HOME_SCHEME },
            kind = kind
        )
        tab.webView = createWebViewForTab(id)
        if (loadImmediately) {
            when (kind) {
                PageKind.HOME -> loadInternalPage(tab, PageKind.HOME)
                PageKind.SETTINGS -> loadInternalPage(tab, PageKind.SETTINGS)
                PageKind.WEB -> tab.webView?.loadUrl(resolved)
            }
        }
        tabs.add(tab)
        activeTabId = id
        persistSession()
        updateVisibleTab()
        return tab
    }

    private fun closeTabById(targetId: Long) {
        val wsTabs = tabs.filter { it.workspaceId == activeWorkspaceId }
        if (wsTabs.size <= 1) {
            val only = wsTabs.firstOrNull() ?: return
            if (only.kind == PageKind.WEB) closedHistory.add(SavedTab(only.title, only.url))
            loadInternalPage(only, PageKind.HOME)
            persistSession()
            updateVisibleTab()
            return
        }

        val idx = tabs.indexOfFirst { it.id == targetId }
        if (idx == -1) return
        val removed = tabs.removeAt(idx)
        if (removed.kind == PageKind.WEB) closedHistory.add(SavedTab(removed.title, removed.url))
        removed.webView?.let {
            webContainer.removeView(it)
            it.destroy()
        }

        if (activeTabId == targetId) {
            val remaining = tabs.filter { it.workspaceId == activeWorkspaceId }
            activeTabId = remaining.last().id
            ensureTabLoaded(activeTabId)
        }
        persistSession()
        updateVisibleTab()
    }

    private fun navigateActiveTab(raw: String) {
        navigateTab(activeTabId, raw)
    }

    private fun navigateTab(tabId: Long, raw: String) {
        val tab = tabs.find { it.id == tabId } ?: return
        val target = Shield.resolveInput(raw, config.searchEngine, config.shieldEnabled, config.httpsOnly)
        when (target) {
            HOME_SCHEME -> loadInternalPage(tab, PageKind.HOME)
            SETTINGS_SCHEME -> loadInternalPage(tab, PageKind.SETTINGS)
            else -> {
                tab.kind = PageKind.WEB
                tab.url = target
                tab.title = Shield.titleFromUrl(target)
                tab.webView?.loadUrl(target)
            }
        }
        persistSession()
        if (tabId == activeTabId) {
            syncAddressBar()
            updateNavButtonsState()
        }
    }

    private fun openOrFocusSettings(section: String) {
        settingsSection = section
        val existing = tabs.find { it.workspaceId == activeWorkspaceId && it.kind == PageKind.SETTINGS }
        if (existing != null) {
            activeTabId = existing.id
            ensureTabLoaded(existing.id)
            loadInternalPage(existing, PageKind.SETTINGS)
            persistSession()
            updateVisibleTab()
        } else {
            openNewTab(SETTINGS_SCHEME)
        }
    }

    private fun rerenderInternalTabs() {
        tabs.forEach { tab ->
            if (tab.webView != null && (tab.kind == PageKind.HOME || tab.kind == PageKind.SETTINGS)) {
                loadInternalPage(tab, tab.kind)
            }
        }
    }

    private fun persistSession() {
        config.activeWorkspaceId = activeWorkspaceId
        config.workspaces.forEach { ws ->
            val wsTabs = tabs.filter { it.workspaceId == ws.id }
            if (wsTabs.isNotEmpty()) {
                ws.tabs.clear()
                wsTabs.forEach { ws.tabs.add(SavedTab(it.title, it.url)) }
                if (ws.id == activeWorkspaceId) {
                    val pos = wsTabs.indexOfFirst { it.id == activeTabId }
                    if (pos >= 0) ws.activeTabIndex = pos
                }
                ws.activeTabIndex = ws.activeTabIndex.coerceIn(0, ws.tabs.lastIndex)
            }
        }
        BrowserStorage.save(this, config)
    }

    private fun showQuickMenuSheet() {
        menuOverlay.removeAllViews()
        val tab = activeTab() ?: return
        val accentHex = config.accentColor
        val isBookmarked = tab.kind == PageKind.WEB && config.bookmarks.any { it.url == tab.url }

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(16))
            background = makePill(config.theme.panelColor, "#2c2c3c", 18)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply { setMargins(dp(10), 0, dp(10), dp(10)) }
            setOnClickListener { }
        }

        if (tab.kind == PageKind.WEB) {
            val urlCard = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(8), dp(8))
                background = makePill("#181822", "#282838", 12)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }

            val urlMeta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tTv = TextView(this).apply {
                text = tab.title
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val uTv = TextView(this).apply {
                text = tab.url
                textSize = 11f
                setTextColor(Color.parseColor("#8e8ea0"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            urlMeta.addView(tTv)
            urlMeta.addView(uTv)

            val copyBtn = makeGlyphButton(VectorGlyph.COPY, 36) {
                val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("URL", tab.url))
                Toast.makeText(this, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
                menuOverlay.visibility = View.GONE
            }
            val shareBtn = makeGlyphButton(VectorGlyph.SHARE, 36) {
                menuOverlay.visibility = View.GONE
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, tab.title)
                    putExtra(Intent.EXTRA_TEXT, tab.url)
                }
                startActivity(Intent.createChooser(intent, "Поделиться"))
            }
            (shareBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)

            urlCard.addView(urlMeta)
            urlCard.addView(copyBtn)
            urlCard.addView(shareBtn)
            sheet.addView(urlCard)
        }

        data class MenuTile(
            val glyph: VectorGlyph,
            val title: String,
            val active: Boolean,
            val onClick: () -> Unit
        )

        val tiles = listOf(
            MenuTile(
                if (isBookmarked) VectorGlyph.STAR_FILLED else VectorGlyph.STAR_OUTLINE,
                if (isBookmarked) "В закладках" else "В закладки",
                isBookmarked
            ) {
                menuOverlay.visibility = View.GONE
                if (tab.kind == PageKind.WEB) {
                    if (isBookmarked) {
                        config.bookmarks.removeAll { it.url == tab.url }
                        Toast.makeText(this, "Удалено из закладок", Toast.LENGTH_SHORT).show()
                    } else {
                        config.bookmarks.add(Bookmark(tab.title.take(24), tab.url))
                        Toast.makeText(this, "Добавлено в закладки", Toast.LENGTH_SHORT).show()
                    }
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            },
            MenuTile(
                VectorGlyph.DESKTOP,
                if (tab.desktopMode) "ПК-версия: ВКЛ" else "Версия для ПК",
                tab.desktopMode
            ) {
                menuOverlay.visibility = View.GONE
                if (tab.kind == PageKind.WEB) {
                    tab.desktopMode = !tab.desktopMode
                    tab.webView?.settings?.userAgentString =
                        if (tab.desktopMode) desktopUserAgent else mobileUserAgent
                    tab.webView?.reload()
                }
            },
            MenuTile(VectorGlyph.FIND, "Поиск на стр.", false) {
                menuOverlay.visibility = View.GONE
                findBar.visibility = View.VISIBLE
                findInput.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT)
            },
            MenuTile(
                VectorGlyph.SHIELD,
                if (config.shieldEnabled) "Shield: $blockedCount" else "Shield: OFF",
                config.shieldEnabled
            ) {
                config.shieldEnabled = !config.shieldEnabled
                tabs.forEach { t ->
                    t.webView?.let { CookieManager.getInstance().setAcceptThirdPartyCookies(it, !config.shieldEnabled) }
                }
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
                showQuickMenuSheet()
            },
            MenuTile(VectorGlyph.PLUS, "Новая вкладка", false) {
                menuOverlay.visibility = View.GONE
                openNewTab(HOME_SCHEME)
            },
            MenuTile(VectorGlyph.SETTINGS, "Настройки", false) {
                menuOverlay.visibility = View.GONE
                openOrFocusSettings("appearance")
            }
        )

        tiles.chunked(3).forEachIndexed { rowIdx, rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (rowIdx > 0) topMargin = dp(8) }
            }
            rowItems.forEachIndexed { colIdx, item ->
                val tileView = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(12), dp(6), dp(12))
                    background = makeRipplePill(
                        if (item.active) "#1e1e2d" else "#16161f",
                        if (item.active) accentHex else "#262634",
                        12
                    )
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx > 0) marginStart = dp(8)
                    }
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        item.onClick()
                    }
                }
                val iconCol = if (item.active) parseHex(accentHex, Color.CYAN) else Color.parseColor("#e4e4e7")
                val iv = ImageView(this).apply {
                    setImageDrawable(makeGlyphDrawable(item.glyph, 22, iconCol))
                }
                val tv = TextView(this).apply {
                    text = item.title
                    textSize = 11f
                    typeface = if (item.active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (item.active) Color.WHITE else Color.parseColor("#cbd5e1"))
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, 0)
                }
                tileView.addView(iv)
                tileView.addView(tv)
                row.addView(tileView)
            }
            sheet.addView(row)
        }

        menuOverlay.addView(sheet)
        menuOverlay.visibility = View.VISIBLE
    }

    private fun showTabsOverlay() {
        tabsOverlay.removeAllViews()
        val accentHex = config.accentColor

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { setMargins(dp(8), dp(16), dp(8), dp(8)) }
            background = makePill(config.theme.panelColor, "#2a2a38", 18)
            setOnClickListener { }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, dp(10))
        }
        val titleTv = TextView(this).apply {
            text = "Вкладки"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeOverlayBtn = makeGlyphButton(VectorGlyph.CLOSE, 36) { tabsOverlay.visibility = View.GONE }
        header.addView(titleTv)
        header.addView(closeOverlayBtn)
        sheet.addView(header)

        val wsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(12))
        }
        val wsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        config.workspaces.forEach { ws ->
            val isActive = ws.id == activeWorkspaceId
            val chip = TextView(this).apply {
                text = ws.name
                textSize = 12f
                typeface = if (isActive) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (isActive) Color.WHITE else Color.parseColor("#9ca3af"))
                setPadding(dp(13), dp(7), dp(13), dp(7))
                background = makeRipplePill(
                    if (isActive) "#222232" else "#15151e",
                    if (isActive) ws.color else "#2a2a38",
                    18
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    if (!isActive) {
                        switchWorkspace(ws.id)
                        showTabsOverlay()
                    }
                }
                setOnLongClickListener {
                    showWorkspaceOptionsDialog(ws)
                    true
                }
            }
            wsRow.addView(chip)
        }

        val addWsChip = TextView(this).apply {
            text = "+ Пространство"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(parseHex(accentHex, Color.parseColor("#06b6d4")))
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = makeRipplePill("#15151e", "#2a2a38", 18)
            setOnClickListener { showCreateWorkspaceDialog() }
        }
        wsRow.addView(addWsChip)
        wsScroll.addView(wsRow)
        sheet.addView(wsScroll)

        val gridScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val gridCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val wsTabs = tabs.filter { it.workspaceId == activeWorkspaceId }
        val cardBadges = listOf("#06b6d4", "#6366f1", "#a855f7", "#10b981", "#f59e0b", "#ec4899")

        wsTabs.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            pair.forEachIndexed { idxInRow, tab ->
                val isAct = tab.id == activeTabId
                val badgeHex = if (isAct) accentHex else cardBadges[(tab.id % cardBadges.size).toInt()]
                val badgeCol = parseHex(badgeHex, Color.CYAN)

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(11), dp(10), dp(10), dp(12))
                    background = makeRipplePill(
                        if (isAct) "#1c1c2a" else "#14141d",
                        if (isAct) accentHex else "#262635",
                        14
                    )
                    layoutParams = LinearLayout.LayoutParams(0, dp(122), 1f).apply {
                        if (idxInRow == 1) marginStart = dp(10)
                    }
                    setOnClickListener {
                        activeTabId = tab.id
                        ensureTabLoaded(tab.id)
                        persistSession()
                        updateVisibleTab()
                        tabsOverlay.visibility = View.GONE
                    }
                }

                val cardTop = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val mono = TextView(this).apply {
                    text = (tab.title.firstOrNull() ?: 'F').uppercaseChar().toString()
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(badgeCol)
                    background = GradientDrawable().apply {
                        setColor(Color.argb(45, Color.red(badgeCol), Color.green(badgeCol), Color.blue(badgeCol)))
                        setStroke(dp(1), Color.argb(120, Color.red(badgeCol), Color.green(badgeCol), Color.blue(badgeCol)))
                        cornerRadius = dp(10).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                }

                val spacer = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                }

                val closeTabBtn = makeGlyphButton(VectorGlyph.CLOSE, 30) {
                    closeTabById(tab.id)
                    showTabsOverlay()
                }

                cardTop.addView(mono)
                cardTop.addView(spacer)
                cardTop.addView(closeTabBtn)
                card.addView(cardTop)

                val tTv = TextView(this).apply {
                    text = tab.title
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(10), 0, dp(2))
                }
                val uTv = TextView(this).apply {
                    text = tab.url.removePrefix("https://").removePrefix("http://")
                    textSize = 10f
                    setTextColor(Color.parseColor("#8e8ea0"))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                card.addView(tTv)
                card.addView(uTv)
                row.addView(card)
            }

            if (pair.size == 1) {
                val emptySlot = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(10) }
                }
                row.addView(emptySlot)
            }
            gridCol.addView(row)
        }
        gridScroll.addView(gridCol)
        sheet.addView(gridScroll)

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        if (closedHistory.isNotEmpty()) {
            val reopenBtn = TextView(this).apply {
                text = "Вернуть"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#e4e4e7"))
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = makeRipplePill("#181822", "#2e2e3e", 12)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
                setOnClickListener {
                    val last = closedHistory.removeAt(closedHistory.lastIndex)
                    openNewTab(last.url)
                    tabsOverlay.visibility = View.GONE
                }
            }
            footer.addView(reopenBtn)
        }

        val newTabBtn = TextView(this).apply {
            text = "+ Новая вкладка"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#09090d"))
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = makeRipplePill(accentHex, accentHex, 12)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                openNewTab(HOME_SCHEME)
                tabsOverlay.visibility = View.GONE
            }
        }
        footer.addView(newTabBtn)

        sheet.addView(footer)
        tabsOverlay.addView(sheet)
        tabsOverlay.visibility = View.VISIBLE
    }

    private fun switchWorkspace(wsId: Long) {
        persistSession()
        activeWorkspaceId = wsId
        val ws = config.workspaces.find { it.id == wsId }
        val wsTabs = tabs.filter { it.workspaceId == wsId }
        val idx = (ws?.activeTabIndex ?: 0).coerceIn(0, (wsTabs.size - 1).coerceAtLeast(0))
        if (wsTabs.isNotEmpty()) {
            activeTabId = wsTabs[idx].id
            ensureTabLoaded(activeTabId)
        } else {
            openNewTab(HOME_SCHEME)
        }
        persistSession()
        updateVisibleTab()
    }

    private fun showCreateWorkspaceDialog() {
        val input = EditText(this).apply { hint = "Название (например, Учёба)" }
        val colors = listOf("#06b6d4", "#6366f1", "#a855f7", "#ef4444", "#10b981", "#f59e0b")
        AlertDialog.Builder(this)
            .setTitle("Новое пространство")
            .setView(input)
            .setPositiveButton("Создать") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    persistSession()
                    val newId = (config.workspaces.maxOfOrNull { it.id } ?: 0L) + 1L
                    val color = colors[config.workspaces.size % colors.size]
                    config.workspaces.add(
                        WorkspaceData(
                            id = newId,
                            name = name,
                            color = color,
                            tabs = mutableListOf(SavedTab("Новая вкладка", HOME_SCHEME))
                        )
                    )
                    activeWorkspaceId = newId
                    openNewTab(HOME_SCHEME)
                    tabsOverlay.visibility = View.GONE
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showWorkspaceOptionsDialog(ws: WorkspaceData) {
        val items = if (config.workspaces.size > 1) {
            arrayOf("Переименовать", "Удалить пространство")
        } else {
            arrayOf("Переименовать")
        }
        AlertDialog.Builder(this)
            .setTitle(ws.name)
            .setItems(items) { _, which ->
                if (which == 0) {
                    val input = EditText(this).apply { setText(ws.name) }
                    AlertDialog.Builder(this)
                        .setTitle("Новое название")
                        .setView(input)
                        .setPositiveButton("OK") { _, _ ->
                            val clean = input.text.toString().trim()
                            if (clean.isNotEmpty()) {
                                ws.name = clean
                                persistSession()
                                showTabsOverlay()
                            }
                        }
                        .setNegativeButton("Отмена", null)
                        .show()
                } else if (which == 1 && config.workspaces.size > 1) {
                    config.workspaces.removeAll { it.id == ws.id }
                    val toRemove = tabs.filter { it.workspaceId == ws.id }
                    toRemove.forEach { t ->
                        t.webView?.let { webContainer.removeView(it); it.destroy() }
                    }
                    tabs.removeAll { it.workspaceId == ws.id }
                    if (activeWorkspaceId == ws.id) {
                        switchWorkspace(config.workspaces.first().id)
                    } else {
                        persistSession()
                    }
                    showTabsOverlay()
                }
            }
            .show()
    }

    private fun promptDefaultBrowser() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                return
            }
        }
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }
    }

    private fun encodeWallpaperUri(uri: Uri): String? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (opts.outWidth / sample > 1440 || opts.outHeight / sample > 1440) {
            sample *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decOpts)
        } ?: return null

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        bmp.recycle()
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        "data:image/jpeg;base64,$b64"
    }.getOrNull()

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(urlInput.windowToken, 0)
    }

    private inner class JsBridge(
        private val tabId: Long,
        private val webView: WebView
    ) {
        @JavascriptInterface
        fun postMessage(rawJson: String) {
            runOnUiThread {
                val cur = webView.url.orEmpty()
                if (!cur.startsWith(HOME_BASE_URL) && !cur.startsWith(SETTINGS_BASE_URL)) {
                    return@runOnUiThread
                }
                handleJsCommand(tabId, rawJson)
            }
        }
    }

    private fun handleJsCommand(tabId: Long, rawJson: String) {
        val tab = tabs.find { it.id == tabId } ?: return
        if (tab.kind == PageKind.WEB) return
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        when (obj.optString("action")) {
            "navigate" -> navigateTab(tabId, obj.optString("url"))
            "open_settings" -> openOrFocusSettings(obj.optString("section", "appearance"))
            "set_default_browser" -> promptDefaultBrowser()
            "set_engine" -> {
                config.searchEngine = obj.optString("engine", "brave")
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
            "add_bookmark" -> {
                val title = obj.optString("title").trim()
                val url = Shield.resolveInput(obj.optString("url"), config.searchEngine, false, config.httpsOnly)
                if (title.isNotEmpty() && url != HOME_SCHEME) {
                    config.bookmarks.add(Bookmark(title, url))
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            }
            "remove_bookmark" -> {
                val idx = obj.optInt("index", -1)
                if (idx in config.bookmarks.indices) {
                    config.bookmarks.removeAt(idx)
                    BrowserStorage.save(this, config)
                    rerenderInternalTabs()
                }
            }
            "save_theme" -> {
                val accent = obj.optString("accent_color")
                if (accent.matches(Regex("^#[0-9a-fA-F]{6}$"))) {
                    config.accentColor = accent
                }
                config.theme = ThemeConfig.fromJson(obj.optJSONObject("theme"))
                BrowserStorage.save(this, config)
                applyChromeColors()
                rerenderInternalTabs()
            }
            "reset_theme" -> {
                config.accentColor = "#06b6d4"
                config.theme = ThemeConfig()
                BrowserStorage.clearWallpaper(this)
                BrowserStorage.save(this, config)
                applyChromeColors()
                rerenderInternalTabs()
            }
            "pick_wallpaper" -> pickWallpaperLauncher.launch("image/*")
            "toggle_shield" -> {
                config.shieldEnabled = !config.shieldEnabled
                tabs.forEach { t ->
                    t.webView?.let { CookieManager.getInstance().setAcceptThirdPartyCookies(it, !config.shieldEnabled) }
                }
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
            "toggle_https_only" -> {
                config.httpsOnly = !config.httpsOnly
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
            "toggle_secure_screen" -> {
                config.secureScreen = !config.secureScreen
                applyWindowSecurity()
                BrowserStorage.save(this, config)
                rerenderInternalTabs()
            }
        }
    }
}
