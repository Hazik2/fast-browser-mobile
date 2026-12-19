package com.fastbrowser.mobile

import org.json.JSONObject

object PagesHtml {
    private fun safeJson(raw: String): String = raw.replace("<", "\\u003c")

    fun renderHomeHtml(cfg: BrowserConfig, wallpaperData: String, blockedCount: Int): String {
        val shieldState = if (cfg.shieldEnabled) "ВКЛ" else "ВЫКЛ"
        return HOME_HTML
            .replace("__ACCENT__", cfg.accentColor)
            .replace("__BG_COLOR__", cfg.theme.bgColor)
            .replace("__TEXT_COLOR__", cfg.theme.textColor)
            .replace("__FONT_FAMILY__", cfg.theme.fontFamily)
            .replace("__FONT_SIZE__", cfg.theme.fontSize.toString())
            .replace("__BORDER_RADIUS__", cfg.theme.borderRadius.toString())
            .replace("__CUSTOM_CSS__", cfg.theme.customCss)
            .replace("__SHIELD_STATE__", shieldState)
            .replace("__BLOCKED_COUNT__", blockedCount.toString())
            .replace("__CONFIG_JSON__", safeJson(cfg.toJson().toString()))
            .replace("__WALLPAPER_JSON__", safeJson(JSONObject.quote(wallpaperData)))
    }

    fun renderSettingsHtml(
        cfg: BrowserConfig,
        wallpaperData: String,
        initialSection: String,
        certFingerprint: String
    ): String {
        return SETTINGS_HTML
            .replace("__ACCENT__", cfg.accentColor)
            .replace("__BG_COLOR__", cfg.theme.bgColor)
            .replace("__PANEL_COLOR__", cfg.theme.panelColor)
            .replace("__TEXT_COLOR__", cfg.theme.textColor)
            .replace("__FONT_FAMILY__", cfg.theme.fontFamily)
            .replace("__FONT_SIZE__", cfg.theme.fontSize.toString())
            .replace("__BORDER_RADIUS__", cfg.theme.borderRadius.toString())
            .replace("__CUSTOM_CSS__", cfg.theme.customCss)
            .replace("__CERT_FP__", certFingerprint)
            .replace("__CONFIG_JSON__", safeJson(cfg.toJson().toString()))
            .replace("__WALLPAPER_JSON__", safeJson(JSONObject.quote(wallpaperData)))
            .replace("__SECTION_JSON__", safeJson(JSONObject.quote(initialSection)))
    }

    fun renderDownloadsHtml(cfg: BrowserConfig, downloadsJson: String): String {
        return DOWNLOADS_HTML
            .replace("__ACCENT__", cfg.accentColor)
            .replace("__BG_COLOR__", cfg.theme.bgColor)
            .replace("__PANEL_COLOR__", cfg.theme.panelColor)
            .replace("__TEXT_COLOR__", cfg.theme.textColor)
            .replace("__FONT_FAMILY__", cfg.theme.fontFamily)
            .replace("__FONT_SIZE__", cfg.theme.fontSize.toString())
            .replace("__BORDER_RADIUS__", cfg.theme.borderRadius.toString())
            .replace("__CUSTOM_CSS__", cfg.theme.customCss)
            .replace("__DOWNLOADS_JSON__", safeJson(downloadsJson))
    }

