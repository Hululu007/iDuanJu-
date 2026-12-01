package app.iduanju.plugin

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import app.iduanju.IdjApp
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 浏览器内核取数通道 — the last rung of the human-verification ladder.
 *
 * OkHttp can copy a browser's `User-Agent`, its cookies and its `Sec-CH-UA` hints, but not its **TLS (JA3) and
 * HTTP/2 fingerprints**. Cloudflare's real browsers pass these, so a session solved in the WebView can still be
 * refused when the same clearance is replayed from OkHttp — the site answers `403` + `cf-mitigated: challenge`
 * again, forever. This object performs the request inside a hidden WebView on the target origin instead:
 * TLS fingerprint, HTTP/2 settings, client hints and cookies are then the browser's own, by construction.
 *
 * The page is created with [WebView.loadDataWithBaseURL] using the target origin as its base URL, so `fetch()` is
 * same-origin (no CORS preflight) and the WebView attaches the very cookies the verification sheet earned.
 *
 * Blocking; call from a worker thread only. Returns `(status, lower-case headers, body)` or null.
 */
object BrowserFetch {
    private const val MAX_BODY = 6 * 1024 * 1024
    private val main = Handler(Looper.getMainLooper())
    private val live = AtomicReference<WebView?>(null)

    fun fetch(method: String, url: String, headers: Map<String, String>, body: ByteArray?): Triple<Int, Map<String, String>, ByteArray>? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme ?: return null
        if (scheme != "https" && scheme != "http") return null
        val origin = "$scheme://${uri.rawAuthority}/"
        val m = method.uppercase()
        if (m !in setOf("GET", "POST", "PUT", "PATCH", "DELETE")) return null
        val bodyB64 = body?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }.orEmpty()
        // Browser-forbidden request header names; everything else is passed through to fetch().
        val forbidden = setOf("user-agent", "referer", "origin", "cookie", "host", "connection", "content-length",
            "accept-encoding", "sec-fetch-site", "sec-fetch-mode", "sec-fetch-dest")
        val safeHeaders = headers.filterKeys { it.lowercase() !in forbidden }

        val result = AtomicReference<Triple<Int, Map<String, String>, ByteArray>?>(null)
        val latch = CountDownLatch(1)

        main.post {
            try {
                val ctx = IdjApp.instance
                CookieManager.getInstance().setAcceptCookie(true)
                runCatching { CookieManager.getInstance().flush() }
                val web = WebView(ctx)
                live.set(web)
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                // Do not override the UA: it must stay the one the clearance was issued for.
                web.addJavascriptInterface(object {
                    @JavascriptInterface
                    fun deliver(json: String) {
                        runCatching { parse(json) }.getOrNull()?.let { result.set(it) }
                        latch.countDown()
                    }
                }, "IdjFetch")
                web.webViewClient = object : WebViewClient() {
                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                        // Sub-resource failures are irrelevant; loadDataWithBaseURL never hits the network itself.
                    }
                }
                web.loadDataWithBaseURL(origin, page(url, m, safeHeaders, bodyB64), "text/html", "utf-8", null)
            } catch (e: Throwable) {
                android.util.Log.w("idj-browser-fetch", "webview failed: ${e.message}")
                latch.countDown()
            }
        }

        val done = latch.await(30, TimeUnit.SECONDS)
        if (!done) android.util.Log.w("idj-browser-fetch", "timeout $m $url")
        main.post {
            val w = live.getAndSet(null) ?: return@post
            runCatching { w.stopLoading(); w.destroy() }
        }
        return result.get()
    }

    private fun parse(json: String): Triple<Int, Map<String, String>, ByteArray>? {
        val o = JSONObject(json)
        val status = o.optInt("status", 0)
        if (status <= 0) return null
        val hdr = LinkedHashMap<String, String>()
        o.optJSONObject("headers")?.let { h -> for (k in h.keys()) hdr[k.lowercase()] = h.optString(k) }
        val bytes = if (o.optString("body").isEmpty()) ByteArray(0)
        else android.util.Base64.decode(o.optString("body"), android.util.Base64.NO_WRAP)
        return Triple(status, hdr, bytes)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun page(url: String, method: String, headers: Map<String, String>, bodyB64: String): String {
        val h = JSONObject(headers).toString()
        val body = if (bodyB64.isEmpty()) "null" else JSONObject.quote(bodyB64)
        return """
<!DOCTYPE html><html><head><meta charset="utf-8"></head><body><script>
(function(){
  var target = ${JSONObject.quote(url)};
  var hdrs = $h;
  var raw = $body;
  var init = { method: ${JSONObject.quote(method)}, headers: hdrs, credentials: 'include', redirect: 'follow', cache: 'no-store' };
  if (raw) {
    var bin = atob(raw);
    var u8 = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i);
    init.body = u8;
  }
  function b64(buf) {
    var bytes = new Uint8Array(buf), out = '', chunk = 0x8000;
    for (var i = 0; i < bytes.length; i += chunk) {
      out += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
    }
    return btoa(out);
  }
  fetch(target, init).then(function(r){
    var out = {};
    r.headers.forEach(function(v, k){ out[k] = v; });
    return r.arrayBuffer().then(function(b){
      IdjFetch.deliver(JSON.stringify({ status: r.status, url: r.url, headers: out, body: b64(b.slice(0, $MAX_BODY)) }));
    });
  }).catch(function(e){
    IdjFetch.deliver(JSON.stringify({ status: 0, url: target, headers: {}, body: '', error: '' + e }));
  });
})();
</script></body></html>
"""
    }
}
