package app.iduanju.core.plugin

import app.iduanju.core.util.CFDetect
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * One site we have passed a human-verification wall on, and the identity that passed it.
 *
 * Cloudflare (and most WAFs) bind the clearance cookie to the **User-Agent** that solved the challenge, and they
 * cross-check the `Sec-CH-UA-*` client hints listed in `critical-ch` against that UA. A plugin that ships its own
 * UA header (missav/jable hardcode an iPhone Safari UA) therefore throws its own clearance away on every request:
 * the WebView solved the challenge as 「Android WebView」, the request goes out as 「iPhone Safari」, and the site
 * challenges again — forever. So once a host is verified, the host's identity must win over the plugin's header.
 */
data class SiteIdentity(
    val ua: String,
    val platform: String = "",
    val platformVersion: String = "",
    val model: String = "",
    val chromeFull: String = "",
    val verifiedAt: Long = 0L,
    /** The host kept challenging even with a fresh clearance: only the browser engine can fetch it (see BrowserFetch). */
    val browserOnly: Boolean = false,
)

/**
 * Why a site's verification keeps failing, and when we are allowed to bother the user about it again.
 *
 * The wall is not always something the user can pass: a Cloudflare challenge loads its payload from a per-zone
 * shard like `brunhild.challenges.cloudflare.com`, which is published with **AAAA records only**. On an IPv4-only
 * network (no IPv6 route at all) that fetch fails, the managed challenge can never complete, and every retry lands
 * back on the same 403. Reopening the sheet forever is then pure punishment — after [SiteSessions.MAX_VERIFY_FAILURES]
 * attempts we stop asking for [SiteSessions.BLOCK_MS] and say why.
 */
data class VerifyHealth(
    val failures: Int = 0,
    val lastFailAt: Long = 0L,
    val blockedUntil: Long = 0L,
    /** Human-readable cause of the last failure, e.g. `brunhild.challenges.cloudflare.com 连不上`. */
    val reason: String = "",
)

/** What the verification sheet reported back: passed, or why it could not. */
data class VerifyResult(val ok: Boolean, val detail: String? = null) {
    companion object { val Passed = VerifyResult(true); fun failed(detail: String?) = VerifyResult(false, detail) }
}

/**
 * `Sec-CH-UA-*` high-entropy client hints that a Chromium browser sends once the server asks for them with
 * `Accept-CH`/`Critical-CH`. OkHttp never sends any, so a request that claims Chrome in `User-Agent` but carries
 * zero hints looks like a scraper to Cloudflare — missav.ws answers `critical-ch: Sec-CH-UA-*, UA-*` on every
 * challenge, which is exactly this signal.
 */
object ClientHints {
    private val CHROME = Regex("""(?:Chrome|Chromium)/(\d+)\.(\d+)\.(\d+)\.(\d+)""")

    /** `null` for non-Chromium UAs (iPhone Safari, Firefox): those must not send Chromium hints. */
    fun chromiumVersion(ua: String): List<String>? {
        val m = CHROME.find(ua) ?: return null
        return m.groupValues.drop(1).take(4)
    }

    fun isChromium(ua: String) = chromiumVersion(ua) != null

    /** Parsed from `Mozilla/5.0 (Linux; Android 11; MI 9; wv) ...`: platform version + device model. */
    fun androidPlatform(ua: String): Pair<String, String> {
        val inner = ua.substringAfter('(', "").substringBefore(')')
        val parts = inner.split(';').map { it.trim() }
        // Chromium puts the Android release on the same segment as the OS: "Linux; Android 11; MI 9; wv"
        val os = parts.firstOrNull { it.startsWith("Android") }?.removePrefix("Android")?.trim().orEmpty()
        val model = parts.firstOrNull { it.isNotEmpty() && !it.startsWith("Android") && !it.startsWith("Linux") &&
            it.lowercase() != "wv" && !it.startsWith("K") && it.lowercase() != "u" } ?: ""
        return os to model
    }

