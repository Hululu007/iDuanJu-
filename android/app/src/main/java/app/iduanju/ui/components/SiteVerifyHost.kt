package app.iduanju.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.iduanju.core.plugin.VerifyResult
import app.iduanju.ui.theme.IdjThemeColors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Visible user-interactive WebView verification modal (mirrors iOS `SiteVerifySheet`).
 * When a plugin encounters a Cloudflare/human verification interstitial, this opens a visible WebView
 * so the user can complete the verification directly, then syncs the resulting session cookies & UA.
 */
object SiteVerifyHost {
    data class Pending(
        val title: String,
        val url: String,
        val extraCookieUrls: List<String> = emptyList(),
        val finish: (cookies: String?, ua: String?, detail: String?) -> Unit,
        val finishPerUrl: ((perUrlCookies: Map<String, String>) -> Unit)? = null,
    )

    var pending by mutableStateOf<Pending?>(null)
        private set

    /**
     * Upstream API (1.0.36): forget the retry cooldown so a retry button can ask again immediately.
     * Mapped to our two gates: the prompt window ([VerifyPromptGate]) and the failure budget ([SiteSessions] health).
     */
    fun clearCooldown(host: String? = null) {
        if (host.isNullOrBlank()) {
            runCatching { app.iduanju.core.plugin.VerifyPromptGate.resetAll() }
            runCatching { app.iduanju.core.plugin.SiteSessions.clearAllHealth() }
        } else {
            runCatching { app.iduanju.core.plugin.VerifyPromptGate.reset(host) }
            runCatching { app.iduanju.core.plugin.SiteSessions.clearHealth(host) }
        }
    }

    internal fun hasClearanceCookie(rawCookie: String?): Boolean {
        if (rawCookie.isNullOrBlank()) return false
        return rawCookie.split(';').any { seg ->
            val t = seg.trim()
            val eq = t.indexOf('=')
            eq > 0 && t.substring(0, eq).trim() == "cf_clearance" && t.substring(eq + 1).trim().isNotEmpty()
        }
    }

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** How long the sheet may sit on an unchanged challenge page before it gives up by itself. */
    const val GIVE_UP_MS = 45_000L

