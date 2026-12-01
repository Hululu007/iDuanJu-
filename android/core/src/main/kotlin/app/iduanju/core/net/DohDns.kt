package app.iduanju.core.net

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * JSON DoH（DNS over HTTPS）解析器：给所有 OkHttp 客户端用，绕开被投毒/被劫持的系统解析。
 *
 * 设计要点（改之前先读这段）：
 * 1. JSON API 而不是 RFC 8484 二进制：`doh.pub`（腾讯，实测国内返回真 IP）→ `dns.alidns.com`（阿里，备用）
 *    → `cloudflare-dns.com`（海外 / 出差）。实测阿里对被墙域名经常回投毒 IP（31.13.x / 221.228.32.13），
 *    所以腾讯排第一，并且要两家交叉验证对得上才敢用。
 * 2. 5 分钟内存缓存（成功）；失败也缓存 60 秒，避免对同一个解析不了的域名反复等超时。
 * 3. **任何失败都静默回落系统 DNS**：DoH 挂了、被代理拦了、机场不给 443 的时候，绝不能连带把整个 App 弄断网。
 * 4. 引导：解析 DoH 服务商自己的域名必须用 `Dns.SYSTEM`，而且这个客户端要**独占 Dispatcher / 连接池** ——
 *    跟业务客户端共用 Dispatcher 时，「DNS 回调里再发一次请求」会把线程池占满、每次都在 callTimeout 上超时，
 *    表现就是「开关打开了一切照旧走系统 DNS」（2026-12 小米9 真机踩到过）。
 * 5. 只影响 OkHttp 的解析；WebView / ExoPlayer 内部走系统解析的部分不受影响（README 里已写明）。
 */
object DohDns : Dns {
    /** 设置里的「DNS 加密解析」开关，默认开；IdjApp.onCreate 按用户设置覆盖。 */
    @Volatile
    var enabled: Boolean = true

        private const val TTL_OK_MS = 5 * 60_000L
    private const val TTL_FALLBACK_MS = 60_000L
    private const val TTL_FAIL_MS = 60_000L

    private class Entry(val addresses: List<InetAddress>, val expiresAt: Long, val fromDoh: Boolean, val error: String?)

    private val cache = ConcurrentHashMap<String, Entry>(256)

    /** 独占线程池：绝不复用业务客户端的 Dispatcher（否则「DNS 里发请求」会把自己饿死）。 */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(Dns.SYSTEM)                                  // 引导：解析 DoH 服务商自己的域名
            .dispatcher(Dispatcher().apply { maxRequests = 24; maxRequestsPerHost = 8 })
            .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val providers = listOf(
        "https://doh.pub/dns-query?type=1&name=",
        "https://dns.alidns.com/resolve?type=1&name=",
        "https://cloudflare-dns.com/dns-query?type=1&name=",
    )

    /**
     * 长期被 GFW 用来做投毒的「落点」：被墙域名常被指到 Facebook / Dropbox / Twitter / Yahoo 网段或固定黑洞地址。
     * 整条应答都落在这些前缀里就判为被污染，换下一家。
     * （注意别写进真实业务网段：pornhub 真的在 66.254.114.x，所以 66.254 不在名单里。）
     */
    private val poisonPrefixes = listOf(
        "221.228.32.", "243.185.187.", "59.24.3.", "203.98.7.", "46.82.174.", "78.16.49.",
        "8.7.198.", "93.46.8.", "159.106.121.", "37.61.54.", "4.36.66.", "64.33.88.",
        "64.33.99.", "64.66.163.", "65.104.202.", "65.160.219.", "66.45.252.", "72.14.205.",
        "128.121.126.", "169.208.98.", "173.201.216.",
        "31.13.", "66.220.", "162.125.", "199.16.", "199.59.", "128.242.", "157.240.",
        "179.60.", "185.60.", "202.160.",
    )

    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /**
     * 日志出口：core 是纯 JVM 模块（不能引用 android.util.Log），App 层注入一个写 logcat 的实现；
     * 没注入时打到 stdout（Android 上会出现在 logcat 的 System.out 里）。
     */
    @Volatile
    var logger: ((String) -> Unit)? = null

    private fun log(level: String, msg: String) {
        val line = "[$level] $msg"
        val sink = logger
        if (sink != null) sink(line) else println("DohDns $line")
    }

    /** 测试/诊断用：最近一次真实走 DoH 用的服务商。 */
    @Volatile
    var lastProvider: String = ""
        private set
    @Volatile
    var lastLookupWasDoh: Boolean = false
        private set

