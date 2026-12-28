package com.balecast.tv.server

object PhonePage {
    fun html(language: SupportedLanguage = SupportedLanguage.EN): String {
        val dict = WebI18n.dictionary(language)
        return """
<!DOCTYPE html>
<html lang="${language.htmlLang}">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover" />
  <title>${escape(dict.getValue("appName"))}</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    button, input, select { font-family: inherit; }
    body {
      margin: 0; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Noto Sans SC", "Hiragino Sans", "Noto Sans KR", sans-serif;
      background: #0b0d12; color: #f4f7fb; min-height: 100vh;
    }
    main { max-width: 560px; margin: 0 auto; padding: 18px 16px 40px; }
    .top { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 16px; }
    .brand { display: flex; align-items: center; gap: 8px; font-size: 20px; font-weight: 700; }
    .brand svg { width: 22px; height: 22px; }
    .lang {
      appearance: none; border: 0; border-radius: 999px; background: #1c2230; color: #f4f7fb;
      padding: 8px 28px 8px 12px; font-size: 13px; background-image: linear-gradient(45deg, transparent 50%, #9ba4b5 50%), linear-gradient(135deg, #9ba4b5 50%, transparent 50%);
      background-position: calc(100% - 14px) 14px, calc(100% - 9px) 14px; background-size: 5px 5px, 5px 5px; background-repeat: no-repeat;
    }
    .card { background: #151922; border-radius: 18px; padding: 14px; margin-bottom: 18px; }
    .urlwrap { position: relative; }
    input {
      width: 100%; border: 0; border-radius: 14px; padding: 13px 44px 13px 14px; font-size: 16px;
      background: #1c2230; color: #f4f7fb; outline: none;
    }
    #title { margin-top: 10px; padding-right: 14px; }
    .paste {
      position: absolute; right: 8px; top: 50%; transform: translateY(-50%);
      width: 32px; height: 32px; border: 0; border-radius: 10px; background: transparent; color: #9ba4b5; padding: 0;
    }
    .paste svg { width: 18px; height: 18px; }
    #playBtn {
      width: 100%; border: 0; border-radius: 14px; padding: 14px; font-size: 17px; font-weight: 700; margin-top: 12px;
      background: #3ddc97; color: #0b0d12;
    }
    #playBtn:disabled { background: #1c2230; color: #667085; }
    .err { color: #ff6b6b; margin-top: 8px; min-height: 0; font-size: 13px; }
    .err:empty { display: none; margin: 0; }
    .playHead { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 12px; }
    .playTitle { font-size: 18px; font-weight: 700; }
    .pill {
      display: inline-flex; align-items: center; gap: 6px; border-radius: 999px; padding: 4px 10px;
      background: #1c2230; color: #3ddc97; font-size: 12px; font-weight: 700;
    }
    .pill i { width: 7px; height: 7px; border-radius: 50%; background: #3ddc97; display: inline-block; }
    .sectionLabel { color: #9ba4b5; font-size: 13px; margin: 4px 0 8px; }
    .srcgrid { display: flex; flex-wrap: wrap; gap: 8px; }
    .srcgrid button, .epgrid button {
      width: auto; margin: 0; border: 1px solid transparent; border-radius: 999px; padding: 8px 12px;
      background: #1c2230; color: #f4f7fb; font-size: 13px; font-weight: 600;
    }
    .srcgrid button.cur, .epgrid button.cur { background: transparent; color: #3ddc97; border-color: #3ddc97; }
    .srcgrid button.bad { opacity: 0.55; }
    .epgrid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
    .epgrid button { width: 100%; border-radius: 12px; padding: 10px 0; }
    h2 { margin: 8px 0 12px; font-size: 22px; }
    .hist { display: flex; align-items: stretch; gap: 10px; margin-bottom: 10px; }
    .histCard {
      flex: 1; background: #151922; border-radius: 16px; padding: 14px 16px; min-height: 72px;
      display: flex; flex-direction: column; justify-content: center;
    }
    .histCard .t { font-size: 16px; font-weight: 700; }
    .histCard .p { color: #9ba4b5; font-size: 13px; margin-top: 4px; }
    .histDel {
      width: 72px; min-height: 72px; border: 0; border-radius: 16px; background: #151922; color: #9ba4b5;
      display: flex; align-items: center; justify-content: center; padding: 0;
    }
    .histDel svg { width: 20px; height: 20px; }
    .empty { color: #667085; font-size: 14px; padding: 8px 2px 4px; }
    .hidden { display: none !important; }
  </style>
</head>
<body>
  <main>
    <div class="top">
      <div class="brand">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path fill="#3ddc97" d="M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zm6 4v8l6-4-6-4z"/></svg>
        <span id="appName">${escape(dict.getValue("appName"))}</span>
      </div>
      <select class="lang" id="langSelect" aria-label="${escape(dict.getValue("language"))}"></select>
    </div>
    <div class="card">
      <div class="urlwrap">
        <input id="url" placeholder="${escape(dict.getValue("pastePlaceholder"))}" autocomplete="off" />
        <button class="paste" id="pasteBtn" type="button" aria-label="${escape(dict.getValue("paste"))}">
          <svg viewBox="0 0 24 24"><path fill="currentColor" d="M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z"/></svg>
        </button>
      </div>
      <input id="title" placeholder="${escape(dict.getValue("titleOptional"))}" />
      <button id="playBtn" disabled>${escape(dict.getValue("pushPlay"))}</button>
      <div class="err" id="err"></div>
    </div>
    <div class="card hidden" id="playingCard">
      <div class="playHead">
        <div class="playTitle" id="nowTitle"></div>
        <div class="pill" id="playState"><i></i><span id="playStateText"></span></div>
      </div>
      <div id="sourceBlock" class="hidden">
        <div class="sectionLabel" id="sourceLabel">${escape(dict.getValue("sources"))}</div>
        <div class="srcgrid" id="sources"></div>
      </div>
      <div id="episodeBlock" class="hidden">
        <div class="sectionLabel" id="episodeLabel">${escape(dict.getValue("episodes"))}</div>
        <div class="epgrid" id="episodes"></div>
      </div>
    </div>
    <h2 id="recentTitle">${escape(dict.getValue("recent"))}</h2>
    <div id="history"></div>
  </main>
  <script>
    const I18N = ${WebI18n.dictionariesJson()};
    const LANGS = ${WebI18n.languagesJson()};
    const STORE_KEY = "${WebI18n.STORAGE_KEY}";
    let lang = detectLang();
    let lastStatus = "";
    let lastHistory = "";

    function detectLang() {
      try {
        const saved = localStorage.getItem(STORE_KEY);
        if (saved && I18N[saved]) return saved;
      } catch (e) {}
      const nav = String(navigator.language || navigator.userLanguage || "en").toLowerCase();
      if (nav.startsWith("zh")) return "zh";
      if (nav.startsWith("ja")) return "ja";
      if (nav.startsWith("ko")) return "ko";
      if (nav.startsWith("es")) return "es";
      if (nav.startsWith("en")) return "en";
      return "${language.code}";
    }
    function t(key) {
      return (I18N[lang] && I18N[lang][key]) || (I18N.en && I18N.en[key]) || key;
    }
    function applyLang() {
      document.documentElement.lang = lang === "zh" ? "zh-CN" : lang;
      document.getElementById("appName").textContent = t("appName");
      document.getElementById("url").placeholder = t("pastePlaceholder");
      document.getElementById("title").placeholder = t("titleOptional");
      document.getElementById("playBtn").textContent = t("pushPlay");
      document.getElementById("sourceLabel").textContent = t("sources");
      document.getElementById("episodeLabel").textContent = t("episodes");
      document.getElementById("recentTitle").textContent = t("recent");
      document.getElementById("pasteBtn").setAttribute("aria-label", t("paste"));
      const select = document.getElementById("langSelect");
      select.innerHTML = LANGS.map(item => '<option value="' + item.code + '"' + (item.code === lang ? " selected" : "") + ">" + item.name + "</option>").join("");
      lastStatus = "";
      lastHistory = "";
    }
    function api(path, options) {
      const opts = options || {};
      const headers = Object.assign({ "X-BaleCast-Lang": lang, "Accept-Language": lang }, opts.headers || {});
      const join = path.indexOf("?") >= 0 ? "&" : "?";
      return fetch(path + join + "lang=" + encodeURIComponent(lang), Object.assign({}, opts, { headers }));
    }
    function syncPlayEnabled() {
      const url = document.getElementById("url").value.trim();
      document.getElementById("playBtn").disabled = !url;
    }
    async function refresh() {
      try {
        const statusText = await api("/api/status").then(r => r.text());
        if (statusText !== lastStatus) {
          lastStatus = statusText;
          renderStatus(JSON.parse(statusText));
        }
      } catch (e) {}
      try {
        const historyText = await api("/api/history").then(r => r.text());
        if (historyText !== lastHistory) {
          lastHistory = historyText;
          renderHistory(JSON.parse(historyText));
        }
      } catch (e) {}
    }
    function renderStatus(s) {
      const card = document.getElementById("playingCard");
      const active = s.status === "playing";
      card.classList.toggle("hidden", !active);
      if (!active) return;
      document.getElementById("nowTitle").textContent = playingTitle(s);
      document.getElementById("playStateText").textContent = s.playing ? t("playing") : t("paused");
      const sources = s.sources || [];
      const sourceBlock = document.getElementById("sourceBlock");
      const sourceGrid = document.getElementById("sources");
      if (sources.length > 0) {
        sourceBlock.classList.remove("hidden");
        sourceGrid.innerHTML = sources.map((src, idx) => {
          const cls = ((src.current ? "cur" : "") + (src.playable ? "" : " bad")).trim();
          return '<button class="' + cls + '" data-url="' + encodeURIComponent(src.url) +
            '" data-playable="' + (src.playable ? "1" : "0") + '">' + escapeHtml(sourceText(src, idx)) + "</button>";
        }).join("");
        sourceGrid.querySelectorAll("button[data-url]").forEach(btn => {
          btn.onclick = () => {
            if (btn.dataset.playable !== "1") return;
            push(decodeURIComponent(btn.dataset.url), "", true);
          };
        });
      } else {
        sourceBlock.classList.add("hidden");
        sourceGrid.innerHTML = "";
      }
      const eps = s.episodes || [];
      const episodeBlock = document.getElementById("episodeBlock");
      const grid = document.getElementById("episodes");
      if (eps.length > 1) {
        episodeBlock.classList.remove("hidden");
        grid.innerHTML = eps.map((ep, idx) =>
          '<button class="' + ((ep.current || idx === s.currentEpisodeIndex) ? "cur" : "") +
          '" data-url="' + encodeURIComponent(ep.url) + '">' + escapeHtml(ep.title || String(idx + 1)) + "</button>"
        ).join("");
        grid.querySelectorAll("button[data-url]").forEach(btn => {
          btn.onclick = () => push(decodeURIComponent(btn.dataset.url), "");
        });
      } else {
        episodeBlock.classList.add("hidden");
        grid.innerHTML = "";
      }
    }
    function renderHistory(h) {
      const box = document.getElementById("history");
      if (!h.items || !h.items.length) {
        box.innerHTML = '<div class="empty">' + escapeHtml(t("emptyHistory")) + "</div>";
        return;
      }
      box.innerHTML = h.items.map(it => {
        const progress = progressText(it);
        return '<div class="hist">' +
          '<div class="histCard" data-url="' + encodeURIComponent(it.url) + '" data-title="' + encodeURIComponent(it.customTitle ? (it.title || "") : "") + '">' +
          '<div class="t">' + escapeHtml(it.title || t("untitled")) + "</div>" +
          (progress ? '<div class="p">' + escapeHtml(progress) + "</div>" : "") +
          "</div>" +
          '<button class="histDel" data-del="' + encodeURIComponent(it.url) + '" aria-label="' + escapeHtml(t("delete")) + '">' +
          '<svg viewBox="0 0 24 24"><path fill="currentColor" d="M9 3h6l1 2h4v2H4V5h4l1-2zm1 6h2v9h-2V9zm4 0h2v9h-2V9zM7 9h2v9H7V9zm-1 12c-1.1 0-2-.9-2-2V8h16v11c0 1.1-.9 2-2 2H6z"/></svg>' +
          "</button></div>";
      }).join("");
      box.querySelectorAll(".histCard").forEach(card => {
        card.onclick = () => push(decodeURIComponent(card.dataset.url), decodeURIComponent(card.dataset.title || ""));
      });
      box.querySelectorAll("button[data-del]").forEach(btn => {
        btn.onclick = (ev) => { ev.stopPropagation(); deleteHistory(decodeURIComponent(btn.dataset.del)); };
      });
    }
    function playingTitle(s) {
      const title = s.title || t("untitled");
      const current = (s.episodes || []).find(ep => ep.current) || (s.episodes || [])[s.currentEpisodeIndex];
      const label = current && current.title ? current.title : "";
      if (label && title.indexOf(label) < 0) return title + " · " + label;
      return title;
    }
    function sourceText(src, idx) {
      const raw = String(src.name || "").trim();
      const generic = /^(?:线路|默认线路|source|fuente|ソース|소스)\s*(\d+)?$/i.exec(raw);
      const name = (!raw || generic) ? (t("sourcePrefix") + " " + ((generic && generic[1]) || (idx + 1))) : raw;
      const quality = src.playable ? (src.quality || t("playable")) : t("unavailable");
      return name + " · " + quality;
    }
    function escapeHtml(s) {
      return String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
    }
    function formatTime(ms) {
      const total = Math.max(0, Math.floor((ms || 0) / 1000));
      const h = Math.floor(total / 3600);
      const m = Math.floor((total % 3600) / 60);
      const s = total % 60;
      const pad = n => (n < 10 ? "0" : "") + n;
      return h > 0 ? (h + ":" + pad(m) + ":" + pad(s)) : (pad(m) + ":" + pad(s));
    }
    function isFinished(pos, dur) {
      if (!(dur > 0)) return false;
      return (dur - pos) < 15000 || (pos / dur) >= 0.96;
    }
    function progressText(it) {
      const pos = it.positionMs || 0;
      const dur = it.durationMs || 0;
      const label = (it.episodeLabel || "").trim();
      let progress = "";
      if (dur > 0 && isFinished(pos, dur)) progress = t("finished");
      else if (pos >= 5000) progress = dur > 0 ? (formatTime(pos) + " / " + formatTime(dur)) : formatTime(pos);
      if (label && progress) return label + " · " + progress;
      if (label) return label;
      return progress;
    }
    async function deleteHistory(url) {
      await api("/api/history/delete", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ url })
      });
      lastHistory = "";
      refresh();
    }
    async function push(url, title, forceSource) {
      document.getElementById("err").textContent = "";
      try {
        const res = await api("/api/play", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ url, title, forceSource: !!forceSource })
        });
        const data = await res.json();
        if (!data.ok) document.getElementById("err").textContent = data.error || t("errorPushFailed");
      } catch (e) {
        document.getElementById("err").textContent = t("errorPushFailed");
      }
      lastStatus = "";
      refresh();
    }
    document.getElementById("url").addEventListener("input", syncPlayEnabled);
    document.getElementById("playBtn").onclick = () => {
      const url = document.getElementById("url").value.trim();
      const title = document.getElementById("title").value.trim();
      if (!url) { document.getElementById("err").textContent = t("errorPasteFirst"); return; }
      push(url, title);
    };
    document.getElementById("pasteBtn").onclick = async () => {
      try {
        const text = await navigator.clipboard.readText();
        if (text) {
          document.getElementById("url").value = text.trim();
          syncPlayEnabled();
        }
      } catch (e) {}
    };
    document.getElementById("langSelect").onchange = (ev) => {
      lang = ev.target.value;
      try { localStorage.setItem(STORE_KEY, lang); } catch (e) {}
      applyLang();
      refresh();
    };
    applyLang();
    syncPlayEnabled();
    refresh();
    setInterval(refresh, 1600);
  </script>
</body>
</html>
        """.trimIndent()
    }

    val HTML: String get() = html(SupportedLanguage.EN)

    fun playAcceptedPage(language: SupportedLanguage, title: String, url: String, heading: String? = null): String {
        val dict = WebI18n.dictionary(language)
        val safeTitle = escape(title.ifBlank { dict.getValue("resolving") })
        val safeUrl = escape(url)
        val safeHeading = escape(heading ?: dict.getValue("playAccepted"))
        return """
            <!DOCTYPE html>
            <html lang="${language.htmlLang}"><head><meta charset="utf-8"/>
            <meta name="viewport" content="width=device-width, initial-scale=1"/>
            <title>$safeHeading</title>
            <style>body{font-family:sans-serif;background:#0b0d12;color:#f4f7fb;padding:24px} a{color:#3ddc97}</style>
            </head><body>
            <h2>$safeHeading</h2>
            <p>$safeTitle</p>
            <p>$safeUrl</p>
            <p><a href="/">${escape(dict.getValue("backToControl"))}</a></p>
            </body></html>
        """.trimIndent()
    }

    private fun escape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