    /**
     * Hints consistent with [ua]. Only Chromium UAs get them; older WebViews that report no version get nothing.
     * Brand list mirrors Chromium's GREASE order closely enough for a consistency check (the values that must
     * agree with the UA are the version numbers and the platform).
     */
    fun headers(ua: String, platformVersion: String = "", model: String = ""): Map<String, String> {
        val v = chromiumVersion(ua) ?: return emptyMap()
        val major = v[0]
        val full = v.joinToString(".")
        val mobile = if (ua.contains("Mobile", true)) "?1" else "?0"
        val webview = ua.contains("; wv)", true) || ua.contains("Version/4.0", true)
        val brand = if (webview) "Android WebView" else "Google Chrome"
        val list = "\"$brand\";v=\"$major\", \"Chromium\";v=\"$major\", \"Not?A_Brand\";v=\"99\""
        val out = LinkedHashMap<String, String>()
        out["sec-ch-ua"] = list
        out["sec-ch-ua-mobile"] = mobile
        out["sec-ch-ua-platform"] = "\"Android\""
        out["sec-ch-ua-full-version"] = "\"$full\""
        out["sec-ch-ua-full-version-list"] =
            "\"$brand\";v=\"$full\", \"Chromium\";v=\"$full\", \"Not?A_Brand\";v=\"99.0.0.0\""
        out["sec-ch-ua-arch"] = "\"arm\""
        out["sec-ch-ua-bitness"] = "\"64\""
        if (platformVersion.isNotEmpty()) out["sec-ch-ua-platform-version"] = "\"$platformVersion\""
        if (model.isNotEmpty()) out["sec-ch-ua-model"] = "\"$model\""
        // User-Agent Hints (the UA-* spellings Cloudflare lists alongside the Sec-CH-UA ones).
        out["ua"] = list
        out["ua-mobile"] = mobile
        out["ua-platform"] = "\"Android\""
        out["ua-full-version"] = "\"$full\""
        out["ua-full-version-list"] = out.getValue("sec-ch-ua-full-version-list")
        out["ua-arch"] = "\"arm\""
        out["ua-bitness"] = "\"64\""
        if (platformVersion.isNotEmpty()) out["ua-platform-version"] = "\"$platformVersion\""
        if (model.isNotEmpty()) out["ua-model"] = "\"$model\""
        return out
    }
}

/**
 * Process-wide 「验证一次就好」 registry: host → the identity that solved its challenge.
 *
 * Kept outside [PluginHost] on purpose — one plugin instance per source today, but a clearance (and the UA that
 * earned it) is a property of the *site*, not of the source that happened to hit it first. Verified state also
 * survives restarts via [attach]; otherwise cookies.json still holds a `cf_clearance` that no longer matches the
 * UA we send, which is a guaranteed re-challenge on every cold start.
 */
object SiteSessions {
    private val identities = ConcurrentHashMap<String, SiteIdentity>()
    private val health = ConcurrentHashMap<String, VerifyHealth>()
    @Volatile private var file: File? = null
    @Volatile private var loaded = false

    /** How many failed verification attempts before we stop prompting for a while. */
    const val MAX_VERIFY_FAILURES = 2
    /** How long a host stays quiet after that, so the user is not clicked to death. */
    const val BLOCK_MS = 30L * 60_000

    /** Bound once at app start (app files dir). Tests keep the in-memory instance. */
    fun attach(f: File) {
        file = f
        load()
    }

    /** Host or any parent domain we already verified, e.g. `www.missav.ws` → `missav.ws`. */
    fun identityFor(host: String): SiteIdentity? {
        ensureLoaded()
        var h = host.lowercase().trim('.')
        while (h.isNotEmpty()) {
            identities[h]?.let { return it }
            val dot = h.indexOf('.')
            if (dot < 0 || h.count { it == '.' } < 1) break
            h = h.substring(dot + 1)
        }
        return null
    }

    fun uaFor(host: String): String? = identityFor(host)?.ua

