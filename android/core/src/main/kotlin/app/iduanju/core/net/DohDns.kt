package app.iduanju.core.net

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
 * 1. 走 JSON API 而不是 RFC 8484 二进制：`doh.pub`（腾讯，实测国内返回真 IP）→ `dns.alidns.com`（阿里，备用）
 *    → `cloudflare-dns.com`（海外 / 出差）。任何一家返回的 A 记录全部落在投毒名单里，就当它被污染，换下一家。
 * 2. 5 分钟内存缓存（成功）；失败也缓存 60 秒，避免对同一个解析不了的域名反复等超时（每个请求都卡 4 秒会很卡）。
 * 3. **任何失败都静默回落系统 DNS**：DoH 挂了、被代理拦了、机场不给 443 的时候，绝不能连带把整个 App 弄断网。
 * 4. 解释器自己的 OkHttp 客户端显式用 `Dns.SYSTEM` 引导（bootstrap），否则会递归解析 dns.alidns.com 自己。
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

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(Dns.SYSTEM)                     // 引导：解析 DoH 服务器自己的域名，绝不递归进来
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val providers = listOf(
        // 实测（小米9 / 2026-12）：阿里 DoH 对大量被墙域名会返回投毒 IP（如 221.228.32.13、66.254.114.41），
        // 腾讯 doh.pub 同一批域名返回的是真 IP（Cloudflare 段），所以腾讯排第一、阿里作备用、Cloudflare 最后回落。
        "https://doh.pub/dns-query?type=1&name=",
        "https://dns.alidns.com/resolve?type=1&name=",
        "https://cloudflare-dns.com/dns-query?type=1&name=",
    )

    /**
     * 长期被用来做 DNS 投毒 / 黑洞的固定地址（多个公开投毒列表的交集）。
     * 某家 DoH 返回的 A 记录**全部**落在里面时，视为这家被污染，继续问下一家。
     */
    private val poison = setOf(
        "221.228.32.13", "243.185.187.39", "59.24.3.173", "203.98.7.65", "46.82.174.68",
        "78.16.49.15", "8.7.198.45", "93.46.8.89", "159.106.121.75", "37.61.54.158",
        "4.36.66.178", "64.33.88.161", "64.33.99.47", "64.66.163.251", "65.104.202.252",
        "65.160.219.113", "66.45.252.237", "72.14.205.99", "72.14.205.104", "128.121.126.139",
        "159.24.3.173", "169.208.98.102", "173.201.216.6",
    )

    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /** 测试/诊断用：最近一次真实走 DoH 的结果，UI 或日志可以读它。 */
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

        val viaDoh = runCatching { queryDoh(hostname) }.getOrNull()
        if (!viaDoh.isNullOrEmpty()) {
            cache[key] = Entry(viaDoh, now + TTL_OK_MS, true, null)
            lastLookupWasDoh = true
            return viaDoh
        }

        // DoH 没结果：静默回落系统解析，并且只缓存 60 秒，别让每个请求都再等一次 DoH 超时
        val viaSystem = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull()
        if (!viaSystem.isNullOrEmpty()) {
            cache[key] = Entry(viaSystem, now + TTL_FALLBACK_MS, false, null)
            lastLookupWasDoh = false
            return viaSystem
        }
        cache[key] = Entry(emptyList(), now + TTL_FAIL_MS, false, "系统与 DoH 均解析失败")
        lastLookupWasDoh = false
        throw UnknownHostException("$hostname：系统与 DoH 均解析失败")
    }

    /** 逐个 DoH 服务商试；任何异常都不外抛（由 lookup 决定回落）。 */
    private fun queryDoh(hostname: String): List<InetAddress> {
        val encoded = java.net.URLEncoder.encode(hostname, "UTF-8")
        var lastErr: Exception? = null
        for (base in providers) {
            val req = Request.Builder()
                .url(base + encoded)
                .header("Accept", "application/dns-json")
                .header("User-Agent", "iDuanJu-DoH/1.0")
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val addrs = parseAnswer(body)
                    // 全部命中投毒名单 = 这家被污染，换下一家
                    if (addrs.isNotEmpty() && addrs.none { it.hostAddress !in poison }) {
                        lastErr = IllegalStateException("可疑投毒应答 ${addrs.joinToString(",") { it.hostAddress.orEmpty() }}")
                        return@use
                    }
                    if (addrs.isNotEmpty()) {
                        lastProvider = base.substringBefore("?").substringAfter("://")
                        return addrs
                    }
                    lastErr = IllegalStateException("空应答")
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw (lastErr ?: IllegalStateException("DoH 无可用服务商"))
    }

    /** 解析 Google/Cloudflare/AliDNS 共用的 JSON 结构：{Status:0, Answer:[{type:1,data:"1.2.3.4"}]} */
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
