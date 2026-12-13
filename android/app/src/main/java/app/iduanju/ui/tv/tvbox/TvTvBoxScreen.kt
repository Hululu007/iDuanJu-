package app.iduanju.ui.tv.tvbox

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.iduanju.IdjApp
import app.iduanju.core.tvbox.VodCategory
import app.iduanju.core.tvbox.VodItem
import app.iduanju.data.Catalog
import app.iduanju.tvbox.ImportResult
import app.iduanju.tvbox.SitePane
import app.iduanju.tvbox.TVBoxHubModel
import app.iduanju.tvbox.TVBoxRepo
import app.iduanju.tvbox.TVBoxSiteRef
import app.iduanju.ui.Routes
import app.iduanju.ui.theme.IdjThemeColors
import app.iduanju.ui.tv.TvKey
import app.iduanju.ui.tv.TvKeys
import app.iduanju.ui.tv.TvRoutes
import app.iduanju.ui.tv.components.LocalTvOverlayHost
import app.iduanju.ui.tv.components.TvButton
import app.iduanju.ui.tv.components.TvButtonTone
import app.iduanju.ui.tv.components.TvChip
import app.iduanju.ui.tv.components.TvChipRow
import app.iduanju.ui.tv.components.TvEmptyState
import app.iduanju.ui.tv.components.TvIcon
import app.iduanju.ui.tv.components.TvIconView
import app.iduanju.ui.tv.components.TvMenuOption
import app.iduanju.ui.tv.components.TvTextEntrySpec
import app.iduanju.ui.tv.components.openTextEntry
import app.iduanju.ui.tv.focus.LocalTvNavigate
import app.iduanju.ui.tv.focus.LocalTvRegistry
import app.iduanju.ui.tv.focus.LocalTvToast
import app.iduanju.ui.tv.focus.TvMemory
import app.iduanju.ui.tv.focus.TvPage
import app.iduanju.ui.tv.focus.TvPageKeys
import app.iduanju.ui.tv.focus.TvPageMemory
import app.iduanju.ui.tv.focus.TvPageShell
import app.iduanju.ui.tv.focus.tvFocus
import app.iduanju.ui.tv.theme.TvDimens
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 「全部」不是一个站点分类，而是各站点首页推荐的合并视图。 */
private const val ALL = "\u0000全部"
private const val CAT_ZONE = "tvbox:cats"
private const val GRID_ZONE = "tvbox:grid"
private const val HEAD_ZONE = "tvbox:head"
private const val SITES_KEY = "tvbox:sites"
private const val GRID_GAP_DP = 14
private const val MAX_COLUMNS = 7
private const val MIN_COLUMNS = 3
/** 站点迟迟不出结果就显示「暂不可用」占位，其它站点照常显示。 */
private const val SITE_TIMEOUT_MS = 12_000L
private const val EMPTY_ADD_KEY = "tvbox:add:url"

/**
 * 分类条的规范分类：各站点自己的分类名归并到这几个桶里（站点叫「连续剧」「电视剧」都算「剧集」）。
 * 一个桶只有至少一个站点有同名分类时才出现在分类条上。
 */
private val CATEGORY_ALIASES: List<Pair<String, List<String>>> = listOf(
    "电影" to listOf("电影", "影片", "片库"),
    "剧集" to listOf("剧集", "连续剧", "电视剧", "国产剧", "美剧", "韩剧"),
    "动漫" to listOf("动漫", "动画", "番剧", "国漫", "日漫"),
    "综艺" to listOf("综艺", "真人秀"),
    "短剧" to listOf("短剧", "微短剧", "竖屏"),
)

private fun aliasesFor(label: String): List<String> = CATEGORY_ALIASES.firstOrNull { it.first == label }?.second.orEmpty()

/** 站点分类里与规范分类对应的那一个（取第一个命中）。 */
private fun matchCategory(categories: List<VodCategory>, aliases: List<String>): VodCategory? {
    if (aliases.isEmpty()) return null
    aliases.forEach { a -> categories.firstOrNull { it.name.contains(a, ignoreCase = true) }?.let { return it } }
    return null
}

private fun chipKey(id: String) = "tvbox:cat:$id"

