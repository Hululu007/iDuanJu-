package app.iduanju.core.plugin

import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * One cookie pool for every source in the app.
 *
 * The old design gave each [PluginHost] a private jar persisted at `plugins/<id>/cookies.json`. Two sources that
 * hit the same site (missav appears in the 官方订阅 once, but its CDN hosts are shared with other sources) each
 * held half a clearance, and the verification WebView wrote to a third place (the system CookieManager) — so a
 * `cf_clearance` earned in the sheet was invisible to the next request, and a request could carry a stale cookie
 * that no longer matched the UA. This pool is the single truth: plugin requests, the verify sheet and the browser
 * fetch channel all read and write it.
 */
class CookiePool(private val file: File?) {
    private val cookies = ConcurrentHashMap<String, MutableList<Cookie>>()

    init { load() }

    fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val out = ArrayList<Cookie>()
        val seen = HashSet<String>()
        for (list in cookies.values) {
            for (c in synchronized(list) { list.toList() }) {
                if (c.expiresAt <= now) continue
                if (!c.matches(url)) continue
                if (seen.add(c.name)) out.add(c)
            }
        }
        return out
    }

    /** Header string (`a=1; b=2`) for the browser-fetch channel and for `Cookie:` diagnostics. */
    fun headerFor(url: HttpUrl): String = loadForRequest(url).joinToString("; ") { "${it.name}=${it.value}" }

    fun saveFromResponse(url: HttpUrl, incoming: List<Cookie>) {
        val now = System.currentTimeMillis()
        var changed = false
        for (c in incoming) {
            val key = c.domain.lowercase()
            val list = cookies.getOrPut(key) { ArrayList() }
            synchronized(list) {
                val before = list.size
                list.removeAll { it.name == c.name && it.path == c.path }
                if (c.expiresAt > now) list.add(c)
                if (list.size != before) changed = true
            }
        }
        if (changed) persist()
    }

    /**
     * Merge a raw `Cookie:` header (what the system CookieManager hands back for a URL) into the pool.
     * `expiresAt` is what we know: the Chrome cookie DB is not readable from a non-rooted app, so cleared cookies
     * are re-asked rather than silently assumed fresh.
     */
    fun importRaw(urlStr: String, rawHeader: String, ttlMs: Long = 30L * 24 * 3600_000L) {
        val url = urlStr.toHttpUrlOrNull() ?: return
        if (rawHeader.isBlank()) return
        val domain = SiteSessions.rootDomain(url.host)
        val now = System.currentTimeMillis()
        for (part in rawHeader.split(';')) {
            val t = part.trim()
            val eq = t.indexOf('=')
            if (eq <= 0) continue
            val name = t.substring(0, eq).trim()
            val value = t.substring(eq + 1).trim()
            if (name.isEmpty()) continue
            val built = runCatching {
                Cookie.Builder().name(name).value(value).domain(domain).path("/").expiresAt(now + ttlMs).build()
            }.getOrNull() ?: continue
            val list = cookies.getOrPut(domain) { ArrayList() }
            synchronized(list) {
                list.removeAll { it.name == built.name && it.path == built.path }
                list.add(built)
            }
        }
        persist()
    }

    fun exportJson(): JSONArray {
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        for (list in cookies.values) for (c in synchronized(list) { list.toList() }) {
            if (c.expiresAt <= now) continue
            arr.put(
                JSONObject().put("name", c.name).put("value", c.value).put("domain", c.domain)
                    .put("path", c.path).put("secure", c.secure).put("expiresMs", c.expiresAt)
            )
        }
        return arr
    }

    fun clear() { cookies.clear(); file?.delete() }

    private fun load() {
        val f = file?.takeIf { it.isFile } ?: return
        runCatching {
            val arr = JSONArray(f.readText())
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name"); if (name.isEmpty()) continue
                val domain = o.optString("domain"); if (domain.isEmpty()) continue
                val exp = o.optLong("expiresMs", now + 30L * 24 * 3600_000L)
                if (exp <= now) continue
                val b = Cookie.Builder().name(name).value(o.optString("value"))
                    .domain(domain.trimStart('.')).path(o.optString("path", "/").ifEmpty { "/" }).expiresAt(exp)
                if (o.optBoolean("secure", false)) b.secure()
                val c = runCatching { b.build() }.getOrNull() ?: continue
                cookies.getOrPut(c.domain.lowercase()) { ArrayList() }.add(c)
            }
        }
    }

    private fun persist() {
        val f = file ?: return
        runCatching { f.parentFile?.mkdirs(); f.writeText(exportJson().toString()) }
    }

    companion object {
        @Volatile private var shared: CookiePool? = null

        /** Bound once at app start; null in unit tests (each host then keeps its own legacy jar). */
        fun attach(f: File): CookiePool = CookiePool(f).also { shared = it }

        val instance: CookiePool? get() = shared

        /** Tests only: drop the process-wide pool. */
        fun detach() { shared = null }
    }
}