    /**
     * Blocks the calling IO thread while the user completes verification in the visible WebView dialog.
     * Returns [VerifyResult.Passed] when cookies were synced, otherwise a failure carrying the reason —
     * a challenge page whose resources never load (e.g. an IPv6-only shard on an IPv4-only network) can never
     * be passed, so the caller must stop asking instead of reopening this sheet forever.
     */
    fun requestUserVerificationBlocking(
        title: String,
        url: String,
        extraCookieUrls: List<String> = emptyList(),
        onSyncedPerUrl: ((perUrlCookies: Map<String, String>, ua: String) -> Unit)? = null,
        onSynced: (cookies: String, ua: String) -> Unit,
    ): VerifyResult {
        if (Looper.myLooper() == Looper.getMainLooper()) return VerifyResult.failed("不能在主线程上做验证")
        synchronized(lock) {
            val latch = CountDownLatch(1)
            val completed = AtomicBoolean(false)
            val resultOk = AtomicBoolean(false)
            val detail = AtomicReference<String?>(null)
            var capturedPerUrl: Map<String, String> = emptyMap()
            var capturedCookies: String? = null
            var capturedUa: String = ""
            val finishFn: (String?, String?, String?) -> Unit = { cookies, ua, d ->
                if (completed.compareAndSet(false, true)) {
                    if (cookies != null) {
                        capturedCookies = cookies
                        capturedUa = ua.orEmpty()
                        resultOk.set(true)
                    } else {
                        detail.set(d)
                    }
                    mainHandler.post { pending = null }
                    latch.countDown()
                }
            }
            mainHandler.post {
                pending = Pending(
                    title = title,
                    url = url,
                    extraCookieUrls = extraCookieUrls,
                    finish = finishFn,
                    finishPerUrl = { capturedPerUrl = it },
                )
            }
            // The sheet itself bows out after GIVE_UP_MS; this is only the backstop.
            latch.await(120, TimeUnit.SECONDS)
            if (completed.compareAndSet(false, true)) {
                detail.set("验证页 120 秒没有回应")
                mainHandler.post { pending = null }
            }
            // Sync the session only once, after the sheet has settled: the merged cookie string feeds
            // every source sharing this host, while per-URL cookies (#79) keep the domains that each
            // page visited — up to and including the registrable-domain spelling.
            if (resultOk.get()) {
                capturedCookies?.let { runCatching { onSynced(it, capturedUa) } }
                if (capturedPerUrl.isNotEmpty()) {
                    runCatching { onSyncedPerUrl?.invoke(capturedPerUrl, capturedUa) }
                }
                return VerifyResult.Passed
            }
            return VerifyResult.failed(detail.get())
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SiteVerifyHostOverlay() {
    val req = SiteVerifyHost.pending ?: return
    val c = IdjThemeColors
    var webView by remember(req) { mutableStateOf<WebView?>(null) }
    var pageTitle by remember(req) { mutableStateOf("") }
    var autoDone by remember(req) { mutableStateOf(false) }
    // Why the challenge page could not load, when we can tell (the verification payload lives on
    // challenges.cloudflare.com, and some of its shard hosts publish AAAA records only).
    var loadError by remember(req) { mutableStateOf<String?>(null) }

    fun completeWithCurrentCookies() {
        val cm = CookieManager.getInstance()
        runCatching { cm.flush() }
        val merged = LinkedHashMap<String, String>()
        val perUrl = LinkedHashMap<String, String>()
        fun collect(u: String?) {
            if (u.isNullOrBlank()) return
            val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
            if (raw.isNotBlank()) perUrl[u] = raw
            for (seg in raw.split(';')) {
                val t = seg.trim()
                val eq = t.indexOf('=')
                if (eq > 0) {
                    val k = t.substring(0, eq).trim()
                    val v = t.substring(eq + 1).trim()
                    if (k.isNotEmpty()) merged[k] = v
                }
            }
        }
        collect(req.url)
        val currentUrl = runCatching { webView?.url }.getOrNull()
        if (!currentUrl.isNullOrBlank() && currentUrl != req.url) collect(currentUrl)
        // Clearance cookies are often set on the registrable domain, and the page may have landed on a different
        // subdomain than the one the plugin will call — collect both spellings, not just the URL we opened.
        runCatching {
            val host = Uri.parse(req.url).host.orEmpty()
            if (host.isNotEmpty()) collect("https://${app.iduanju.core.plugin.SiteSessions.rootDomain(host)}/")
        }
        for (extra in req.extraCookieUrls) {
            collect(extra)
        }
        val cookies = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val ua = runCatching { webView?.settings?.userAgentString }.getOrNull().orEmpty()
        req.finishPerUrl?.invoke(perUrl)
        req.finish(cookies, ua, null)
    }

    Dialog(
        onDismissRequest = { req.finish(null, null, loadError ?: "已关闭验证页") },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(c.bg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassTextButton("取消", color = c.secondary, fontSize = 16.sp) { req.finish(null, null, loadError ?: "已取消") }
                val isLoginFlow = req.title.contains("登录")
                Text(
                    if (isLoginFlow) req.title else "${req.title} · 站点验证",
                    color = c.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                GlassTextButton("完成", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) { completeWithCurrentCookies() }
            }
            Hairline()
            Row(
                Modifier.fillMaxWidth().background(c.glass).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val isLoginFlow = req.title.contains("登录")
                Icon(Icons.Outlined.Shield, null, Modifier.size(18.dp), tint = c.accentWarm)
                Text(
                    loadError ?: if (isLoginFlow) {
                        if (pageTitle.isNotEmpty()) "请在下方完成账号登录后，点击右上角「完成」同步会话 · $pageTitle"
                        else "请在下方页面完成账号登录，登录成功后点击右上角「完成」返回"
                    } else {
                        if (pageTitle.isNotEmpty()) "请在下方完成人机验证后点击右上角「完成」 · $pageTitle"
                        else "请在下方页面完成人机验证，验证通过后点击右上角「完成」返回"
                    },
                    color = if (loadError != null) c.accentWarm else c.secondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportMultipleWindows(true)
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) pageTitle = title
                            }
                            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                                val target = view?.hitTestResult?.extra
                                if (!target.isNullOrBlank() && (target.startsWith("http://") || target.startsWith("https://"))) {
                                    view.loadUrl(target)
                                    return false
                                }
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                val temp = WebView(ctx).apply {
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(v: WebView?, r: WebResourceRequest?): Boolean {
                                            val next = r?.url?.toString()
                                            if (!next.isNullOrBlank() && (next.startsWith("http://") || next.startsWith("https://"))) {
                                                view?.loadUrl(next)
                                            }
                                            v?.destroy()
                                            return true
                                        }
                                    }
                                }
                                transport.webView = temp
                                resultMsg.sendToTarget()
                                return true
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase().orEmpty()
                                if (scheme == "http" || scheme == "https" || scheme == "about") return false
                                // Launch QQ / WeChat / official app deep-links cleanly instead of ERR_UNKNOWN_URL_SCHEME
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                return true
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                runCatching { CookieManager.getInstance().flush() }
                            }
                            // The challenge payload comes from challenges.cloudflare.com; when that host is not
                            // reachable (its shard publishes AAAA records only and this network is IPv4-only) the
                            // page can never finish. Keep the reason so the sheet can say so instead of hanging.
                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                val u = request?.url?.toString().orEmpty()
                                val host = runCatching { Uri.parse(u).host }.getOrNull().orEmpty()
                                val detail = error?.description?.toString().orEmpty()
                                if (request?.isForMainFrame == true) {
                                    loadError = "验证页打不开（${detail.ifEmpty { host }}）"
                                } else if (u.contains("challenges.cloudflare.com") ||
                                    error?.errorCode == ERROR_HOST_LOOKUP || error?.errorCode == ERROR_CONNECT) {
                                    loadError = "${host.ifEmpty { "验证资源" }} 连不上（${detail.ifEmpty { "网络错误" }}）"
                                }
                            }
                        }
                        webView = this
                        loadUrl(req.url)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    DisposableEffect(req) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    // A Cloudflare managed challenge usually clears itself in a real WebView without a single tap. Detect that and
    // close the sheet by itself, keeping the 完成 button only as a manual escape — asking the user to tap on every
    // request is what made the wall feel like an endless loop.
    LaunchedEffect(req) {
        var waited = 0L
        while (!autoDone) {
            kotlinx.coroutines.delay(700)
            waited += 700
            if (webView == null) continue
            val cookie = runCatching { CookieManager.getInstance().getCookie(req.url) }.getOrNull().orEmpty()
            val hasClearance = cookie.split(';').any { it.trim().startsWith("cf_clearance=") }
            val titleOk = pageTitle.isNotBlank() && !app.iduanju.core.util.CFDetect.isChallengeTitle(pageTitle)
            if (hasClearance || titleOk) {
                autoDone = true
                completeWithCurrentCookies()
                continue
            }
            // Stuck: a challenge whose resources cannot load will never pass, so stop wasting the user's time.
            val err = loadError
            if (err != null && waited >= 12_000) {
                autoDone = true
                req.finish(null, null, err)
            } else if (waited >= SiteVerifyHost.GIVE_UP_MS) {
                autoDone = true
                req.finish(null, null, err ?: "验证页 ${SiteVerifyHost.GIVE_UP_MS / 1000} 秒没有通过")
            }
        }
    }
}
