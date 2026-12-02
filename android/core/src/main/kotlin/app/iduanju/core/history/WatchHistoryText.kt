package app.iduanju.core.history

/**
 * 观看历史的标题净化（Android / iOS 共用同一套判定规则）。
 *
 * 红果云端历史（`/api/pc/watch-history`、`/reading/bookapi/read_progress/list/v1/`）回来的条目
 * 经常只有 19 位雪花 id：`book_id` / `series_id` 有，书名和封面没有。历史一旦把这些 id 当标题写进去，
 * 「观看历史」列出的就是一串数字（用户 2026-12-02 报的 bug）。
 *
 * 三条规则：
 * 1. 纯数字 id 永远不算标题；
 * 2. 拿不到标题时 UI 显示占位文案，绝不显示 id；
 * 3. 云端条目没有标题/封面时，合并时保留本地已经拿到的元数据，不要抹掉。
 */
object WatchHistoryText {
    /** 纯数字且长度 ≥ 6：雪花 id / book_id / vid。当标题展示没有任何意义。 */
    private val BARE_ID = Regex("^\\d{6,}$")

    const val PLACEHOLDER = "未知剧集"

    fun isBareId(s: String?): Boolean = BARE_ID.matches((s ?: "").trim())

    /**
     * 可写入历史的标题：空白、纯数字 id、与 seriesId 相同的值一律视为「没有标题」，返回空串。
     */
    fun cleanTitle(title: String?, seriesId: String = ""): String {
        val t = (title ?: "").trim()
        if (t.isEmpty() || isBareId(t)) return ""
        if (seriesId.isNotBlank() && t == seriesId.trim()) return ""
        return t
    }

    /** UI 展示用标题：拿不到真名给占位，绝不把 id 当标题。 */
    fun displayTitle(title: String?, seriesId: String = "", placeholder: String = PLACEHOLDER): String =
        cleanTitle(title, seriesId).ifEmpty { placeholder }

    /**
     * 合并云端条目时保留本地已知元数据。
     * 远端只给 id（标题为空或就是 id、封面为空）时，沿用本地已知的剧名/封面。
     */
    fun mergeMeta(
        localTitle: String,
        localCover: String,
        incomingTitle: String,
        incomingCover: String,
        seriesId: String = "",
    ): Pair<String, String> {
        val incoming = cleanTitle(incomingTitle, seriesId)
        val local = cleanTitle(localTitle, seriesId)
        val title = when {
            incoming.isNotEmpty() -> incomingTitle.trim()
            local.isNotEmpty() -> localTitle.trim()
            else -> ""
        }
        val cover = if (incomingCover.isNotBlank()) incomingCover.trim() else localCover.trim()
        return title to cover
    }
}