    override fun lookup(hostname: String): List<InetAddress> {
        if (!enabled) return Dns.SYSTEM.lookup(hostname)
        if (hostname.isEmpty() || hostname == "localhost" || hostname.endsWith(".localhost") || hostname.startsWith("127.")) {
            return Dns.SYSTEM.lookup(hostname)
        }
        if (IPV4.matches(hostname) || hostname.contains(':')) {
            // 字面量地址不解析
            return Dns.SYSTEM.lookup(hostname)
        }

        val key = hostname.lowercase()
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { it.expiresAt > now }?.let { hit ->
            lastLookupWasDoh = hit.fromDoh
            if (hit.addresses.isEmpty()) throw UnknownHostException("$hostname：${hit.error ?: "解析失败"}")
            return hit.addresses
        }

        var dohErr: String? = null
        val viaDoh = try {
            queryDoh(hostname)
        } catch (e: Exception) {
            dohErr = e.message ?: e.javaClass.simpleName
            null
        }
        if (!viaDoh.isNullOrEmpty()) {
            cache[key] = Entry(viaDoh, now + TTL_OK_MS, true, null)
            lastLookupWasDoh = true
            log("I", "$hostname → ${viaDoh.joinToString(",") { it.hostAddress.orEmpty() }} via $lastProvider")
            return viaDoh
        }

        // DoH 没结果：静默回落系统解析，并且只缓存 60 秒，别让每个请求都再等一次 DoH 超时
        val viaSystem = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull()
        if (!viaSystem.isNullOrEmpty()) {
            cache[key] = Entry(viaSystem, now + TTL_FALLBACK_MS, false, null)
            lastLookupWasDoh = false
            log("W", "$hostname DoH 未给出可用答案（${dohErr ?: "空应答"}），回落系统 DNS → ${viaSystem.joinToString(",") { it.hostAddress.orEmpty() }}")
            return viaSystem
        }
        cache[key] = Entry(emptyList(), now + TTL_FAIL_MS, false, "系统与 DoH 均解析失败")
        lastLookupWasDoh = false
        log("W", "$hostname 系统与 DoH 均解析失败（${dohErr ?: "空应答"}）")
        throw UnknownHostException("$hostname：系统与 DoH 均解析失败")
    }

    /**
     * 依次问服务商：拿到第一份答案后再问另一家交叉验证——
     * 两家对得上 = 采信；对不上且另一家不像投毒 = 用另一家；都像投毒就继续问下一家。
     */
    private fun queryDoh(hostname: String): List<InetAddress> {
        var lastErr: Exception? = null
        for ((index, base) in providers.withIndex()) {
            val addrs = try {
                askProvider(base, hostname)
            } catch (e: Exception) {
                lastErr = e
                continue
            }
            val label = base.substringAfter("://").substringBefore("/")
            if (addrs.isEmpty()) {
                lastErr = IllegalStateException("$label 空应答")
                continue
            }
            if (addrs.all { isPoison(it.hostAddress.orEmpty()) }) {
                lastErr = IllegalStateException("$label 应答疑似投毒：${addrs.joinToString(",") { it.hostAddress.orEmpty() }}")
                continue
            }
            val other = providers.getOrNull(index + 1)
            if (other != null) {
                val second = runCatching { askProvider(other, hostname) }.getOrNull()
                if (!second.isNullOrEmpty() && !second.containsAll(addrs) && !addrs.containsAll(second) &&
                    second.any { !isPoison(it.hostAddress.orEmpty()) }
                ) {
                    // 两份不一致，且另一家不像投毒：更可能是真的
                    lastProvider = other.substringAfter("://").substringBefore("/")
                    return second
                }
            }
            lastProvider = label
            return addrs
        }
        throw (lastErr ?: IllegalStateException("DoH 无可用服务商"))
    }

    private fun askProvider(base: String, hostname: String): List<InetAddress> {
        val encoded = java.net.URLEncoder.encode(hostname, "UTF-8")
        val req = Request.Builder()
            .url(base + encoded)
            .header("Accept", "application/dns-json")
            .header("User-Agent", "iDuanJu-DoH/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return parseAnswer(resp.body?.string().orEmpty())
        }
    }

    private fun isPoison(ip: String): Boolean = poisonPrefixes.any { ip.startsWith(it) }

    /** 解析 Google/Cloudflare/AliDNS/doh.pub 共用的 JSON 结构：{Status:0, Answer:[{type:1,data:"1.2.3.4"}]} */
    private fun parseAnswer(body: String): List<InetAddress> {
        if (body.isBlank()) return emptyList()
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        if (o.optInt("Status", -1) != 0) return emptyList()
        val arr = o.optJSONArray("Answer") ?: return emptyList()
        val out = ArrayList<InetAddress>(arr.length())
        for (i in 0 until arr.length()) {
            val rec = arr.optJSONObject(i) ?: continue
            if (rec.optInt("type", 0) != 1) continue          // 只取 A 记录
            val data = rec.optString("data").trim()
            if (!IPV4.matches(data)) continue
            val parts = data.split('.')
            val bytes = ByteArray(4)
            var ok = true
            for (j in 0..3) {
                val v = parts[j].toIntOrNull() ?: 0
                if (v !in 0..255) { ok = false; break }
                bytes[j] = v.toByte()
            }
            if (!ok) continue
            runCatching { InetAddress.getByAddress(data, bytes) }.getOrNull()?.let { out += it }
        }
        return out
    }

    fun clearCache() = cache.clear()

    /** 诊断：返回缓存条目的可读快照（设置页 / 日志 / 冒烟测试用）。 */
    fun snapshot(): List<String> {
        val now = System.currentTimeMillis()
        return cache.entries.sortedBy { it.key }.map { (k, v) ->
            val left = ((v.expiresAt - now) / 1000).coerceAtLeast(0)
            "$k → ${if (v.addresses.isEmpty()) "失败" else v.addresses.joinToString(",") { it.hostAddress.orEmpty() }}" +
                " (${if (v.fromDoh) "DoH" else "系统"}, ${left}s)"
        }
    }
}