private fun cardKey(item: VodItem) = "tvbox:card:${item.uid}:${item.id}"

/** 站点是否已经有结果（用于「加载中 / 已加载」与超时判定）。 */
private fun siteReady(selected: String, pane: SitePane, cat: VodCategory?): Boolean =
    if (selected == ALL) pane.home != null || pane.error != null
    else if (cat == null) true
    else pane.list(cat.id, pane.picked(cat.id)).let { it.page > 0 || it.error != null }

private fun itemsFor(selected: String, pane: SitePane, cat: VodCategory?): List<VodItem> =
    if (selected == ALL) pane.home?.items.orEmpty()
    else cat?.let { pane.list(it.id, pane.picked(it.id)).items }.orEmpty()

/**
 * 影视仓（左导航第 5 项）：TVBox 订阅的一等入口。
 *
 * 「全部」= 各站点首页推荐的合并网格（每个站点自成一行组，失败的站点原地留一行占位）；
 * 具体分类 = 把规范分类映射到每个站点自己的分类 id 后合并。分类条、网格、顶栏各占一个焦点分区，
 * 每个分类有独立的滚动状态，切换分类后列表就绪时回到顶部（事件驱动，不数帧）。
 */
@Composable
fun TvTvBoxScreen() {
    val store = IdjApp.instance.tvbox
    val model = viewModel<TVBoxHubModel>()
    val adult = IdjApp.instance.cms.adultUnlocked
    val repo = store.activeRepo
    // 配置换了一版，旧的站点面板必须重建（与手机端同一约定）
    remember(repo?.id, repo?.record?.updatedAt, repo?.record?.trust) { model.sync(repo); true }
    val sites = remember(repo, adult, repo?.trusted) {
        val trusted = repo?.trusted == true
        repo?.let { store.visibleSites(it, adult) }.orEmpty().filter { !it.site.kind.isCode || trusted }
    }
    var selected by rememberSaveable { mutableStateOf(ALL) }
    var onlySite by rememberSaveable { mutableStateOf<String?>(null) }

    TvPage(routeKey = TvRoutes.TVBOX, initialFocus = {
        when {
            !store.loaded || repo == null || sites.isEmpty() -> EMPTY_ADD_KEY
            else -> chipKey(selected)
        }
    }) { memory ->
        when {
            !store.loaded -> TvPageShell { LoadingNote("正在读取影视仓配置…") }
            repo == null -> TvPageShell { NoRepoBlock() }
            sites.isEmpty() -> TvPageShell {
                val scope = rememberCoroutineScope()
                TvEmptyState(
                    title = "「${repo.name}」里没有可用的站点",
                    message = "站点可能在手机上被关掉了，或者这个配置只有需要信任的脚本站点。",
                    action = Triple("重新读取", "tvbox:sites:reload", { scope.launch { store.reloadFromDisk() } }),
                    icon = TvIcon.Dns,
                )
            }
            else -> TvBoxBody(
                repo = repo,
                sites = sites,
                model = model,
                selected = selected,
                onSelect = { selected = it },
                onlySite = onlySite,
                onOnlySite = { onlySite = it },
                memory = memory,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------- body

@Composable
private fun TvBoxBody(
    repo: TVBoxRepo,
    sites: List<TVBoxSiteRef>,
    model: TVBoxHubModel,
    selected: String,
    onSelect: (String) -> Unit,
    onlySite: String?,
    onOnlySite: (String?) -> Unit,
    memory: TvPageMemory,
) {
    val host = LocalTvOverlayHost.current
    val toast = LocalTvToast.current
    val navigate = LocalTvNavigate.current
    val registry = LocalTvRegistry.current
    val scope = rememberCoroutineScope()
    val scoped = remember(sites, onlySite) { if (onlySite == null) sites else sites.filter { it.uid == onlySite } }
    val panes = scoped.map { it to model.site(it.uid) }
    val uidKey = scoped.joinToString(",") { it.uid }

    // 分类条要靠每个站点的首页分类，所以先把首页都拉起来
    LaunchedEffect(repo.id, uidKey) { panes.forEach { (_, pane) -> pane.ensure() } }

    val chips = buildList {
        add(ALL)
        CATEGORY_ALIASES.forEach { (label, aliases) ->
            if (panes.any { (_, pane) -> matchCategory(pane.home?.categories.orEmpty(), aliases) != null }) add(label)
        }
    }
    val homesSettled = panes.all { (_, pane) -> pane.home != null || pane.error != null }
    val chipsKey = chips.joinToString("|")
    LaunchedEffect(chipsKey, selected, homesSettled) {
        if (homesSettled && selected !in chips) onSelect(ALL)
    }

    val rows = panes.map { (site, pane) ->
        val cat = if (selected == ALL) null else matchCategory(pane.home?.categories.orEmpty(), aliasesFor(selected))
        Triple(site, pane, cat)
    }
    val viewKey = "$selected|$uidKey"
    LaunchedEffect(viewKey) { rows.forEach { (_, pane, cat) -> cat?.let { pane.list(it.id, pane.picked(it.id)).ensure() } } }

    // 超时判定：等所有站点就绪，或者等满 SITE_TIMEOUT_MS，还没结果的站点标记为暂不可用
    val timedOut = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(viewKey) {
        timedOut.clear()
        val started = System.currentTimeMillis()
        while (System.currentTimeMillis() - started < SITE_TIMEOUT_MS) {
            if (rows.all { (_, pane, cat) -> siteReady(selected, pane, cat) }) return@LaunchedEffect
            delay(400)
        }
        rows.forEach { (site, pane, cat) -> if (!siteReady(selected, pane, cat)) timedOut[site.uid] = true }
    }

    val firstBlockUid = rows.firstOrNull { (_, _, cat) -> selected == ALL || cat != null }?.first?.uid
    val firstCard = rows.firstNotNullOfOrNull { (_, pane, cat) -> itemsFor(selected, pane, cat).firstOrNull() }
    val loading = rows.any { (_, pane, cat) -> !siteReady(selected, pane, cat) }
    val anyItems = rows.any { (_, pane, cat) -> itemsFor(selected, pane, cat).isNotEmpty() }
    val scroll = TvMemory.stateOf(memory, "grid:$selected") { ScrollState(0) }
    var pinTop by remember { mutableStateOf(false) }
    // 切分类回顶：等新分类有内容再回顶一次（不是数帧），返回详情页时 pinTop 为 false，不动位置
    LaunchedEffect(selected, pinTop, anyItems) {
        if (!pinTop || !anyItems) return@LaunchedEffect
        withFrameNanos { }
        scroll.scrollTo(0)
        pinTop = false
    }

    val openItem: (VodItem) -> Unit = { item ->
        when {
            item.action.isNotEmpty() -> model.action(item)
            item.folder -> toast.show("这是二级分类，请在手机上展开")
            else -> {
                Catalog.rememberPreview(item.sid, item.title, item.cover)
                navigate(Routes.detail(item.sid))
            }
        }
    }

    val refresh = {
        if (selected == ALL) rows.forEach { (_, pane, _) -> pane.load(true) }
        else rows.forEach { (_, pane, cat) -> cat?.let { pane.list(it.id, pane.picked(it.id)).load(true) } }
        toast.show("正在刷新「${if (selected == ALL) "推荐" else selected}」")
    }

    // 遥控器菜单键：当前卡片 → 更多操作（OK 是「按下即进详情」，长按在现有分发器里收不到重复事件）
    val itemsByKey = HashMap<String, VodItem>()
    rows.forEach { (_, pane, cat) -> itemsFor(selected, pane, cat).forEach { itemsByKey[cardKey(it)] = it } }
    TvPageKeys { event ->
        if (TvKeys.from(event) != app.iduanju.ui.tv.TvKey.Menu || !TvKeys.isKeyDown(event)) return@TvPageKeys false
        val focusedKey = registry.currentKey ?: return@TvPageKeys false
        val item = itemsByKey[focusedKey] ?: return@TvPageKeys false
        val others = scoped.filter { it.uid != item.uid && it.site.searchable }
        host.menu(item.title, item.remark.ifEmpty { null }, listOf(
            TvMenuOption("open", "查看详情", detail = "在详情页选线路播放") { openItem(item) },
            TvMenuOption("source", "换个站点找这部", detail = if (others.isEmpty()) "本仓没有其它可搜索站点" else "在其它 ${others.size} 个站点里找") {
                findElsewhere(item, others.map { it.uid }, host, toast, scope) { openItem(it) }
            },
            TvMenuOption("refresh", "刷新这个分类") { refresh() },
        ))
        true
    }

    Column(Modifier.fillMaxSize().padding(start = TvDimens.contentLeft, end = TvDimens.safeX, top = TvDimens.safeY)) {
        TvBoxHeader(
            repo = repo,
            siteCount = sites.size,
            loading = loading,
            onlySite = onlySite,
            onOpenSites = {
                host.menu("影视仓 · ${repo.name}", "${sites.size} 个站点", buildList {
                    add(TvMenuOption("site:all", "全部站点", detail = "${sites.size} 个站点合并显示", isSelected = onlySite == null) { onOnlySite(null) })
                    sites.forEach { site ->
                        val pane = model.site(site.uid)
                        val state = when {
                            pane.error != null -> "暂不可用"
                            pane.home != null -> "已加载"
                            else -> "加载中"
                        }
                        add(TvMenuOption("site:${site.uid}", site.site.name, detail = state, isSelected = onlySite == site.uid) { onOnlySite(site.uid) })
                    }
                })
            },
        )
        TvChipRow(Modifier.padding(top = TvDimens.spaceSm, bottom = TvDimens.spaceSm)) {
            chips.forEach { id ->
                key(id) {
                    TvChip(
                        key = chipKey(id),
                        label = if (id == ALL) "全部" else id,
                        onClick = {
                            if (id != selected) {
                                onSelect(id)
                                pinTop = true
                            }
                        },
                        isSelected = id == selected,
                        zone = CAT_ZONE,
                        // 分类条的上下都走显式目标：垂直空间搜索在这条横向滚动行上找不到它（实测按上/下会跳过分类条）
                        nav = buildMap {
                            put(TvKey.Direction.Up, SITES_KEY)
                            firstCard?.let { put(TvKey.Direction.Down, cardKey(it)) }
                        },
                    )
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val gap = GRID_GAP_DP.dp
            val columns = ((maxWidth + gap) / (TvDimens.posterWidth + gap)).toInt().coerceIn(MIN_COLUMNS, MAX_COLUMNS)
            val cardWidth = (maxWidth - gap * (columns - 1)) / columns
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = TvDimens.pageBottom),
                verticalArrangement = Arrangement.spacedBy(TvDimens.spaceXl),
            ) {
                if (!anyItems && !loading) {
                    TvEmptyState(
                        title = "这里还没有内容",
                        message = if (selected == ALL) "站点没有返回推荐内容，换个分类试试。" else "「$selected」在已加载的站点里没有结果。",
                        action = Triple("刷新", "tvbox:empty:refresh", refresh),
                        icon = TvIcon.Dns,
                    )
                }
                rows.forEach { (site, pane, cat) ->
                    val items = itemsFor(selected, pane, cat)
                    // 站点没有这个分类：整个站点跳过（不是失败）
                    if (selected == ALL || cat != null) {
                        val failed = items.isEmpty() && (pane.error != null || timedOut[site.uid] == true)
                        when {
                            failed -> SiteNoteRow(
                                text = "「${site.site.name}」暂不可用" + (pane.error?.let { " · $it" } ?: ""),
                                actionKey = "tvbox:retry:${site.uid}",
                                actionLabel = "重试",
                            ) {
                                timedOut.remove(site.uid)
                                pane.load(true)
                            }
                            items.isEmpty() -> SiteNoteRow(text = "正在加载「${site.site.name}」…")
                            else -> items.chunked(columns).forEachIndexed { rowIndex, chunk ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                    chunk.forEach { item ->
                                        key(item.sid) {
                                            // 第一块的第一行：上行直接回当前分类胶囊（垂直搜索会跳过分类条）
                                            val up = if (site.uid == firstBlockUid && rowIndex == 0) chipKey(selected) else null
                                            TvBoxPoster(item, cardWidth, up) { openItem(item) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (anyItems) {
                    TvButton(
                        key = "tvbox:more",
                        text = if (selected == ALL) "刷新推荐" else "加载更多（下一页）",
                        onClick = {
                            rows.forEach { (_, pane, cat) ->
                                if (selected == ALL) pane.load(true) else cat?.let { pane.list(it.id, pane.picked(it.id)).load() }
                            }
                        },
                        modifier = Modifier.padding(top = TvDimens.spaceSm),
                    )
                }
            }
        }
    }
}

/** 顶栏：「影视仓 · 仓名」+ 右侧站点数与加载状态（可聚焦，打开站点列表）。 */
@Composable
private fun TvBoxHeader(repo: TVBoxRepo, siteCount: Int, loading: Boolean, onlySite: String?, onOpenSites: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = TvDimens.spaceXs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceLg)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("影视仓 · ${repo.name}", color = IdjThemeColors.text, fontSize = TvDimens.textHero, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (onlySite == null) "全部站点合并显示 · 菜单键看当前项操作" else "只看一个站点 · 菜单键看当前项操作",
                color = IdjThemeColors.secondary, fontSize = TvDimens.textMeta, maxLines = 1,
            )
        }
        TvChip(
            key = SITES_KEY,
            label = "$siteCount 个站点 · ${if (loading) "加载中" else "已加载"}",
            onClick = onOpenSites,
            isSelected = onlySite != null,
            zone = HEAD_ZONE,
        )
    }
}

/** 一行说明（加载中 / 某站点暂不可用），带可选的重试按钮。 */
@Composable
private fun SiteNoteRow(text: String, actionKey: String? = null, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TvDimens.cardRadius)).background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = TvDimens.spaceLg, vertical = TvDimens.spaceMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceMd),
    ) {
        Text(text, color = IdjThemeColors.secondary, fontSize = TvDimens.textBody, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (actionKey != null && actionLabel != null) TvButton(actionKey, actionLabel, onAction, tone = TvButtonTone.Primary)
    }
}

@Composable
private fun LoadingNote(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = TvDimens.spaceXxl), verticalArrangement = Arrangement.spacedBy(TvDimens.spaceSm), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = IdjThemeColors.secondary, fontSize = TvDimens.textBody)
    }
}

/** 还没有影视仓：从网址添加（含手机扫码）两个入口。 */
@Composable
private fun NoRepoBlock() {
    val host = LocalTvOverlayHost.current
    val toast = LocalTvToast.current
    val scope = rememberCoroutineScope()
    val store = IdjApp.instance.tvbox
    val onImport: (String) -> Unit = { url ->
        val text = url.trim()
        if (text.isNotEmpty()) scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { store.importUrl(text) } }
            result.fold(
                onSuccess = { r ->
                    when (r) {
                        is ImportResult.Imported -> {
                            store.select(r.repo.id)
                            val parts = buildList {
                                if (r.repo.sites.isNotEmpty()) add("${r.repo.sites.size} 个站点")
                                if (r.repo.lives.isNotEmpty()) add("${r.repo.lives.size} 个直播源")
                            }.joinToString(" · ").ifEmpty { "0 个站点" }
                            toast.show("已添加影视仓「${r.repo.name}」（$parts）")
                        }
                        is ImportResult.Depot -> toast.show("这是多仓地址，请到手机上选择具体配置")
                        is ImportResult.Attachment -> toast.show("已保存附件「${r.name}」")
                    }
                },
                onFailure = { toast.show(it.message ?: "导入失败") },
            )
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(top = TvDimens.spaceXxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TvDimens.spaceMd),
    ) {
        TvIconView(TvIcon.Dns, tint = IdjThemeColors.accent, size = 36.dp)
        Text("还没有添加影视仓", color = IdjThemeColors.text, fontSize = TvDimens.textHero, fontWeight = FontWeight.ExtraBold)
        Text("影视仓是 TVBox 订阅：导入一个配置地址，就能看它提供的全部站点。", color = IdjThemeColors.secondary, fontSize = TvDimens.textBody)
        Spacer(Modifier.height(TvDimens.spaceSm))
        Row(horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceMd)) {
            TvButton(
                key = EMPTY_ADD_KEY,
                text = "从网址添加",
                tone = TvButtonTone.Primary,
                onClick = {
                    openTextEntry(host, TvTextEntrySpec(
                        title = "从网址添加影视仓",
                        placeholder = "粘贴配置地址（http / https / clan://…）",
                        snippets = listOf("https://", "http://", ".json"),
                        onSubmit = onImport,
                    ))
                },
            )
            TvButton(
                key = "tvbox:add:qr",
                text = "扫码在手机上添加",
                onClick = {
                    openTextEntry(host, TvTextEntrySpec(
                        title = "扫码在手机上添加影视仓",
                        placeholder = "用手机扫右侧二维码，粘贴配置地址发送过来",
                        snippets = listOf("https://", "http://"),
                        onSubmit = onImport,
                    ))
                },
            )
        }
    }
}

