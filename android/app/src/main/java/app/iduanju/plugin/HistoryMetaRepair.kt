package app.iduanju.plugin

import app.iduanju.IdjApp
import app.iduanju.data.Catalog
import app.iduanju.data.LibraryStore
import app.iduanju.data.WatchProgress
import app.iduanju.core.plugin.PluginVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 观看历史「元数据补齐」。
 *
 * 红果云端历史（plugin 的 `accountHistory` / 网页 `/api/pc/watch-history`）只给 `book_id` 和播放进度，
 * 不带书名和封面，于是历史里出现 19 位数字标题 + 空封面（用户 2026-12-02 报的 bug）。
 *
 * 这里在打开观看历史、或账号同步写入历史之后，对缺标题/缺封面的条目按 seriesId 拉一次详情
 * （`Catalog` 会按 id 自动路由到插件 / 红果），把剧名和封面补写回历史。每个条目每进程最多试一次，
 * 失败就留着占位文案（UI 不会显示 id），不会循环重试。
 */
object HistoryMetaRepair {
    /** 一次最多补这么多条：打开历史时不为了几条脏数据把所有请求打满。 */
    private const val MAX_PER_PASS = 8

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private val settled: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    /** 只有插件条目和红果条目能按 id 反查详情；采集站/网盘/TVBox 的 id 不在这里处理。 */
    fun eligible(sid: String): Boolean = PluginVideo.isPlugin(sid) || Catalog.isHongguo(sid)

    fun request() {
        val lib = runCatching { IdjApp.instance.library }.getOrNull() ?: return
        if (!running.compareAndSet(false, true)) return
        scope.launch {
            try {
                repair(lib)
            } catch (_: Throwable) {
                // 补齐是尽力而为，失败不能影响历史列表本身
            } finally {
                running.set(false)
            }
        }
    }

    private suspend fun repair(lib: LibraryStore) {
        val todo: List<WatchProgress> = withContext(Dispatchers.Main) {
            // 先把旧版本当标题存下来的 id 清掉（历史里只留进度，展示走占位文案）。
            lib.scrubIdTitles()
            lib.historyNeedingMeta(MAX_PER_PASS * 2).filter { eligible(it.seriesId) && settled.add(it.seriesId) }.take(MAX_PER_PASS)
        }
        for (p in todo) {
            val meta = withContext(Dispatchers.IO) { lookup(p) }
            if (meta != null && meta.first.isNotEmpty()) {
                withContext(Dispatchers.Main) { lib.patchMeta(p.seriesId, meta.first, meta.second) }
            }
        }
    }

    private fun lookup(p: WatchProgress): Pair<String, String>? {
        val direct = runCatching { Catalog.detail(p.seriesId, web = false) }.getOrNull()
        if (!direct?.title.isNullOrBlank()) return direct.title.trim() to direct.cover.trim()
        // 插件详情拿不到时，红果 book_id 再问一次内置红果源（历史里的 id 就是红果的 book_id）。
        val raw = PluginVideo.parseSid(p.seriesId)?.second ?: return null
        if (raw.isEmpty() || !raw.all { it.isDigit() } || !Catalog.isHongguo(raw)) return null
        val hg = runCatching { IdjApp.instance.hongguo.detail(raw, web = false) }.getOrNull() ?: return null
        if (hg.title.isBlank()) return null
        return hg.title.trim() to hg.cover.trim()
    }
}
