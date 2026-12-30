package com.balecast.tv.extract

import com.balecast.tv.server.EpisodeItem
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class OnclickEpisode(
    val slug: String,
    val title: String,
    val functionName: String,
    val active: Boolean
)

data class OnclickEpisodePlan(
    val playlist: EpisodePlaylist,
    val apiUrl: String,
    val slug: String,
    val pageUrl: String,
    val functionName: String
)

object OnclickEpisodeExtractor {
    const val HASH_KEY = "balecast_ep"

    val SLUG_ATTRIBUTES = listOf(
        "ep_slug", "data-ep", "data-slug", "data-episode", "data-id", "data-vid", "data-key", "slug"
    )

    private val onclickCall = Regex(
        """onclick\s*=\s*(?:"([^"]*)"|'([^']*)')""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val fnCall = Regex(
        """([A-Za-z_$][\w$]*)\s*\(\s*['"]([^'"]+)['"](?:\s*,\s*['"]([^'"]*)['"])?"""
    )
    private val thisCall = Regex(
        """([A-Za-z_$][\w$]*)\s*\(\s*this\b"""
    )
    private val classAttr = Regex("""class\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val activeClass = Regex("""(?:^|\s)(?:active|current|on|selected|cur)(?:\s|$)""", RegexOption.IGNORE_CASE)
    private val scriptBlock = Regex(
        """<script\b[^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val htmlTag = Regex("<[^>]+>")
    private val whitespace = Regex("\\s+")
    private val tagName = Regex("""^<\s*([A-Za-z][\w:-]*)""")
    private val concatOpen = Regex(
        """(?:(?:\$|jQuery)\s*\.\s*(?:getJSON|get|post|ajax)|axios\s*\.\s*(?:get|post|put)|open|fetch)\s*\(\s*(?:\{[\s\S]*?url\s*:\s*)?(?:['"](?:GET|POST)['"]\s*,\s*)?['"]([^'"]+)['"]\s*\+\s*[A-Za-z_$][\w$]*""",
        RegexOption.IGNORE_CASE
    )
    private val concatPlain = Regex("""['"]([^'"]+)['"]\s*\+\s*[A-Za-z_$][\w$]*""")
    private val templatePrefixRegex = Regex("""`([^`$]*)\$\{[A-Za-z_$][\w$]*\}[^`]*`""")
    private val getAttributeRead = Regex("""getAttribute\s*\(\s*['"]([^'"]+)['"]\s*\)""", RegexOption.IGNORE_CASE)
    private val jqueryAttrRead = Regex("""\.attr\s*\(\s*['"]([^'"]+)['"]\s*\)""", RegexOption.IGNORE_CASE)
    private val datasetRead = Regex("""\.dataset\.([A-Za-z_$][\w$]*)""")
    private val helperCall = Regex("""(?:^|[^\w$.])([A-Za-z_$][\w$]*)\s*\(""")
    private val trailingNumber = Regex("""(\d+)$""")
    private val leadingNumber = Regex("""^(\d+)""")
    private val anyNumber = Regex("""(\d+)""")
    private val functionStart = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private val topLevelCall = java.util.concurrent.ConcurrentHashMap<String, Regex>()

    fun slugOf(url: String): String {
        val hash = url.substringAfter('#', missingDelimiterValue = "")
        val query = url.substringBefore('#').substringAfter('?', missingDelimiterValue = "")
        slugFromPairs(hash)?.let { return it }
        slugFromPairs(query)?.let { return it }
        return ""
    }

    fun canonicalUrl(pageUrl: String, slug: String): String {
        val base = pageUrl.trim().substringBefore('#').trimEnd('/')
        return if (slug.isBlank()) base else "$base#$HASH_KEY=$slug"
    }

    fun fetchUrl(url: String): String = url.trim().substringBefore('#')

    fun extract(html: String, pageUrl: String, requestUrl: String = pageUrl): EpisodePlaylist {
        val resolved = resolvePlaylist(html, pageUrl, requestUrl) ?: return EpisodePlaylist()
        return resolved.playlist
    }

    fun resolve(html: String, pageUrl: String, requestUrl: String = pageUrl): OnclickEpisodePlan? {
        val resolved = resolvePlaylist(html, pageUrl, requestUrl) ?: return null
        val current = resolved.episodes[resolved.currentIndex]
        val apiPath = apiUrlForSlug(html, resolved.functionName, current.slug) ?: return null
        return OnclickEpisodePlan(
            playlist = resolved.playlist,
            apiUrl = absolutize(apiPath, pageUrl),
            slug = current.slug,
            pageUrl = canonicalUrl(pageUrl, current.slug),
            functionName = resolved.functionName
        )
    }

    fun apiUrlFor(html: String, pageUrl: String, requestUrl: String = pageUrl): String? {
        return resolve(html, pageUrl, requestUrl)?.apiUrl
    }

    fun episodeClickJs(slug: String): String {
        val escaped = slug.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "").replace("\r", "")
        val attrs = SLUG_ATTRIBUTES.joinToString(",") { "'$it'" }
        return """
            (function(){
              try {
                var slug = '$escaped';
                if (!slug) return '0';
                var attrs = [$attrs];
                function clickNode(node) {
                  if (!node) return false;
                  try { node.click(); return true; } catch (e) {}
                  try {
                    var ev = document.createEvent('MouseEvents');
                    ev.initEvent('click', true, true);
                    node.dispatchEvent(ev);
                    return true;
                  } catch (e2) {}
                  return false;
                }
                for (var i = 0; i < attrs.length; i++) {
                  var named = document.querySelectorAll('[' + attrs[i] + ']');
                  for (var n = 0; n < named.length; n++) {
                    if (named[n].getAttribute(attrs[i]) === slug) {
                      clickNode(named[n]);
                      return '1';
                    }
                  }
                }
                var nodes = document.querySelectorAll('[onclick]');
                for (var j = 0; j < nodes.length; j++) {
                  var el = nodes[j];
                  if (!el.attributes) continue;
                  for (var k = 0; k < el.attributes.length; k++) {
                    if (el.attributes[k] && el.attributes[k].value === slug) {
                      clickNode(el);
                      return '1';
                    }
                  }
                }
              } catch (e) {}
              return '0';
            })();
        """.trimIndent()
    }

    private data class ResolvedPlaylist(
        val playlist: EpisodePlaylist,
        val episodes: List<OnclickEpisode>,
        val currentIndex: Int,
        val functionName: String
    )

    private fun resolvePlaylist(html: String, pageUrl: String, requestUrl: String): ResolvedPlaylist? {
        val items = parseItems(html)
        if (items.size < 2) return null
        val grouped = items.groupBy { it.functionName }
            .filter { it.value.size >= 2 }
            .maxByOrNull { it.value.size }
            ?: return null
        val functionName = grouped.key
        val distinct = grouped.value.distinctBy { it.slug }
        if (distinct.size < 2) return null
        val episodes = normalizeOrder(distinct)
        val slug = currentSlug(episodes, html, functionName, requestUrl)
        val currentIndex = episodes.indexOfFirst { it.slug == slug }.let { if (it >= 0) it else 0 }
        val playlist = EpisodePlaylist(
            episodes = episodes.mapIndexed { index, item ->
                EpisodeItem(
                    title = item.title.ifBlank { item.slug },
                    url = canonicalUrl(pageUrl, item.slug),
                    current = index == currentIndex
                )
            },
            currentEpisodeIndex = currentIndex
        )
        return ResolvedPlaylist(playlist, episodes, currentIndex, functionName)
    }

    private fun parseItems(html: String): List<OnclickEpisode> {
        val items = ArrayList<OnclickEpisode>()
        onclickCall.findAll(html).forEach { match ->
            val handler = match.groupValues[1].ifBlank { match.groupValues[2] }
            val tag = openingTagAt(html, match.range.first) ?: return@forEach
            val parsed = parseHandler(handler, html, tag.raw) ?: return@forEach
            val inner = innerText(html, tag)
            val title = parsed.explicitLabel.ifBlank { inner }.ifBlank { parsed.slug }
            val active = classAttr.find(tag.raw)?.groupValues?.getOrNull(1)?.let { activeClass.containsMatchIn(it) } == true
            items.add(OnclickEpisode(parsed.slug, cleanLabel(title), parsed.functionName, active))
        }
        return items
    }

    private data class ParsedHandler(
        val functionName: String,
        val slug: String,
        val explicitLabel: String
    )

    private fun parseHandler(handler: String, html: String, tag: String): ParsedHandler? {
        val literal = fnCall.find(handler)
        if (literal != null) {
            val functionName = literal.groupValues[1]
            val slug = literal.groupValues[2].trim()
            if (slug.isBlank() || functionName in IGNORED_FUNCTIONS) return null
            return ParsedHandler(functionName, slug, literal.groupValues.getOrNull(3)?.trim().orEmpty())
        }
        val self = thisCall.find(handler) ?: return null
        val functionName = self.groupValues[1]
        if (functionName in IGNORED_FUNCTIONS) return null
        val slug = slugFromElement(html, functionName, tag)
        if (slug.isBlank()) return null
        return ParsedHandler(functionName, slug, "")
    }

    private fun slugFromElement(html: String, functionName: String, tag: String): String {
        val preferred = attributeNamesFromHandler(html, functionName)
        (preferred + SLUG_ATTRIBUTES).distinct().forEach { name ->
            val value = attributeValue(tag, name)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun attributeNamesFromHandler(html: String, functionName: String): List<String> {
        val body = functionBody(html, functionName) ?: return emptyList()
        val names = ArrayList<String>()
        getAttributeRead.findAll(body).forEach { names.add(it.groupValues[1]) }
        jqueryAttrRead.findAll(body).forEach { names.add(it.groupValues[1]) }
        datasetRead.findAll(body).forEach { names.add(datasetToAttr(it.groupValues[1])) }
        helperFunctions(body, functionName).forEach { helper ->
            val helperBody = functionBody(html, helper) ?: return@forEach
            getAttributeRead.findAll(helperBody).forEach { names.add(it.groupValues[1]) }
            jqueryAttrRead.findAll(helperBody).forEach { names.add(it.groupValues[1]) }
            datasetRead.findAll(helperBody).forEach { names.add(datasetToAttr(it.groupValues[1])) }
        }
        return names.map { it.trim() }.filter { it.isNotBlank() }
    }

    private fun datasetToAttr(prop: String): String {
        val kebab = prop.replace(Regex("([a-z0-9])([A-Z])"), "$1-$2").lowercase()
        return if (kebab.startsWith("data-")) kebab else "data-$kebab"
    }

    private fun currentSlug(
        episodes: List<OnclickEpisode>,
        html: String,
        functionName: String,
        requestUrl: String
    ): String {
        val override = slugOf(requestUrl)
        if (override.isNotBlank() && episodes.any { it.slug == override }) return override
        episodes.firstOrNull { it.active }?.slug?.let { return it }
        topLevelCallSlug(html, functionName, episodes)?.let { return it }
        return episodes.first().slug
    }

    private fun topLevelCallSlug(html: String, functionName: String, episodes: List<OnclickEpisode>): String? {
        val scripts = scriptBlock.findAll(html).joinToString("\n") { it.groupValues[1] }
        val source = scripts.ifBlank { html }
        val names = LinkedHashSet<String>()
        names.add(functionName)
        functionBody(html, functionName)?.let { body ->
            names.addAll(helperFunctions(body, functionName))
        }
        names.forEach { name ->
            var withoutFunctions = stripFunctionBodies(source, name)
            names.forEach { other ->
                if (other != name) withoutFunctions = stripFunctionBodies(withoutFunctions, other)
            }
            topLevelCall.getOrPut(name) {
                Regex(
                    """(?:^|[^\w$])${Regex.escape(name)}\s*\(\s*['"]([^'"]+)['"]""",
                    RegexOption.MULTILINE
                )
            }.findAll(withoutFunctions).forEach { match ->
                val slug = match.groupValues[1]
                if (episodes.any { it.slug == slug }) return slug
            }
        }
        return null
    }

    private fun apiUrlForSlug(html: String, functionName: String, slug: String): String? {
        functionBodies(html, functionName).forEach { body ->
            replaceTemplateUrl(body, slug)?.let { return it }
            prefixFromBody(body)?.let { return it + slug }
        }
        return null
    }

    private fun functionBodies(html: String, functionName: String): List<String> {
        val bodies = ArrayList<String>()
        val body = functionBody(html, functionName) ?: return bodies
        bodies.add(body)
        helperFunctions(body, functionName).forEach { helper ->
            functionBody(html, helper)?.let { bodies.add(it) }
        }
        return bodies
    }

    private fun helperFunctions(body: String, functionName: String): List<String> {
        val names = LinkedHashSet<String>()
        helperCall.findAll(body).forEach { match ->
            val name = match.groupValues[1]
            if (name != functionName && name !in JS_SKIP_CALLS) names.add(name)
        }
        return names.toList()
    }

    private fun prefixFromBody(body: String): String? {
        concatPrefix(body)?.let { return it }
        templatePrefix(body)?.let { return it }
        return null
    }

    private fun concatPrefix(body: String): String? {
        val patterns = listOf(concatOpen, concatPlain)
        patterns.forEach { regex ->
            regex.find(body)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun templatePrefix(body: String): String? {
        val match = templatePrefixRegex.find(body) ?: return null
        return match.groupValues[1].takeIf { it.isNotBlank() }
    }

    private data class ReplaceOp(
        val placeholder: String,
        val literal: String?,
        val param: Boolean
    )

    private fun replaceTemplateUrl(body: String, slug: String): String? {
        var index = 0
        while (index < body.length) {
            val quote = body[index]
            if (quote != '\'' && quote != '"') {
                index++
                continue
            }
            val literal = readJsString(body, index) ?: break
            val chainStart = skipWs(body, literal.second)
            if (!body.startsWith(".replace", chainStart)) {
                index = literal.second
                continue
            }
            val ops = parseReplaceChain(body, chainStart)
            if (ops.isEmpty() || ops.none { it.param }) {
                index = literal.second
                continue
            }
            var url = literal.first
            ops.filter { !it.param }.forEach { op ->
                url = url.replaceFirst(op.placeholder, op.literal.orEmpty())
            }
            ops.filter { it.param }.forEach { op ->
                url = url.replaceFirst(op.placeholder, slug)
            }
            if (url.isNotBlank() && url != literal.first) return url
            index = literal.second
        }
        return null
    }

    private fun parseReplaceChain(body: String, start: Int): List<ReplaceOp> {
        val ops = ArrayList<ReplaceOp>()
        var index = start
        while (index < body.length) {
            index = skipWs(body, index)
            if (!body.startsWith(".replace", index)) break
            index += ".replace".length
            index = skipWs(body, index)
            if (index >= body.length || body[index] != '(') break
            index = skipWs(body, index + 1)
            val placeholder = readJsString(body, index) ?: break
            index = skipWs(body, placeholder.second)
            if (index >= body.length || body[index] != ',') break
            index = skipWs(body, index + 1)
            val literal = readJsString(body, index)
            if (literal != null) {
                ops.add(ReplaceOp(placeholder.first, literal.first, false))
                index = literal.second
            } else {
                val ident = readIdent(body, index) ?: break
                ops.add(ReplaceOp(placeholder.first, null, true))
                index = ident.second
            }
            index = skipWs(body, index)
            if (index >= body.length || body[index] != ')') break
            index++
        }
        return ops
    }

    private fun readJsString(source: String, start: Int): Pair<String, Int>? {
        if (start >= source.length) return null
        val quote = source[start]
        if (quote != '\'' && quote != '"') return null
        val value = StringBuilder()
        var index = start + 1
        var escape = false
        while (index < source.length) {
            val ch = source[index]
            when {
                escape -> {
                    value.append(ch)
                    escape = false
                }
                ch == '\\' -> escape = true
                ch == quote -> return value.toString() to (index + 1)
                else -> value.append(ch)
            }
            index++
        }
        return null
    }

    private fun readIdent(source: String, start: Int): Pair<String, Int>? {
        if (start >= source.length) return null
        val first = source[start]
        if (!(first.isLetter() || first == '_' || first == '$')) return null
        var index = start + 1
        while (index < source.length) {
            val ch = source[index]
            if (ch.isLetterOrDigit() || ch == '_' || ch == '$') index++ else break
        }
        return source.substring(start, index) to index
    }

    private fun skipWs(source: String, start: Int): Int {
        var index = start
        while (index < source.length && source[index].isWhitespace()) index++
        return index
    }

    private fun normalizeOrder(episodes: List<OnclickEpisode>): List<OnclickEpisode> {
        if (episodes.size < 3) return episodes
        val numbers = episodes.map { episodeNumber(it) }
        if (numbers.any { it == null }) return episodes
        val values = numbers.filterNotNull()
        val strictlyDescending = values.zipWithNext().all { (left, right) -> left > right }
        return if (strictlyDescending) episodes.reversed() else episodes
    }

    private fun episodeNumber(episode: OnclickEpisode): Int? {
        numberFrom(episode.slug)?.let { return it }
        return numberFrom(episode.title)
    }

    private fun numberFrom(raw: String): Int? {
        val text = raw.trim()
        if (text.isBlank()) return null
        trailingNumber.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        leadingNumber.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return anyNumber.findAll(text).lastOrNull()?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private data class OpenTag(
        val start: Int,
        val end: Int,
        val name: String,
        val raw: String
    )

    private fun openingTagAt(html: String, index: Int): OpenTag? {
        val start = html.lastIndexOf('<', index)
        if (start < 0) return null
        if (start + 1 < html.length && (html[start + 1] == '/' || html[start + 1] == '!' || html[start + 1] == '?')) {
            return null
        }
        var i = start + 1
        var quote: Char? = null
        while (i < html.length) {
            val ch = html[i]
            if (quote != null) {
                if (ch == quote) quote = null
            } else if (ch == '"' || ch == '\'') {
                quote = ch
            } else if (ch == '>') {
                break
            }
            i++
        }
        if (i >= html.length || html[i] != '>') return null
        val raw = html.substring(start, i + 1)
        val name = tagName.find(raw)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
        if (name.isBlank()) return null
        return OpenTag(start, i, name, raw)
    }

    private fun innerText(html: String, tag: OpenTag): String {
        val from = (tag.end + 1).coerceAtMost(html.length)
        val close = findClosingTag(html, tag.name, from)
        val end = close ?: (from + 400).coerceAtMost(html.length)
        return cleanLabel(html.substring(from, end))
    }

    private fun findClosingTag(html: String, name: String, from: Int): Int? {
        val open = Regex("""<\s*$name\b""", RegexOption.IGNORE_CASE)
        val close = Regex("""</\s*$name\s*>""", RegexOption.IGNORE_CASE)
        var depth = 1
        var index = from
        while (index < html.length && depth > 0) {
            val nextClose = close.find(html, index) ?: return null
            val nextOpen = open.find(html, index)
            if (nextOpen != null && nextOpen.range.first < nextClose.range.first) {
                depth++
                index = nextOpen.range.last + 1
            } else {
                depth--
                if (depth == 0) return nextClose.range.first
                index = nextClose.range.last + 1
            }
        }
        return null
    }

    private fun attributeValue(tag: String, name: String): String {
        val regex = Regex(
            """(?<![\w:-])${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""",
            RegexOption.IGNORE_CASE
        )
        val match = regex.find(tag) ?: return ""
        return match.groupValues[1].ifBlank { match.groupValues[2] }.ifBlank { match.groupValues[3] }.trim()
    }

    private fun functionBody(html: String, functionName: String): String? {
        val start = functionPattern(functionName).find(html) ?: return null
        val brace = html.indexOf('{', start.range.last)
        if (brace < 0) return null
        return sliceBalanced(html, brace)
    }

    private fun stripFunctionBodies(source: String, functionName: String): String {
        val start = functionPattern(functionName).find(source) ?: return source
        val brace = source.indexOf('{', start.range.last)
        if (brace < 0) return source
        val body = sliceBalanced(source, brace) ?: return source
        return source.replace(body, "{}")
    }

    private fun sliceBalanced(text: String, start: Int): String? {
        var depth = 0
        var inString: Char? = null
        var escape = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inString != null) {
                when {
                    escape -> escape = false
                    ch == '\\' -> escape = true
                    ch == inString -> inString = null
                }
                continue
            }
            when (ch) {
                '"', '\'', '`' -> inString = ch
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun cleanLabel(raw: String): String {
        return raw.replace(htmlTag, " ")
            .replace("&nbsp;", " ")
            .replace(whitespace, " ")
            .trim()
    }

    private fun functionPattern(functionName: String): Regex {
        return functionStart.getOrPut(functionName) {
            Regex(
                """(?:function\s+${Regex.escape(functionName)}\s*\(|${Regex.escape(functionName)}\s*=\s*function\s*\()"""
            )
        }
    }

    private fun slugFromPairs(raw: String): String? {
        if (raw.isBlank()) return null
        raw.split('&', ';').forEach { part ->
            val key = part.substringBefore('=').trim()
            if (key.equals(HASH_KEY, ignoreCase = true)) {
                val value = part.substringAfter('=', missingDelimiterValue = "").trim()
                if (value.isNotBlank()) {
                    return try {
                        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
                    } catch (_: Exception) {
                        value
                    }
                }
            }
        }
        return null
    }

    private fun absolutize(url: String, pageUrl: String): String {
        if (url.startsWith("http://", true) || url.startsWith("https://", true)) return url
        return try {
            URI(fetchUrl(pageUrl)).resolve(url).toString()
        } catch (_: Exception) {
            url
        }
    }

    private val IGNORED_FUNCTIONS = setOf("void", "return")
    private val JS_SKIP_CALLS = setOf(
        "if", "for", "while", "switch", "catch", "function", "return", "typeof", "new",
        "getAttribute", "setAttribute", "attr", "get", "post", "ajax", "getJSON", "fetch",
        "open", "send", "parse", "stringify", "log", "error", "warn", "querySelector",
        "querySelectorAll", "getElementById", "addEventListener", "setTimeout", "setInterval",
        "encodeURIComponent", "decodeURIComponent", "parseInt", "parseFloat", "isNaN",
        "String", "Number", "Boolean", "Array", "Object", "Math", "JSON", "Date"
    )
}