    private const val HOME_HTML = """<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<title>Новая вкладка</title>
<style>
  :root {
    --accent: __ACCENT__;
    --bg-main: __BG_COLOR__;
    --panel-bg: rgba(17, 17, 24, 0.92);
    --text-main: __TEXT_COLOR__;
    --font-main: __FONT_FAMILY__;
    --font-size: __FONT_SIZE__px;
    --radius: __BORDER_RADIUS__px;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; -webkit-tap-highlight-color: transparent; }
  body {
    min-height: 100vh;
    background: var(--bg-main);
    color: var(--text-main);
    font-family: var(--font-main);
    font-size: var(--font-size);
    display: flex;
    flex-direction: column;
    align-items: center;
    padding: 44px 16px 36px;
    position: relative;
  }
  #wp-layer, #wp-overlay {
    position: fixed;
    inset: -24px;
    z-index: -2;
    background-size: cover;
    background-position: center;
    pointer-events: none;
  }
  #wp-overlay { z-index: -1; background: #000; opacity: 0.45; }
  .clock {
    font-size: 58px;
    font-weight: 700;
    letter-spacing: 2px;
    margin-bottom: 8px;
    text-shadow: 0 4px 22px rgba(0,0,0,0.5);
  }
  .shield-pill {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    background: var(--panel-bg);
    border: 1px solid rgba(255,255,255,0.1);
    border-radius: 999px;
    padding: 5px 14px;
    font-size: 11px;
    color: #a1a1b5;
    margin-bottom: 24px;
    backdrop-filter: blur(10px);
  }
  .shield-pill span { color: var(--accent); font-weight: 700; }
  .search-box {
    width: 100%;
    max-width: 520px;
    display: flex;
    gap: 8px;
    margin-bottom: 26px;
  }
  .search-box select {
    background: var(--panel-bg);
    color: var(--text-main);
    border: 1px solid rgba(255,255,255,0.12);
    border-radius: var(--radius);
    padding: 0 10px;
    font-size: 12px;
    font-family: inherit;
    outline: none;
    backdrop-filter: blur(10px);
  }
  .search-box input {
    flex: 1;
    min-width: 0;
    height: 46px;
    background: var(--panel-bg);
    color: var(--text-main);
    border: 1px solid rgba(255,255,255,0.12);
    border-radius: var(--radius);
    padding: 0 14px;
    font-size: 14px;
    font-family: inherit;
    outline: none;
    backdrop-filter: blur(10px);
  }
  .search-box input:focus { border-color: var(--accent); }
  .search-box button {
    background: var(--accent);
    color: #09090d;
    border: none;
    border-radius: var(--radius);
    padding: 0 16px;
    font-weight: 700;
    font-family: inherit;
  }
  .grid {
    width: 100%;
    max-width: 520px;
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 10px;
  }
  .card {
    background: var(--panel-bg);
    border: 1px solid rgba(255,255,255,0.09);
    border-radius: var(--radius);
    padding: 12px 6px;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 7px;
    text-align: center;
    backdrop-filter: blur(10px);
    transition: transform 0.12s, border-color 0.12s;
  }
  .card:active { border-color: var(--accent); transform: scale(0.95); }
  .avatar {
    width: 40px;
    height: 40px;
    border-radius: 12px;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 16px;
    font-weight: 700;
    color: #fff;
  }
  .card-title {
    width: 100%;
    font-size: 11px;
    font-weight: 600;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .card-add { border-style: dashed; opacity: 0.8; }
</style>
<style id="user-css">__CUSTOM_CSS__</style>
</head>
<body>
  <div id="wp-layer"></div>
  <div id="wp-overlay"></div>

  <div class="clock" id="clock">00:00</div>
  <div class="shield-pill">Shield: <span>__SHIELD_STATE__</span> · Заблокировано: <span>__BLOCKED_COUNT__</span></div>

  <form class="search-box" id="home-search">
    <select id="engine-select">
      <option value="brave">Brave</option>
      <option value="duckduckgo">DDG</option>
      <option value="google">Google</option>
      <option value="yandex">Яндекс</option>
    </select>
    <input id="query-input" type="text" placeholder="Поиск или адрес сайта..." autocomplete="off" />
    <button type="submit">Найти</button>
  </form>

  <div class="grid" id="bookmarks-grid"></div>

  <script>
    const cfg = __CONFIG_JSON__;
    const wallpaperData = __WALLPAPER_JSON__;
    const badgeColors = ['#06b6d4', '#6366f1', '#a855f7', '#ec4899', '#10b981', '#f59e0b', '#3b82f6'];

    function send(action, extra) {
      const payload = Object.assign({ action: action }, extra || {});
      if (window.AndroidBridge) {
        window.AndroidBridge.postMessage(JSON.stringify(payload));
      }
    }

    function hexToRgba(hex, alpha) {
      const clean = (hex || '#111118').replace('#', '');
      if (clean.length !== 6) return 'rgba(17,17,24,' + alpha + ')';
      const r = parseInt(clean.slice(0, 2), 16);
      const g = parseInt(clean.slice(2, 4), 16);
      const b = parseInt(clean.slice(4, 6), 16);
      return 'rgba(' + r + ',' + g + ',' + b + ',' + alpha + ')';
    }

    const th = cfg.theme || {};
    const root = document.documentElement.style;
    root.setProperty('--accent', cfg.accent_color || '#06b6d4');
    root.setProperty('--bg-main', th.bg_color || '#09090d');
    root.setProperty('--panel-bg', hexToRgba(th.panel_color || '#111118', (th.panel_opacity || 92) / 100));
    root.setProperty('--text-main', th.text_color || '#e4e4e7');
    root.setProperty('--font-main', th.font_family || 'system-ui, sans-serif');
    root.setProperty('--font-size', (th.font_size || 14) + 'px');
    root.setProperty('--radius', (th.border_radius || 12) + 'px');

    const wpLayer = document.getElementById('wp-layer');
    const wpOverlay = document.getElementById('wp-overlay');
    wpLayer.style.filter = (th.wallpaper_blur || 0) > 0 ? ('blur(' + th.wallpaper_blur + 'px)') : 'none';

    if (th.wallpaper_mode === 'url' && th.wallpaper_url) {
      wpLayer.style.backgroundImage = 'url("' + th.wallpaper_url.replace(/"/g, '%22') + '")';
      wpOverlay.style.opacity = String((th.wallpaper_dim != null ? th.wallpaper_dim : 45) / 100);
    } else if (th.wallpaper_mode === 'file' && wallpaperData) {
      wpLayer.style.backgroundImage = 'url("' + wallpaperData + '")';
      wpOverlay.style.opacity = String((th.wallpaper_dim != null ? th.wallpaper_dim : 45) / 100);
    } else {
      wpLayer.style.backgroundImage = 'radial-gradient(circle at top, ' + hexToRgba(cfg.accent_color || '#06b6d4', 0.24) + ' 0%, ' + (th.bg_color || '#09090d') + ' 68%)';
      wpOverlay.style.opacity = '0';
    }

    const clockEl = document.getElementById('clock');
    clockEl.style.display = th.clock_mode === 'hidden' ? 'none' : 'block';
    function updateClock() {
      const now = new Date();
      const h = String(now.getHours()).padStart(2, '0');
      const m = String(now.getMinutes()).padStart(2, '0');
      const s = String(now.getSeconds()).padStart(2, '0');
      clockEl.textContent = th.clock_mode === 'seconds' ? (h + ':' + m + ':' + s) : (h + ':' + m);
    }
    updateClock();
    setInterval(updateClock, 1000);

    const eng = document.getElementById('engine-select');
    eng.value = cfg.search_engine || 'brave';
    eng.addEventListener('change', function() { send('set_engine', { engine: eng.value }); });

    document.getElementById('home-search').addEventListener('submit', function(e) {
      e.preventDefault();
      const q = document.getElementById('query-input').value.trim();
      if (q) send('navigate', { url: q });
    });

    const grid = document.getElementById('bookmarks-grid');
    (cfg.bookmarks || []).forEach(function(bm, idx) {
      const card = document.createElement('div');
      card.className = 'card';
      const av = document.createElement('div');
      av.className = 'avatar';
      const tint = badgeColors[idx % badgeColors.length];
      av.style.background = hexToRgba(tint, 0.22);
      av.style.border = '1px solid ' + hexToRgba(tint, 0.55);
      av.style.color = tint;
      av.textContent = (bm.title[0] || 'S').toUpperCase();

      const t = document.createElement('div');
      t.className = 'card-title';
      t.textContent = bm.title;
      card.appendChild(av);
      card.appendChild(t);
      card.addEventListener('click', function() { send('navigate', { url: bm.url }); });
      grid.appendChild(card);
    });

    const addCard = document.createElement('div');
    addCard.className = 'card card-add';
    addCard.innerHTML = '<div class="avatar" style="background:rgba(255,255,255,0.06);color:#9ca3af;">+</div><div class="card-title">Добавить</div>';
    addCard.addEventListener('click', function() { send('open_settings', { section: 'bookmarks' }); });
    grid.appendChild(addCard);
  </script>
</body>
</html>"""

