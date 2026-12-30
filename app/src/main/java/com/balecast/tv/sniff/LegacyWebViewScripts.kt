package com.balecast.tv.sniff

object LegacyWebViewScripts {
    const val BRIDGE_NAME = "BaleCastSniffer"

    val POLYFILL_JS: String = """
        (function(){
          try {
            if (window.__balecastPolyfill) return;
            window.__balecastPolyfill = true;
            if (typeof globalThis === 'undefined') {
              try {
                Object.defineProperty(Object.prototype, '__balecast_gt__', {
                  configurable: true,
                  get: function(){ return this; }
                });
                __balecast_gt__.globalThis = __balecast_gt__;
                delete Object.prototype.__balecast_gt__;
              } catch (e) {
                try { window.globalThis = window; } catch (e2) {}
              }
            }
            if (typeof Object.fromEntries !== 'function') {
              Object.fromEntries = function(entries) {
                var obj = {};
                if (entries == null) return obj;
                if (typeof entries.forEach === 'function') {
                  entries.forEach(function(pair){
                    if (pair) obj[pair[0]] = pair[1];
                  });
                  return obj;
                }
                var list = [];
                try {
                  if (typeof Array.from === 'function') list = Array.from(entries);
                } catch (e) {}
                for (var i = 0; i < list.length; i++) {
                  var item = list[i];
                  if (item) obj[item[0]] = item[1];
                }
                return obj;
              };
            }
            if (typeof Array.prototype.flat !== 'function') {
              Array.prototype.flat = function(depth) {
                var d = depth === undefined ? 1 : Math.floor(depth) || 0;
                var out = [];
                (function flatten(arr, level) {
                  for (var i = 0; i < arr.length; i++) {
                    var value = arr[i];
                    if (level > 0 && Array.isArray(value)) flatten(value, level - 1);
                    else out.push(value);
                  }
                })(this, d);
                return out;
              };
            }
            if (typeof Array.prototype.flatMap !== 'function') {
              Array.prototype.flatMap = function(callback, thisArg) {
                return Array.prototype.map.call(this, callback, thisArg).flat();
              };
            }
            if (typeof String.prototype.replaceAll !== 'function') {
              String.prototype.replaceAll = function(search, replace) {
                if (search instanceof RegExp) {
                  if (!search.global) throw new TypeError('String.prototype.replaceAll called with a non-global RegExp argument');
                  return this.replace(search, replace);
                }
                return this.split(String(search)).join(replace);
              };
            }
            if (typeof Promise !== 'undefined' && typeof Promise.allSettled !== 'function') {
              Promise.allSettled = function(promises) {
                return Promise.all(Array.prototype.map.call(promises || [], function(item) {
                  return Promise.resolve(item).then(
                    function(value){ return { status: 'fulfilled', value: value }; },
                    function(reason){ return { status: 'rejected', reason: reason }; }
                  );
                }));
              };
            }
          } catch (e) {}
        })();
    """.trimIndent()

    val AJAX_HOOK_JS: String = """
        (function(){
          try {
            if (window.__balecastAjaxHook) return;
            window.__balecastAjaxHook = true;
            var MAX_BODY = 512000;
            function report(text, base) {
              try {
                if (!text) return;
                var payload = String(text);
                if (payload.length > MAX_BODY) payload = payload.substring(0, MAX_BODY);
                var bridge = window.BaleCastSniffer;
                if (bridge && typeof bridge.onAjaxPayload === 'function') {
                  bridge.onAjaxPayload(payload, String(base || (location && location.href) || ''));
                }
              } catch (e) {}
            }
            function shouldScan(contentType, length) {
              var ct = String(contentType || '').toLowerCase();
              if (ct.indexOf('json') >= 0 || ct.indexOf('text') >= 0 || ct.indexOf('javascript') >= 0 || ct.indexOf('xml') >= 0 || ct.indexOf('mpegurl') >= 0) return true;
              if (ct.indexOf('video/') === 0 || ct.indexOf('audio/') === 0 || ct.indexOf('image/') === 0) return false;
              if (length && length > MAX_BODY) return false;
              return !ct;
            }
            if (window.XMLHttpRequest && XMLHttpRequest.prototype) {
              var open = XMLHttpRequest.prototype.open;
              var send = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(method, url) {
                try { this.__balecastUrl = url; } catch (e) {}
                return open.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function() {
                try {
                  this.addEventListener('load', function() {
                    try {
                      var ct = '';
                      var len = 0;
                      try { ct = this.getResponseHeader('content-type') || ''; } catch (e) {}
                      try { len = parseInt(this.getResponseHeader('content-length') || '0', 10) || 0; } catch (e) {}
                      if (!shouldScan(ct, len)) return;
                      var body = '';
                      if (!this.responseType || this.responseType === 'text') body = this.responseText || '';
                      else if (this.responseType === 'json' && this.response != null) {
                        try { body = JSON.stringify(this.response); } catch (e) { body = ''; }
                      }
                      report(body, this.responseURL || this.__balecastUrl || '');
                    } catch (e) {}
                  });
                } catch (e) {}
                return send.apply(this, arguments);
              };
            }
            if (typeof window.fetch === 'function') {
              var originalFetch = window.fetch;
              window.fetch = function() {
                return originalFetch.apply(this, arguments).then(function(response) {
                  try {
                    var ct = '';
                    var len = 0;
                    try { ct = response.headers.get('content-type') || ''; } catch (e) {}
                    try { len = parseInt(response.headers.get('content-length') || '0', 10) || 0; } catch (e) {}
                    if (shouldScan(ct, len) && response.clone) {
                      response.clone().text().then(function(text) {
                        report(text, response.url || '');
                      }).catch(function(){});
                    }
                  } catch (e) {}
                  return response;
                });
              };
            }
          } catch (e) {}
        })();
    """.trimIndent()

    val BOOTSTRAP_JS: String = POLYFILL_JS + "\n" + AJAX_HOOK_JS
    private val headTag = Regex("(?i)<head[^>]*>")
    private val htmlTag = Regex("(?i)<html[^>]*>")

    fun injectIntoHtml(html: String): String {
        if (html.contains("__balecastPolyfill")) return html
        val script = "<script>$BOOTSTRAP_JS</script>"
        val head = headTag.find(html)
        if (head != null) {
            val at = head.range.last + 1
            return html.substring(0, at) + script + html.substring(at)
        }
        val htmlMatch = htmlTag.find(html)
        if (htmlMatch != null) {
            val at = htmlMatch.range.last + 1
            return html.substring(0, at) + script + html.substring(at)
        }
        return script + html
    }

    fun looksLikeHtml(contentType: String?, bodyPrefix: String): Boolean {
        val mime = contentType.orEmpty().lowercase()
        if (mime.contains("text/html") || mime.contains("application/xhtml")) return true
        val trimmed = bodyPrefix.trimStart()
        return trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            trimmed.startsWith("<head", ignoreCase = true)
    }
}
