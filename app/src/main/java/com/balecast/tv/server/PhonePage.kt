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
${PhonePageAssets.CSS}
  </style>
</head>
<body>
  <main>
    <div class="top">
      <div class="brand">
        <img src="${PhoneLogo.DATA_URI}" alt="" />
        <span id="appName">${escape(dict.getValue("appName"))}</span>
      </div>
      <select class="lang" id="langSelect" aria-label="${escape(dict.getValue("language"))}"></select>
    </div>
    <div class="card">
      <textarea id="url" rows="3" placeholder="${escape(dict.getValue("pastePlaceholder"))}" autocomplete="off"></textarea>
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
${PhonePageAssets.script(language)}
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