    private const val SETTINGS_HTML = """<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<title>Настройки</title>
<style>
  :root {
    --accent: __ACCENT__;
    --bg-main: __BG_COLOR__;
    --panel-bg: rgba(17, 17, 24, 0.94);
    --text-main: __TEXT_COLOR__;
    --font-main: __FONT_FAMILY__;
    --font-size: __FONT_SIZE__px;
    --radius: __BORDER_RADIUS__px;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; -webkit-tap-highlight-color: transparent; }
  body {
    min-height: 100vh;
    background: var(--bg-main);
    color: var(--text-main);
    font-family: var(--font-main);
    font-size: var(--font-size);
    padding: 18px 14px 44px;
  }
  .top-title { font-size: 22px; font-weight: 700; margin-bottom: 14px; }
  .tabs {
    display: flex;
    gap: 8px;
    overflow-x: auto;
    padding-bottom: 12px;
    margin-bottom: 10px;
  }
  .tab-btn {
    padding: 9px 14px;
    border-radius: var(--radius);
    border: 1px solid rgba(255,255,255,0.12);
    background: var(--panel-bg);
    color: #9ca3af;
    font-size: 13px;
    font-weight: 600;
    font-family: inherit;
    white-space: nowrap;
  }
  .tab-btn.active { border-color: var(--accent); color: #fff; }
  .pane { display: none; flex-direction: column; gap: 14px; }
  .pane.active { display: flex; }
  .card {
    background: var(--panel-bg);
    border: 1px solid rgba(255,255,255,0.1);
    border-radius: var(--radius);
    padding: 14px;
    display: flex;
    flex-direction: column;
    gap: 12px;
  }
  .card-title { font-size: 11px; font-weight: 700; color: #9ca3af; text-transform: uppercase; letter-spacing: 0.6px; }
  .row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
  .color-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
  .color-item {
    display: flex;
    align-items: center;
    justify-content: space-between;
    background: rgba(255,255,255,0.04);
    border: 1px solid rgba(255,255,255,0.08);
    border-radius: 8px;
    padding: 8px 10px;
    font-size: 12px;
  }
  .color-item input[type="color"] { width: 32px; height: 26px; border: none; background: none; }
  .swatches { display: flex; gap: 8px; flex-wrap: wrap; }
  .swatch { width: 26px; height: 26px; border-radius: 50%; border: 2px solid transparent; }
  .swatch.active { border-color: #fff; }
  input[type="text"], select, textarea {
    width: 100%;
    height: 40px;
    background: rgba(10, 10, 16, 0.8);
    color: var(--text-main);
    border: 1px solid rgba(255,255,255,0.14);
    border-radius: 8px;
    padding: 0 11px;
    font-size: 13px;
    font-family: inherit;
    outline: none;
  }
  textarea { height: 80px; padding: 10px; font-family: monospace; }
  .slider-row { display: flex; flex-direction: column; gap: 4px; font-size: 12px; }
  .slider-head { display: flex; justify-content: space-between; }
  .slider-val { color: var(--accent); font-weight: 700; }
  input[type="range"] { width: 100%; accent-color: var(--accent); }
  .btn {
    height: 40px;
    background: rgba(255,255,255,0.08);
    color: var(--text-main);
    border: 1px solid rgba(255,255,255,0.14);
    border-radius: 8px;
    padding: 0 14px;
    font-size: 13px;
    font-weight: 600;
    font-family: inherit;
  }
  .btn-primary { background: var(--accent); color: #09090d; border: none; font-weight: 700; }
  .btn-danger { color: #f87171; border-color: rgba(248,113,113,0.4); }
  .bm-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    background: rgba(255,255,255,0.04);
    border-radius: 8px;
    padding: 9px 10px;
  }
  .bm-meta { flex: 1; min-width: 0; }
  .bm-t { font-size: 13px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .bm-u { font-size: 11px; color: #9ca3af; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
</style>
<style id="user-css">__CUSTOM_CSS__</style>
</head>
<body>
  <div class="top-title">Настройки</div>
  <div class="tabs">
    <button class="tab-btn" data-tab="appearance">Внешний вид</button>
    <button class="tab-btn" data-tab="bookmarks">Закладки и поиск</button>
    <button class="tab-btn" data-tab="privacy">Защита и система</button>
  </div>

  <div class="pane" id="pane-appearance">
    <div class="card">
      <div class="card-title">Цвета (живой предпросмотр)</div>
      <div class="swatches" id="swatches"></div>
      <input id="th-accent-hex" type="text" maxlength="7" placeholder="#06b6d4" />
      <div class="color-grid">
        <label class="color-item"><span>Акцент</span><input id="th-accent" type="color" /></label>
        <label class="color-item"><span>Фон</span><input id="th-bg" type="color" /></label>
        <label class="color-item"><span>Панели</span><input id="th-panel" type="color" /></label>
        <label class="color-item"><span>Текст</span><input id="th-text" type="color" /></label>
      </div>
    </div>

    <div class="card">
      <div class="card-title">Обои стартовой</div>
      <select id="th-wp-mode">
        <option value="gradient">Градиент</option>
        <option value="url">По ссылке (URL)</option>
        <option value="file">Из галереи телефона</option>
      </select>
      <input id="th-wp-url" type="text" placeholder="https://... (картинка или GIF)" style="display:none;" />
      <button type="button" id="th-wp-pick" class="btn" style="display:none;">Выбрать картинку из галереи</button>
      <div class="slider-row">
        <div class="slider-head"><span>Затемнение обоев</span><span class="slider-val" id="v-dim">45%</span></div>
        <input id="th-dim" type="range" min="0" max="90" />
      </div>
      <div class="slider-row">
        <div class="slider-head"><span>Размытие обоев</span><span class="slider-val" id="v-blur">0px</span></div>
        <input id="th-blur" type="range" min="0" max="24" />
      </div>
    </div>

    <div class="card">
      <div class="card-title">Шрифт, часы и форма</div>
      <select id="th-font">
        <option value="system-ui, -apple-system, sans-serif">Системный</option>
        <option value="monospace">Моноширинный</option>
        <option value="serif">С засечками (Serif)</option>
        <option value="sans-serif-condensed">Узкий (Condensed)</option>
      </select>
      <select id="th-clock">
        <option value="standard">Часы ЧЧ:ММ</option>
        <option value="seconds">Часы ЧЧ:ММ:СС</option>
        <option value="hidden">Скрыть часы</option>
      </select>
      <div class="slider-row">
        <div class="slider-head"><span>Размер текста</span><span class="slider-val" id="v-fs">14px</span></div>
        <input id="th-fs" type="range" min="11" max="20" />
      </div>
      <div class="slider-row">
        <div class="slider-head"><span>Скругление углов</span><span class="slider-val" id="v-rad">12px</span></div>
        <input id="th-rad" type="range" min="0" max="24" />
      </div>
      <div class="slider-row">
        <div class="slider-head"><span>Непрозрачность панелей</span><span class="slider-val" id="v-op">92%</span></div>
        <input id="th-op" type="range" min="25" max="100" />
      </div>
      <textarea id="th-css" placeholder="Свой CSS (необязательно)..."></textarea>
      <div class="row">
        <button type="button" id="save-theme-btn" class="btn btn-primary" style="flex:1;">Сохранить тему</button>
        <button type="button" id="reset-theme-btn" class="btn btn-danger">Сброс</button>
      </div>
    </div>
  </div>

  <div class="pane" id="pane-bookmarks">
    <div class="card">
      <div class="card-title">Поисковая система</div>
      <select id="engine-select">
        <option value="brave">Brave Search</option>
        <option value="duckduckgo">DuckDuckGo</option>
        <option value="google">Google</option>
        <option value="yandex">Яндекс</option>
      </select>
    </div>
    <div class="card">
      <div class="card-title">Закладки</div>
      <form id="add-bm-form" style="display:flex;flex-direction:column;gap:8px;">
        <input id="bm-title" type="text" placeholder="Название" required />
        <input id="bm-url" type="text" placeholder="Адрес (например, habr.com)" required />
        <button type="submit" class="btn btn-primary">+ Добавить закладку</button>
      </form>
      <div id="bm-list" style="display:flex;flex-direction:column;gap:6px;"></div>
    </div>
  </div>

  <div class="pane" id="pane-privacy">
    <div class="card">
      <div class="card-title">Система и безопасность</div>
      <button type="button" id="default-browser-btn" class="btn btn-primary">Сделать браузером по умолчанию</button>
      <button type="button" id="shield-toggle-btn" class="btn"></button>
      <button type="button" id="https-toggle-btn" class="btn"></button>
      <button type="button" id="screen-toggle-btn" class="btn"></button>
    </div>
    <div class="card">
      <div class="card-title">Криптография и целостность</div>
      <div style="font-size:12px;color:#9ca3af;line-height:1.6;">
        Хранилище: <strong style="color:#34d399;">AES-256-GCM (Android Keystore)</strong><br/>
        Песочница WebView: <strong style="color:#34d399;">File/Content Access OFF · SafeBrowsing ON</strong><br/>
        Отпечаток подписи APK: <strong style="color:var(--accent);">__CERT_FP__</strong>
      </div>
    </div>
  </div>

  <script>
    const cfg = __CONFIG_JSON__;
    const initialSection = __SECTION_JSON__;
    const colors = ['#06b6d4', '#6366f1', '#a855f7', '#ef4444', '#10b981', '#f59e0b'];

    function send(action, extra) {
      const payload = Object.assign({ action: action }, extra || {});
      if (window.AndroidBridge) {
        window.AndroidBridge.postMessage(JSON.stringify(payload));
      }
    }

    function hexToRgba(hex, alpha) {
      const clean = (hex || '#111118').replace('#', '');
      if (clean.length !== 6) return 'rgba(17,17,24,' + alpha + ')';
      const r = parseInt(clean.slice(0, 2), 16);
      const g = parseInt(clean.slice(2, 4), 16);
      const b = parseInt(clean.slice(4, 6), 16);
      return 'rgba(' + r + ',' + g + ',' + b + ',' + alpha + ')';
    }

    function openPane(name, notify) {
      document.querySelectorAll('.tab-btn').forEach(function(b) {
        b.classList.toggle('active', b.dataset.tab === name);
      });
      document.querySelectorAll('.pane').forEach(function(p) {
        p.classList.toggle('active', p.id === 'pane-' + name);
      });
      if (notify) send('set_settings_section', { section: name });
    }
    document.querySelectorAll('.tab-btn').forEach(function(b) {
      b.addEventListener('click', function() { openPane(b.dataset.tab, true); });
    });
    openPane(initialSection || 'appearance', false);

    const th = Object.assign({}, cfg.theme || {});
    let liveAccent = cfg.accent_color || '#06b6d4';

    const accentIn = document.getElementById('th-accent');
    const accentHex = document.getElementById('th-accent-hex');
    const bgIn = document.getElementById('th-bg');
    const panelIn = document.getElementById('th-panel');
    const textIn = document.getElementById('th-text');
    const wpMode = document.getElementById('th-wp-mode');
    const wpUrl = document.getElementById('th-wp-url');
    const wpPick = document.getElementById('th-wp-pick');
    const dimIn = document.getElementById('th-dim');
    const blurIn = document.getElementById('th-blur');
    const fontIn = document.getElementById('th-font');
    const clockIn = document.getElementById('th-clock');
    const fsIn = document.getElementById('th-fs');
    const radIn = document.getElementById('th-rad');
    const opIn = document.getElementById('th-op');
    const cssIn = document.getElementById('th-css');

    accentIn.value = liveAccent;
    accentHex.value = liveAccent;
    bgIn.value = th.bg_color || '#09090d';
    panelIn.value = th.panel_color || '#111118';
    textIn.value = th.text_color || '#e4e4e7';
    wpMode.value = th.wallpaper_mode || 'gradient';
    wpUrl.value = th.wallpaper_url || '';
    dimIn.value = String(th.wallpaper_dim != null ? th.wallpaper_dim : 45);
    blurIn.value = String(th.wallpaper_blur || 0);
    fontIn.value = th.font_family || 'system-ui, -apple-system, sans-serif';
    clockIn.value = th.clock_mode || 'standard';
    fsIn.value = String(th.font_size || 14);
    radIn.value = String(th.border_radius || 12);
    opIn.value = String(th.panel_opacity || 92);
    cssIn.value = th.custom_css || '';

    function applyLivePreview() {
      document.getElementById('v-dim').textContent = dimIn.value + '%';
      document.getElementById('v-blur').textContent = blurIn.value + 'px';
      document.getElementById('v-fs').textContent = fsIn.value + 'px';
      document.getElementById('v-rad').textContent = radIn.value + 'px';
      document.getElementById('v-op').textContent = opIn.value + '%';
      wpUrl.style.display = wpMode.value === 'url' ? 'block' : 'none';
      wpPick.style.display = wpMode.value === 'file' ? 'block' : 'none';

      const root = document.documentElement.style;
      root.setProperty('--accent', liveAccent);
      root.setProperty('--bg-main', bgIn.value);
      root.setProperty('--panel-bg', hexToRgba(panelIn.value, (parseInt(opIn.value, 10) || 92) / 100));
      root.setProperty('--text-main', textIn.value);
      root.setProperty('--font-main', fontIn.value);
      root.setProperty('--font-size', fsIn.value + 'px');
      root.setProperty('--radius', radIn.value + 'px');
    }
    applyLivePreview();

    const swBox = document.getElementById('swatches');
    colors.forEach(function(c) {
      const s = document.createElement('div');
      s.className = 'swatch' + (c === liveAccent ? ' active' : '');
      s.style.background = c;
      s.onclick = function() {
        liveAccent = c;
        accentIn.value = c;
        accentHex.value = c;
        applyLivePreview();
      };
      swBox.appendChild(s);
    });

    accentIn.oninput = function() { liveAccent = accentIn.value; accentHex.value = liveAccent; applyLivePreview(); };
    accentHex.oninput = function() {
      const v = accentHex.value.trim();
      if (/^#[0-9a-fA-F]{6}$/.test(v)) { liveAccent = v; accentIn.value = v; applyLivePreview(); }
    };
    [bgIn, panelIn, textIn, wpMode, dimIn, blurIn, fontIn, fsIn, radIn, opIn].forEach(function(el) {
      el.oninput = applyLivePreview;
      el.onchange = applyLivePreview;
    });

    wpPick.onclick = function() { send('pick_wallpaper'); };

    document.getElementById('save-theme-btn').onclick = function() {
      send('save_theme', {
        accent_color: liveAccent,
        theme: {
          bg_color: bgIn.value,
          panel_color: panelIn.value,
          text_color: textIn.value,
          wallpaper_mode: wpMode.value,
          wallpaper_url: wpUrl.value.trim(),
          wallpaper_dim: parseInt(dimIn.value, 10) || 0,
          wallpaper_blur: parseInt(blurIn.value, 10) || 0,
          font_family: fontIn.value,
          font_size: parseInt(fsIn.value, 10) || 14,
          border_radius: parseInt(radIn.value, 10) || 12,
          panel_opacity: parseInt(opIn.value, 10) || 92,
          clock_mode: clockIn.value,
          custom_css: cssIn.value
        }
      });
    };

    document.getElementById('reset-theme-btn').onclick = function() { send('reset_theme'); };

    const eng = document.getElementById('engine-select');
    eng.value = cfg.search_engine || 'brave';
    eng.onchange = function() { send('set_engine', { engine: eng.value }); };

    document.getElementById('add-bm-form').onsubmit = function(e) {
      e.preventDefault();
      const t = document.getElementById('bm-title').value.trim();
      const u = document.getElementById('bm-url').value.trim();
      if (t && u) send('add_bookmark', { title: t, url: u });
    };

    const bmList = document.getElementById('bm-list');
    (cfg.bookmarks || []).forEach(function(bm, idx) {
      const row = document.createElement('div');
      row.className = 'bm-row';
      const meta = document.createElement('div');
      meta.className = 'bm-meta';
      const t = document.createElement('div');
      t.className = 'bm-t';
      t.textContent = bm.title;
      const u = document.createElement('div');
      u.className = 'bm-u';
      u.textContent = bm.url;
      meta.appendChild(t);
      meta.appendChild(u);
      const del = document.createElement('button');
      del.className = 'btn btn-danger';
      del.style.height = '32px';
      del.textContent = 'x';
      del.onclick = function() { send('remove_bookmark', { index: idx }); };
      row.appendChild(meta);
      row.appendChild(del);
      bmList.appendChild(row);
    });

    document.getElementById('default-browser-btn').onclick = function() { send('set_default_browser'); };

    const shBtn = document.getElementById('shield-toggle-btn');
    shBtn.textContent = cfg.shield_enabled ? 'Shield: ВКЛЮЧЁН (нажми для откл.)' : 'Shield: ВЫКЛЮЧЕН (нажми для вкл.)';
    shBtn.onclick = function() { send('toggle_shield'); };

    const httpsBtn = document.getElementById('https-toggle-btn');
    httpsBtn.textContent = cfg.https_only ? 'HTTPS-Only режим: ВКЛ' : 'HTTPS-Only режим: ВЫКЛ';
    httpsBtn.onclick = function() { send('toggle_https_only'); };

    const scrBtn = document.getElementById('screen-toggle-btn');
    scrBtn.textContent = cfg.secure_screen ? 'Защита от скриншотов (FLAG_SECURE): ВКЛ' : 'Защита от скриншотов: ВЫКЛ';
    scrBtn.onclick = function() { send('toggle_secure_screen'); };
  </script>
</body>
</html>"""

