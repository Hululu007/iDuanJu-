package app.iduanju.core.plugin

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 「验证一次就好」 regressions. The loop the user reported was not one bug but three, and each of these fails on the
 * pre-fix code:
 *
 *  1. a plugin's own `User-Agent` header shadowed the UA that solved the challenge (missav/jable hardcode iPhone);
 *  2. the clearance lived in a per-plugin jar, so another source on the same site started from zero;
 *  3. every request could reopen the verification sheet, so a wall that could not be passed looped forever.
 */
class SiteCFTest {
    private lateinit var dir: File

    private fun manifest(host: String = "missav.ws") = PluginManifest.decode(
        """{"schema":1,"id":"com.example.cf","name":"CF","version":"1.0.0","author":{"name":"t"},
           "type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js",
           "permissions":{"http":["$host","*.missav.ws"],"media":["cdn.missav.ws"],"storage":true,"cloudflare":true,"login":true},
           "capabilities":["home","detail","play"]}"""
    )

    private fun host(host: String = "missav.ws") =
        PluginHost(manifest(host), dir, log = { println("host: $it") })

    private val challenge = Triple(403, mapOf("cf-mitigated" to "challenge", "server" to "cloudflare"),
        "<html><head><title>Just a moment...</title></head><body>Enable JavaScript and cookies to continue</body></html>".toByteArray())
    private val ok = Triple(200, mapOf("content-type" to "text/html"), "<html><body>ok</body></html>".toByteArray())

    @Before fun setUp() {
        dir = Files.createTempDirectory("cf-test").toFile()
        SiteSessions.clear()
        VerifyPromptGate.resetAll()
        CookiePool.detach()
    }

    @After fun tearDown() {
        SiteSessions.clear()
        VerifyPromptGate.resetAll()
        CookiePool.detach()
    }

    private fun call(h: PluginHost, url: String, ua: String? = null): JSONObject {
        val a = JSONObject().put("url", url)
        if (ua != null) a.put("headers", JSONObject().put("User-Agent", ua))
        return JSONTokener(h.handle("http.request", a.toString())!!).nextValue() as JSONObject
    }

    /** 1 + 3: verify once, the retry carries the verified UA and the sheet is not reopened per request. */
    @Test fun verifyOnceThenEveryRequestUsesVerifiedUa() {
        val h = host()
        val uas = ArrayList<String>()
        var prompts = 0
        h.onRequest = { _, headers -> uas.add(headers["User-Agent"] ?: "") }
        h.onVerifyRequired = { url ->
            prompts++
            // What SiteVerifyHost does: sync the cookies it earned plus the UA of the WebView that earned them.
            h.rememberVerified(url, "cf_clearance=abc123; __cf_bm=bm1", "Mozilla/5.0 (Linux; Android 11; MI 9; wv) Chrome/130.0.6723.86 Mobile Safari/537.36")
            VerifyResult.Passed
        }
        var n = 0
        h.fixture = { _, _ -> if (n++ == 0) challenge else ok }

        // The plugin insists on its own iPhone UA on every request — that must no longer matter.
        val r = call(h, "https://missav.ws/cn", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) Version/18.5 Mobile/15E148 Safari/604.1")
        assertEquals(200, r.getInt("status"))
        assertEquals(1, prompts)
        assertTrue("verified UA must reach the wire", uas.last().contains("Android 11"))
        assertFalse("plugin UA must not shadow it", uas.last().contains("iPhone"))

        // A later, unrelated request: no second sheet, identity still applied, clearance cookie still attached.
        h.fixture = { _, _ -> ok }
        val r2 = call(h, "https://www.missav.ws/search?q=a", "Mozilla/5.0 (iPhone)")
        assertEquals(200, r2.getInt("status"))
        assertEquals(1, prompts)
        assertTrue(uas.last().contains("Android 11"))
        assertTrue(h.cookiesForUrl("https://missav.ws/").any { it.name == "cf_clearance" })
    }

    /** Client hints must match the UA we send, because Cloudflare lists them in `critical-ch` on missav.ws. */
    @Test fun verifiedRequestsCarryClientHints() {
        val h = host()
        var seen: Map<String, String> = emptyMap()
        h.onRequest = { _, headers -> seen = headers }
        h.rememberVerified("https://missav.ws/", "cf_clearance=x", "Mozilla/5.0 (Linux; Android 11; MI 9; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/130.0.6723.86 Mobile Safari/537.36")
        h.fixture = { _, _ -> ok }
        call(h, "https://missav.ws/cn")
        val hints = seen.mapKeys { it.key.lowercase() }
        assertTrue("sec-ch-ua missing", hints.containsKey("sec-ch-ua"))
        assertEquals("\"Android\"", hints["sec-ch-ua-platform"])
        assertEquals("?1", hints["sec-ch-ua-mobile"])
        assertTrue("major version must match the UA", hints.getValue("sec-ch-ua").contains("130"))
        assertEquals("\"11\"", hints["sec-ch-ua-platform-version"])
        assertEquals("\"MI 9\"", hints["sec-ch-ua-model"])
        assertEquals("same-origin", hints["sec-fetch-site"])
    }

