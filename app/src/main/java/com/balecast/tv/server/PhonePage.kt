package com.balecast.tv.server

object PhonePage {
    val HTML: String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover" />
  <title>BaleCast TV</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body {
      margin: 0; font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Noto Sans SC", sans-serif;
      background: #0b0d12; color: #f4f7fb; min-height: 100vh;
    }
    main { max-width: 560px; margin: 0 auto; padding: 24px 18px 40px; }
    h1 { margin: 0 0 6px; font-size: 28px; }
    .sub { color: #3ddc97; margin-bottom: 18px; }
    .card { background: #151922; border-radius: 16px; padding: 16px; margin-bottom: 14px; }
    label { display: block; color: #9aa6b8; font-size: 13px; margin-bottom: 6px; }
    input, textarea {
      width: 100%; border: 0; border-radius: 12px; padding: 12px 14px; font-size: 16px;
      background: #1c2230; color: #f4f7fb; outline: none;
    }
    textarea { min-height: 92px; resize: vertical; }
    button {
      width: 100%; border: 0; border-radius: 12px; padding: 14px; font-size: 17px; font-weight: 700;
      background: #3ddc97; color: #0b0d12; margin-top: 12px;
    }
    .row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
    .row button { margin-top: 0; background: #1c2230; color: #f4f7fb; }
    .status { font-size: 15px; color: #9aa6b8; }
    .status b { color: #5ce1ff; }
    .item { padding: 12px 0; border-bottom: 1px solid #1c2230; }
    .item:last-child { border-bottom: 0; }
    .item .actions { display: grid; grid-template-columns: 1fr auto; gap: 8px; margin-top: 8px; }
    .item button { margin-top: 0; background: #1c2230; color: #f4f7fb; }
    .item button.del { width: auto; min-width: 76px; padding: 12px 14px; background: #3a1d24; color: #ffb4b4; }
    .progress { color: #3ddc97; font-size: 13px; margin-top: 4px; }
    .muted { color: #9aa6b8; font-size: 13px; word-break: break-all; }
    .historyHead { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
    .historyHead button { width: auto; margin-top: 0; padding: 8px 12px; font-size: 14px; background: #1c2230; color: #f4f7fb; }
    .err { color: #ff6b6b; margin-top: 8px; min-height: 20px; }
    .eps { display: none; }
    .eps.show { display: block; }
    .epgrid { display: grid; grid-template-columns: repeat(6, 1fr); gap: 8px; margin-top: 12px; }
    .epgrid button { margin: 0; padding: 10px 0; background: #1c2230; color: #f4f7fb; font-size: 15px; }
    .epgrid button.cur { background: #3ddc97; color: #0b0d12; }
    .srcgrid { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; }
    .srcgrid button { width: auto; margin: 0; padding: 10px 12px; background: #1c2230; color: #f4f7fb; font-size: 14px; }
    .srcgrid button.cur { background: #3ddc97; color: #0b0d12; }
    .srcgrid button.bad { opacity: 0.55; }
  </style>
</head>
<body>
  <main>
    <h1>BaleCast TV</h1>
    <div class="sub">把视频网页推到电视，无广告纯净播放</div>
    <div class="card">
      <label>视频网页或直链</label>
      <textarea id="url" placeholder="粘贴小宝影院 / 欧乐影院页面，或 .m3u8 / .mp4 直链"></textarea>
      <label style="margin-top:12px">标题（可选）</label>
      <input id="title" placeholder="例如：流浪地球" />
      <button id="playBtn">推送到电视播放</button>
      <div class="err" id="err"></div>
    </div>
    <div class="card">
      <div class="status">电视状态：<b id="statusText">读取中…</b></div>
      <div class="muted" id="nowPlaying"></div>
      <div class="row" style="margin-top:12px">
        <button data-act="playpause">播放 / 暂停</button>
        <button data-act="stop">停止</button>
        <button data-act="seek_back">后退 15 秒</button>
        <button data-act="seek_forward">前进 15 秒</button>
      </div>
    </div>
    <div class="card eps" id="sourceCard">
      <div class="status">播放线路</div>
      <div class="srcgrid" id="sources"></div>
    </div>
    <div class="card eps" id="episodeCard">
      <div class="status">选集列表</div>
      <div class="epgrid" id="episodes"></div>
    </div>
    <div class="card">
      <div class="historyHead">
        <div class="status">最近播放</div>
        <button id="clearHistoryBtn">清空记录</button>
      </div>
      <div id="history"></div>
    </div>
  </main>
  <script>
    const statusMap = { idle: "空闲", sniffing: "正在解析视频流", playing: "播放中", error: "出错" };
    async function refresh() {
      try {
        const s = await fetch("/api/status").then(r => r.json());
        document.getElementById("statusText").textContent = statusMap[s.status] || s.status;
        document.getElementById("nowPlaying").textContent = (s.status === "error")
          ? (s.message || s.title || s.url || "")
          : ([s.title || s.url || s.message || "", s.sourceName, s.resolution].filter(Boolean).join(" · "));
        const sourceCard = document.getElementById("sourceCard");
        const sourceGrid = document.getElementById("sources");
        const sources = s.sources || [];
        if (sources.length > 1) {
          sourceCard.classList.add("show");
          sourceGrid.innerHTML = sources.map(src => {
            const badge = src.playable ? (src.quality || "可播放") : "不可用";
            const cls = ((src.current ? "cur" : "") + (src.playable ? "" : " bad")).trim();
            return '<button class="' + cls + '" data-url="' + encodeURIComponent(src.url) +
              '" data-playable="' + (src.playable ? "1" : "0") + '">' +
              escapeHtml((src.name || "线路") + " · " + badge) + "</button>";
          }).join("");
          sourceGrid.querySelectorAll("button[data-url]").forEach(btn => {
            btn.onclick = () => {
              if (btn.dataset.playable !== "1") return;
              push(decodeURIComponent(btn.dataset.url), "", true);
            };
          });
        } else {
          sourceCard.classList.remove("show");
          sourceGrid.innerHTML = "";
        }
        const card = document.getElementById("episodeCard");
        const grid = document.getElementById("episodes");
        const eps = s.episodes || [];
        if (eps.length > 1) {
          card.classList.add("show");
          grid.innerHTML = eps.map((ep, idx) =>
            '<button class="' + ((ep.current || idx === s.currentEpisodeIndex) ? "cur" : "") +
            '" data-url="' + encodeURIComponent(ep.url) + '">' + escapeHtml(ep.title || String(idx + 1)) + "</button>"
          ).join("");
          grid.querySelectorAll("button[data-url]").forEach(btn => {
            btn.onclick = () => push(decodeURIComponent(btn.dataset.url), "");
          });
        } else {
          card.classList.remove("show");
          grid.innerHTML = "";
        }
      } catch (e) {}
      try {
        const h = await fetch("/api/history").then(r => r.json());
        const box = document.getElementById("history");
        if (!h.items || !h.items.length) {
          box.innerHTML = '<div class="muted" style="margin-top:10px">暂无记录</div>';
        } else {
          box.innerHTML = h.items.map(it => {
            const progress = progressText(it);
            return '<div class="item"><div>' + escapeHtml(it.title || "未命名") + '</div>' +
              (progress ? '<div class="progress">' + escapeHtml(progress) + '</div>' : '') +
              '<div class="actions">' +
              '<button data-url="' + encodeURIComponent(it.url) + '" data-title="' + encodeURIComponent(it.customTitle ? (it.title || "") : "") + '">再次播放</button>' +
              '<button class="del" data-del="' + encodeURIComponent(it.url) + '">删除</button>' +
              '</div></div>';
          }).join("");
          box.querySelectorAll("button[data-url]").forEach(btn => {
            btn.onclick = () => push(decodeURIComponent(btn.dataset.url), decodeURIComponent(btn.dataset.title || ""));
          });
          box.querySelectorAll("button[data-del]").forEach(btn => {
            btn.onclick = () => deleteHistory(decodeURIComponent(btn.dataset.del));
          });
        }
      } catch (e) {}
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
    function progressText(it) {
      const pos = it.positionMs || 0;
      const dur = it.durationMs || 0;
      const label = (it.episodeLabel || "").trim();
      let progress = "";
      if (pos >= 5000 && !(dur > 0 && ((dur - pos) < 15000 || (pos / dur) >= 0.96))) {
        progress = dur > 0 ? (formatTime(pos) + " / " + formatTime(dur)) : formatTime(pos);
      }
      if (label && progress) return "看到 " + label + " · " + progress;
      if (label) return "看到 " + label;
      return progress ? ("已看 " + progress) : "";
    }
    async function deleteHistory(url) {
      await fetch("/api/history/delete", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ url })
      });
      refresh();
    }
    async function push(url, title, forceSource) {
      document.getElementById("err").textContent = "";
      const res = await fetch("/api/play", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ url, title, forceSource: !!forceSource })
      });
      const data = await res.json();
      if (!data.ok) document.getElementById("err").textContent = data.error || "推送失败";
      refresh();
    }
    document.getElementById("playBtn").onclick = () => {
      const url = document.getElementById("url").value.trim();
      const title = document.getElementById("title").value.trim();
      if (!url) { document.getElementById("err").textContent = "请先粘贴链接"; return; }
      push(url, title);
    };
    document.getElementById("clearHistoryBtn").onclick = async () => {
      await fetch("/api/history/clear", { method: "POST" });
      refresh();
    };
    document.querySelectorAll("button[data-act]").forEach(btn => {
      btn.onclick = async () => {
        await fetch("/api/control", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ action: btn.dataset.act })
        });
        refresh();
      };
    });
    refresh();
    setInterval(refresh, 1200);
  </script>
</body>
</html>
    """.trimIndent()

    fun playAcceptedPage(title: String, url: String): String {
        val safeTitle = escape(title.ifBlank { "正在播放" })
        val safeUrl = escape(url)
        return """
            <!DOCTYPE html>
            <html lang="zh-CN"><head><meta charset="utf-8"/>
            <meta name="viewport" content="width=device-width, initial-scale=1"/>
            <title>已推送到电视</title>
            <style>body{font-family:sans-serif;background:#0b0d12;color:#f4f7fb;padding:24px} a{color:#3ddc97}</style>
            </head><body>
            <h2>已推送到电视</h2>
            <p>$safeTitle</p>
            <p>$safeUrl</p>
            <p><a href="/">返回控制页</a></p>
            </body></html>
        """.trimIndent()
    }

    private fun escape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