    fun put(host: String, ua: String, platformVersion: String = "", model: String = "") {
        if (ua.isBlank() || host.isBlank()) return
        ensureLoaded()
        val key = rootDomain(host)
        identities[key] = SiteIdentity(
            ua = ua,
            platform = "Android",
            platformVersion = platformVersion.ifEmpty { ClientHints.androidPlatform(ua).first },
            model = model.ifEmpty { ClientHints.androidPlatform(ua).second },
            chromeFull = ClientHints.chromiumVersion(ua)?.joinToString(".").orEmpty(),
            verifiedAt = System.currentTimeMillis(),
        )
        health.remove(key) // a real pass clears the "this wall cannot be passed" memory
        persist()
    }

    // ── verification health: stop asking when asking cannot help ────────────────────────────────────────
    fun healthOf(host: String): VerifyHealth = health[rootDomain(host)] ?: VerifyHealth()

    /** Record a failed attempt (sheet closed, or still challenged right after a pass). */
    fun onVerifyFailed(host: String, reason: String?): VerifyHealth {
        ensureLoaded()
        val key = rootDomain(host)
        val now = System.currentTimeMillis()
        val prev = health[key] ?: VerifyHealth()
        val failures = prev.failures + 1
        val blocked = if (failures >= MAX_VERIFY_FAILURES) now + BLOCK_MS else 0L
        val h = VerifyHealth(
            failures = failures,
            lastFailAt = now,
            blockedUntil = blocked,
            reason = reason?.takeIf { it.isNotBlank() } ?: prev.reason,
        )
        health[key] = h
        persist()
        return h
    }

    /** A human sentence when this host must not be prompted right now, otherwise null. */
    fun blockedMessage(host: String, now: Long = System.currentTimeMillis()): String? {
        val key = rootDomain(host)
        val h = health[key] ?: return null
        if (h.blockedUntil <= now) return null
        val mins = ((h.blockedUntil - now + 59_999) / 60_000).coerceAtLeast(1)
        val why = h.reason.takeIf { it.isNotBlank() }?.let { "：$it" } ?: ""
        return "「$host」的人机验证当前完不成$why。已暂停 $mins 分钟不再弹窗——" +
            "多为网络拿不到验证资源（Cloudflare 的验证节点常只有 IPv6），换网络/开 IPv6 或换代理后再试。"
    }

    fun isBlocked(host: String): Boolean = blockedMessage(host) != null

    /** User asked to try again anyway (e.g. after switching network). */
    fun clearHealth(host: String) { health.remove(rootDomain(host)); persist() }

    /** Upstream `SiteVerifyHost.clearCooldown()` without a host: forget every "wall cannot be passed" mark. */
    fun clearAllHealth() { health.clear(); persist() }

    fun markBrowserOnly(host: String) {
        ensureLoaded()
        val key = rootDomain(host)
        val cur = identities[key] ?: return
        if (!cur.browserOnly) { identities[key] = cur.copy(browserOnly = true); persist() }
    }

    fun forget(host: String) {
        ensureLoaded()
        identities.remove(rootDomain(host)); persist()
    }

    fun clear() { identities.clear(); health.clear(); persist() }

    /** Tests only: drop in-memory state so a re-[attach] proves the file is what carries it. */
    internal fun detachForTest() { identities.clear(); health.clear(); loaded = false; file = null }

    /** `www.example.co.uk` → `example.co.uk`, `missav.ws` → `missav.ws`. */
    fun rootDomain(host: String): String {
        val h = host.lowercase().trim('.')
        val parts = h.split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return h
        val two = parts.takeLast(2).joinToString(".")
        val secondLevel = setOf("com.cn", "net.cn", "org.cn", "co.kr", "co.jp", "co.uk", "com.au", "com.br")
        return if (two in secondLevel && parts.size >= 3) parts.takeLast(3).joinToString(".") else two
    }

    private fun ensureLoaded() { if (!loaded) load() }