/** 海报卡（3:4）：右上角清晰度角标、右下角片名；焦点环由 tvFocus 画。 */
@Composable
private fun TvBoxPoster(item: VodItem, width: Dp, upKey: String? = null, onClick: () -> Unit) {
    val c = IdjThemeColors
    val shape = RoundedCornerShape(TvDimens.posterRadius)
    val nav = if (upKey != null) mapOf(TvKey.Direction.Up to upKey) else emptyMap()
    val focus = tvFocus(key = cardKey(item), onClick = onClick, shape = shape, zone = GRID_ZONE, nav = nav)
    Box(focus.modifier.width(width).aspectRatio(3f / 4f).clip(shape).background(c.elevated).border(1.dp, c.cardBorder, shape)) {
        var unavailable by remember(item.cover) { mutableStateOf(false) }
        if (item.cover.isBlank() || unavailable) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(item.title.take(2), color = c.text.copy(alpha = 0.78f), fontSize = TvDimens.textBody, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        } else {
            val ctx = LocalContext.current
            val req = remember(item.cover) { ImageRequest.Builder(ctx).data(item.cover).size(300, 400).build() }
            AsyncImage(req, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { unavailable = true })
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.58f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.86f))))
        badgeOf(item.remark)?.let { badge ->
            Text(
                badge, color = Color.White, fontSize = TvDimens.textSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Text(
            item.title,
            color = if (focus.focused) c.accent else Color.White,
            fontSize = TvDimens.textSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
        )
    }
}