    private const val DOWNLOADS_HTML = """<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<title>Загрузки</title>
<style>
  :root {
    --accent: __ACCENT__;
    --bg-main: __BG_COLOR__;
    --panel-bg: __PANEL_COLOR__;
    --text-main: __TEXT_COLOR__;
    --font-main: __FONT_FAMILY__;
    --font-size: __FONT_SIZE__px;
    --radius: __BORDER_RADIUS__px;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; -webkit-tap-highlight-color: transparent; }
  body {
    min-height: 100vh;
    background: var(--bg-main);
    color: var(--text-main);
    font-family: var(--font-main);
    font-size: var(--font-size);
    padding: 18px 14px 44px;
  }
  .top-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    margin-bottom: 16px;
  }
  .top-title { font-size: 22px; font-weight: 700; }
  .list { display: flex; flex-direction: column; gap: 10px; }
  .empty {
    text-align: center;
    color: #8e8ea0;
    padding: 46px 16px;
    background: var(--panel-bg);
    border: 1px dashed rgba(255,255,255,0.12);
    border-radius: var(--radius);
    font-size: 13px;
  }
  .dl-card {
    background: var(--panel-bg);
    border: 1px solid rgba(255,255,255,0.1);
    border-radius: var(--radius);
    padding: 13px;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }
  .dl-name {
    font-size: 14px;
    font-weight: 700;
    word-break: break-word;
  }
  .dl-url {
    font-size: 11px;
    color: #8e8ea0;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .dl-meta {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-size: 12px;
    color: #cbd5e1;
  }
  .st-running { color: var(--accent); font-weight: 700; }
  .st-completed { color: #34d399; font-weight: 700; }
  .st-cancelled { color: #fbbf24; font-weight: 700; }
  .st-failed { color: #f87171; font-weight: 700; }
  .prog-track {
    width: 100%;
    height: 6px;
    border-radius: 999px;
    background: rgba(255,255,255,0.1);
    overflow: hidden;
  }
  .prog-fill {
    height: 100%;
    background: var(--accent);
    border-radius: 999px;
    transition: width 0.25s ease;
  }
  .prog-fill.indet {
    width: 45%;
    animation: slide 1.1s infinite ease-in-out;
  }
  @keyframes slide {
    0% { transform: translateX(-100%); }
    100% { transform: translateX(260%); }
  }
  .actions { display: flex; gap: 8px; margin-top: 2px; }
  .btn {
    height: 36px;
    background: rgba(255,255,255,0.08);
    color: var(--text-main);
    border: 1px solid rgba(255,255,255,0.14);
    border-radius: 8px;
    padding: 0 13px;
    font-size: 12px;
    font-weight: 600;
    font-family: inherit;
  }
  .btn-primary { background: var(--accent); color: #09090d; border: none; font-weight: 700; }
  .btn-danger { color: #f87171; border-color: rgba(248,113,113,0.45); background: rgba(248,113,113,0.08); }
</style>
<style id="user-css">__CUSTOM_CSS__</style>
</head>
<body>
  <div class="top-row">
    <div class="top-title">Загрузки</div>
    <button type="button" id="clear-btn" class="btn">Очистить</button>
  </div>
  <div class="list" id="dl-list"></div>

  <script>
    let items = __DOWNLOADS_JSON__;

    function send(action, extra) {
      const payload = Object.assign({ action: action }, extra || {});
      if (window.AndroidBridge) {
        window.AndroidBridge.postMessage(JSON.stringify(payload));
      }
    }

    function fmtBytes(b) {
      if (b == null || b < 0) return '';
      if (b < 1024) return b + ' Б';
      if (b < 1024 * 1024) return (b / 1024).toFixed(1) + ' КБ';
      if (b < 1024 * 1024 * 1024) return (b / (1024 * 1024)).toFixed(1) + ' МБ';
      return (b / (1024 * 1024 * 1024)).toFixed(2) + ' ГБ';
    }

    function renderList(list) {
      items = list || [];
      const box = document.getElementById('dl-list');
      box.innerHTML = '';
      if (!items.length) {
        const empty = document.createElement('div');
        empty.className = 'empty';
        empty.textContent = 'Загрузок пока нет. Скачанные файлы появятся здесь.';
        box.appendChild(empty);
        return;
      }

      items.forEach(function(dl) {
        const card = document.createElement('div');
        card.className = 'dl-card';

        const name = document.createElement('div');
        name.className = 'dl-name';
        name.textContent = dl.file_name || 'Файл';
        card.appendChild(name);

        const url = document.createElement('div');
        url.className = 'dl-url';
        url.textContent = dl.url || '';
        card.appendChild(url);

        const isActive = dl.status === 'running' || dl.status === 'paused';
        const meta = document.createElement('div');
        meta.className = 'dl-meta';

        const st = document.createElement('span');
        if (dl.status === 'running') { st.className = 'st-running'; st.textContent = 'Загрузка...'; }
        else if (dl.status === 'paused') { st.className = 'st-cancelled'; st.textContent = 'Пауза'; }
        else if (dl.status === 'completed') { st.className = 'st-completed'; st.textContent = 'Готово'; }
        else if (dl.status === 'cancelled') { st.className = 'st-cancelled'; st.textContent = 'Отменено'; }
        else { st.className = 'st-failed'; st.textContent = 'Ошибка'; }

        const sz = document.createElement('span');
        const hasTotal = dl.total_bytes > 0;
        const pct = hasTotal ? Math.min(100, Math.round((dl.downloaded_bytes * 100) / dl.total_bytes)) : -1;
        if (isActive && hasTotal) {
          sz.textContent = fmtBytes(dl.downloaded_bytes) + ' / ' + fmtBytes(dl.total_bytes) + ' (' + pct + '%)';
        } else if (isActive && dl.downloaded_bytes > 0) {
          sz.textContent = fmtBytes(dl.downloaded_bytes);
        } else if (dl.status === 'completed' && hasTotal) {
          sz.textContent = fmtBytes(dl.total_bytes);
        }
        meta.appendChild(st);
        meta.appendChild(sz);
        card.appendChild(meta);

        if (isActive) {
          const track = document.createElement('div');
          track.className = 'prog-track';
          const fill = document.createElement('div');
          fill.className = 'prog-fill' + (hasTotal ? '' : ' indet');
          if (hasTotal) fill.style.width = pct + '%';
          track.appendChild(fill);
          card.appendChild(track);
        }

        const actions = document.createElement('div');
        actions.className = 'actions';
        if (isActive) {
          const cancelBtn = document.createElement('button');
          cancelBtn.className = 'btn btn-danger';
          cancelBtn.style.flex = '1';
          cancelBtn.textContent = 'Отменить загрузку';
          cancelBtn.onclick = function() { send('cancel_download', { id: dl.id }); };
          actions.appendChild(cancelBtn);
        } else {
          if (dl.status === 'completed') {
            const openBtn = document.createElement('button');
            openBtn.className = 'btn btn-primary';
            openBtn.style.flex = '1';
            openBtn.textContent = 'Открыть';
            openBtn.onclick = function() { send('open_download', { id: dl.id }); };
            actions.appendChild(openBtn);
          } else {
            const retryBtn = document.createElement('button');
            retryBtn.className = 'btn';
            retryBtn.style.flex = '1';
            retryBtn.textContent = 'Повторить';
            retryBtn.onclick = function() { send('retry_download', { id: dl.id }); };
            actions.appendChild(retryBtn);
          }
          const delBtn = document.createElement('button');
          delBtn.className = 'btn btn-danger';
          delBtn.textContent = 'x';
          delBtn.onclick = function() { send('remove_download', { id: dl.id }); };
          actions.appendChild(delBtn);
        }
        card.appendChild(actions);
        box.appendChild(card);
      });
    }

    window.updateDownloads = function(list) { renderList(list); };
    document.getElementById('clear-btn').onclick = function() { send('clear_downloads'); };

    renderList(items);
    setInterval(function() { send('refresh_downloads'); }, 1000);
  </script>
</body>
</html>"""
}