    private fun load() {
        loaded = true
        val f = file?.takeIf { it.isFile } ?: return
        val text = runCatching { f.readText() }.getOrNull() ?: return
        // v2 file: {"identities":[…],"health":[…]} — v1 was a bare identities array, still accepted.
        val identArr = runCatching { org.json.JSONArray(text) }.getOrNull()
            ?: runCatching { org.json.JSONObject(text).optJSONArray("identities") }.getOrNull()
        runCatching {
            for (i in 0 until (identArr?.length() ?: 0)) {
                val o = identArr?.optJSONObject(i) ?: continue
                val host = o.optString("host"); if (host.isEmpty()) continue
                val ua = o.optString("ua"); if (ua.isEmpty()) continue
                identities[host] = SiteIdentity(
                    ua = ua,
                    platform = o.optString("platform"),
                    platformVersion = o.optString("platformVersion"),
                    model = o.optString("model"),
                    chromeFull = o.optString("chromeFull"),
                    verifiedAt = o.optLong("verifiedAt"),
                    browserOnly = o.optBoolean("browserOnly"),
                )
            }
        }
        runCatching {
            val hArr = org.json.JSONObject(text).optJSONArray("health") ?: return@runCatching
            for (i in 0 until hArr.length()) {
                val o = hArr.optJSONObject(i) ?: continue
                val host = o.optString("host"); if (host.isEmpty()) continue
                health[host] = VerifyHealth(
                    failures = o.optInt("failures"),
                    lastFailAt = o.optLong("lastFailAt"),
                    blockedUntil = o.optLong("blockedUntil"),
                    reason = o.optString("reason"),
                )
            }
        }
    }

    private fun persist() {
        val f = file ?: return
        runCatching {
            val identArr = org.json.JSONArray()
            for ((host, id) in identities) {
                identArr.put(
                    org.json.JSONObject()
                        .put("host", host).put("ua", id.ua).put("platform", id.platform)
                        .put("platformVersion", id.platformVersion).put("model", id.model)
                        .put("chromeFull", id.chromeFull).put("verifiedAt", id.verifiedAt)
                        .put("browserOnly", id.browserOnly)
                )
            }
            val hArr = org.json.JSONArray()
            for ((host, h) in health) {
                hArr.put(
                    org.json.JSONObject().put("host", host).put("failures", h.failures)
                        .put("lastFailAt", h.lastFailAt).put("blockedUntil", h.blockedUntil).put("reason", h.reason)
                )
            }
            f.parentFile?.mkdirs()
            f.writeText(org.json.JSONObject().put("identities", identArr).put("health", hArr).toString())
        }
    }
}

/**
 * Retry state guard: a site that is verified but still challenged must not reopen the verification sheet on every
 * request (that is the 「不停跳验证」 loop). One prompt per host per window, then a plain error that says why.
 */
object VerifyPromptGate {
    private val lastPrompt = ConcurrentHashMap<String, Long>()
    private const val WINDOW_MS = 120_000L

    /** true when we may open the sheet for [host] now. */
    fun enter(host: String): Boolean {
        val key = SiteSessions.rootDomain(host)
        val now = System.currentTimeMillis()
        val prev = lastPrompt[key]
        if (prev != null && now - prev < WINDOW_MS) return false
        lastPrompt[key] = now
        return true
    }

    fun reset(host: String) { lastPrompt.remove(SiteSessions.rootDomain(host)) }

    /** Tests only: forget every host's window. */
    fun resetAll() { lastPrompt.clear() }
}

/** Shared challenge classification so the plugin path and the 黄果 path agree on what a wall looks like. */
internal fun isChallengeResponse(status: Int, header: (String) -> String?, body: String?): Boolean {
    if (CFDetect.isChallenge(status, header, body.orEmpty())) return true
    // A managed challenge served as 200: only trust it when the challenge markers are really in the body.
    if (status != 200) return false
    val html = body.orEmpty()
    if (!CFDetect.isChallengeTitle(CFDetect.title(html))) return false
    val head = html.take(20_000).lowercase()
    return head.contains("_cf_chl_opt") || head.contains("cf-browser-verification") || head.contains("challenge-platform")
}