/** 角标只留能一眼看懂的清晰度，其它备注截短。 */
private fun badgeOf(remark: String): String? {
    val r = remark.trim()
    if (r.isEmpty()) return null
    return when {
        r.contains("4K", true) || r.contains("2160") -> "4K"
        r.contains("1080", true) || r.contains("HD", true) || r.contains("高清") -> "HD"
        else -> r.take(6)
    }
}

/** 换个站点找这部：在本仓其它可搜索站点里按片名找同名条目。 */
private fun findElsewhere(
    item: VodItem,
    uids: List<String>,
    host: app.iduanju.ui.tv.components.TvOverlayHost,
    toast: app.iduanju.ui.tv.focus.TvToast,
    scope: kotlinx.coroutines.CoroutineScope,
    onOpen: (VodItem) -> Unit,
) {
    if (uids.isEmpty()) {
        toast.show("这个仓里没有其它可搜索的站点")
        return
    }
    toast.show("正在其它站点找《${item.title}》…")
    scope.launch {
        val hits = mutableListOf<Pair<String, VodItem>>()
        runCatching {
            IdjApp.instance.tvbox.engine.searchAll(uids, item.title).collect { hit ->
                val name = hit.ref.site.name
                hit.items.firstOrNull { it.title == item.title }?.let { hits += name to it }
            }
        }
        when {
            hits.isEmpty() -> toast.show("其它站点没有找到《${item.title}》")
            hits.size == 1 -> {
                toast.show("在「${hits[0].first}」找到了")
                onOpen(hits[0].second)
            }
            else -> host.menu(
                item.title,
                "换源 · ${hits.size} 个站点有这部",
                hits.map { (name, vod) -> TvMenuOption("src:${vod.sid}", name, detail = vod.remark.ifEmpty { null }) { onOpen(vod) } },
            )
        }
    }
}