    /** iPhone-Safari / Firefox UAs must not send Chromium hints (that mismatch is itself a bot signal). */
    @Test fun nonChromiumUaGetsNoHints() {
        assertTrue(ClientHints.headers("Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) Version/18.5 Mobile/15E148 Safari/604.1").isEmpty())
        assertTrue(ClientHints.headers("Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0").isEmpty())
    }

    /** 2: one clearance, every source — a cookie stored by one plugin is visible to the next. */
    @Test fun cookiePoolIsSharedAcrossPluginHosts() {
        val poolFile = File(dir, "pool.json")
        CookiePool.attach(poolFile)
        val expires = System.currentTimeMillis() + 600_000
        CookiePool.instance!!.saveFromResponse(
            "https://missav.ws/".toHttpUrl(),
            listOf(Cookie.Builder().name("cf_clearance").value("zzz").domain("missav.ws").path("/").expiresAt(expires).build())
        )
        val second = host()
        assertTrue("second source must see the clearance",
            second.cookiesForUrl("https://missav.ws/cn").any { it.name == "cf_clearance" && it.value == "zzz" })
        // and it is persisted, so a cold start reuses it too
        assertTrue(poolFile.isFile)
        CookiePool.detach()
        CookiePool.attach(poolFile)
        assertTrue(CookiePool.instance!!.loadForRequest("https://missav.ws/".toHttpUrl()).any { it.name == "cf_clearance" })
    }

    /** 3: a wall that cannot be passed must fail loudly after MAX_CF_RETRIES, never reopen the sheet forever. */
    @Test fun unpassableWallStopsAfterMaxRetries() {
        val h = host()
        var prompts = 0
        h.onVerifyRequired = { url -> prompts++; h.rememberVerified(url, "cf_clearance=x", "WebViewUA"); VerifyResult.Passed }
        h.fixture = { _, _ -> challenge }
        val e = runCatching { call(h, "https://missav.ws/cn") }.exceptionOrNull()
        assertNotNull("must throw instead of returning the challenge HTML as success", e)
        assertTrue(e is PluginException)
        assertTrue("prompt count must be bounded, was $prompts", prompts <= PluginHost.MAX_CF_RETRIES)
    }

    /** 3: a host verified seconds ago must not pop the sheet again on the next call — it errors instead. */
    @Test fun secondPromptWithinWindowIsSuppressed() {
        val h = host()
        var prompts = 0
        h.onVerifyRequired = { url -> prompts++; h.rememberVerified(url, "cf_clearance=x", "WebViewUA"); VerifyResult.Passed }
        h.fixture = { _, _ -> challenge }
        runCatching { call(h, "https://missav.ws/a") }
        val first = prompts
        // Drop the identity but keep the gate window: this is the state that used to loop the sheet.
        SiteSessions.clear()
        runCatching { call(h, "https://missav.ws/b") }
        assertEquals("the sheet must not reopen inside the window", first, prompts)
    }

    /** Verified host that still challenges → the browser engine takes over, and the host is remembered as such. */
    @Test fun verifiedButStillChallengedSwitchesToBrowserChannel() {
        val h = host()
        h.rememberVerified("https://missav.ws/", "cf_clearance=x", "WebViewUA")
        h.fixture = { _, _ -> challenge }
        var browserCalls = 0
        h.browserFetch = { _, _, _, _ -> browserCalls++; Triple(200, mapOf("content-type" to "text/html"), "<html>via browser</html>".toByteArray()) }
        val r = call(h, "https://missav.ws/cn")
        assertEquals(200, r.getInt("status"))
        assertTrue("browser channel must be used", browserCalls >= 1)
        assertTrue("body must come from the browser fetch", r.getString("body").contains("via browser"))
        assertNotNull(SiteSessions.identityFor("missav.ws"))
        assertTrue(SiteSessions.identityFor("missav.ws")!!.browserOnly)
    }

    @Test fun identityIsHostScopedAndSurvivesRestart() {
        val f = File(dir, "sessions.json")
        SiteSessions.attach(f)
        SiteSessions.put("missav.ws", "WebViewUA/1.0")
        assertEquals("WebViewUA/1.0", SiteSessions.uaFor("www.missav.ws"))
        assertNull("another site keeps the default UA", SiteSessions.uaFor("jable.tv"))
        assertTrue(f.isFile)
        SiteSessions.detachForTest()
        SiteSessions.attach(f)
        assertEquals("WebViewUA/1.0", SiteSessions.uaFor("missav.ws"))
    }

    @Test fun challengeClassification() {
        assertTrue(isChallengeResponse(403, { if (it == "cf-mitigated") "challenge" else null }, ""))
        assertTrue(isChallengeResponse(403, { if (it == "server") "cloudflare" else null }, "<title>Attention Required! | Cloudflare</title><body>blocked</body>"))
        assertTrue(isChallengeResponse(200, { null }, "<title>请稍候…</title><script>window._cf_chl_opt={}</script>"))
        assertFalse("a real page that merely loads the CF agent is not a wall",
            isChallengeResponse(200, { if (it == "server") "cloudflare" else null }, "<html><head><title>MissAV</title></head><body>" + "<div>x</div>".repeat(200) + "<script src=\"/cdn-cgi/challenge-platform/scripts/jsd/main.js\"></script></body></html>"))
    }

    @Test fun rootDomainBucket() {
        assertEquals("missav.ws", SiteSessions.rootDomain("www.missav.ws"))
        assertEquals("baozimh.com", SiteSessions.rootDomain("cn.baozimh.com"))
        assertEquals("example.com.cn", SiteSessions.rootDomain("a.example.com.cn"))
    }

    /**
     * The wall nobody can pass: Cloudflare's challenge payload comes from `brunhild.challenges.cloudflare.com`,
     * which is published with AAAA records only, so an IPv4-only network can never finish the challenge. After
     * [SiteSessions.MAX_VERIFY_FAILURES] attempts the sheet must stay shut and the error must say why — the old
     * behaviour was to reopen it on every request, forever.
     */
    @Test fun repeatedFailuresStopAskingAndExplainWhy() {
        val h = host()
        var prompts = 0
        h.onVerifyRequired = {
            prompts++
            VerifyResult.failed("brunhild.challenges.cloudflare.com 连不上（net::ERR_ADDRESS_UNREACHABLE）")
        }
        h.fixture = { _, _ -> challenge }

        val e1 = runCatching { call(h, "https://missav.ws/a") }.exceptionOrNull()
        assertTrue(e1 is PluginException)
        assertTrue("the sheet's own reason must reach the user, got: ${e1!!.message}", e1.message!!.contains("brunhild"))
        assertEquals(1, prompts)

        // Clear the prompt gate on purpose: the failure budget, not the gate, must be what stops the third ask.
        VerifyPromptGate.resetAll()
        runCatching { call(h, "https://missav.ws/b") }
        assertEquals(2, prompts)
        assertTrue(SiteSessions.isBlocked("missav.ws"))

        VerifyPromptGate.resetAll()
        val e3 = runCatching { call(h, "https://missav.ws/c") }.exceptionOrNull()
        assertEquals("the sheet must not reopen once the budget is spent", 2, prompts)
        assertTrue("must explain instead of silently failing: ${e3?.message}", e3!!.message!!.contains("暂停"))
        assertTrue(e3.message!!.contains("IPv6"))
    }

    @Test fun passingVerificationClearsTheFailureBudget() {
        val h = host()
        var allowPass = false
        var passed = false
        h.onVerifyRequired = { url ->
            if (allowPass) {
                h.rememberVerified(url, "cf_clearance=ok", "WebViewUA")
                passed = true
                VerifyResult.Passed
            } else VerifyResult.failed("x")
        }
        // The wall stands until the sheet actually passes — that is what makes the retry meaningful.
        h.fixture = { _, _ -> if (passed) ok else challenge }
        runCatching { call(h, "https://missav.ws/a") }
        assertEquals(1, SiteSessions.healthOf("missav.ws").failures)

        allowPass = true
        VerifyPromptGate.resetAll()
        assertEquals(200, call(h, "https://missav.ws/b").getInt("status"))
        assertEquals(0, SiteSessions.healthOf("missav.ws").failures)
        assertFalse(SiteSessions.isBlocked("missav.ws"))
    }

    @Test fun blockLiftsAfterItsWindow() {
        SiteSessions.onVerifyFailed("missav.ws", "x")
        SiteSessions.onVerifyFailed("missav.ws", "x")
        assertTrue(SiteSessions.isBlocked("missav.ws"))
        assertNull("after the cooldown the sheet may come back",
            SiteSessions.blockedMessage("missav.ws", System.currentTimeMillis() + SiteSessions.BLOCK_MS + 1_000))
    }

    @Test fun healthSurvivesRestart() {
        val f = File(dir, "sessions2.json")
        SiteSessions.attach(f)
        SiteSessions.onVerifyFailed("missav.ws", "brunhild 连不上")
        SiteSessions.onVerifyFailed("missav.ws", "brunhild 连不上")
        SiteSessions.detachForTest()
        SiteSessions.attach(f)
        assertTrue(SiteSessions.isBlocked("missav.ws"))
        assertTrue(SiteSessions.healthOf("missav.ws").reason.contains("brunhild"))
    }
}
