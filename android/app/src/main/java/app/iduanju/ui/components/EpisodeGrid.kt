package app.iduanju.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.ui.theme.IdjColors
import app.iduanju.ui.theme.IdjThemeColors

/** Episode naming shared by the detail page and the player panel. */
object EpisodeNames {
    private val numeric = Regex("""^(第?\s*0*\d{1,4}\s*[集话話回期章]?|[eE][pP]?\s*\d{1,4}|[sS]\d{1,2}[eE]\d{1,4})$""")

    /** Titles that say more than a number ("HD中字", "20240101期", "正片"): these lists get text cells. */
    fun textual(episodes: List<HGEpisode>): Boolean = episodes.any { val t = it.title.trim(); t.isNotEmpty() && !numeric.matches(t) }

    fun cell(ep: HGEpisode, textual: Boolean): String = if (textual) ep.title.trim().ifEmpty { "第 ${ep.ep} 集" } else "${ep.ep}"

    /** Titles long enough that a 3-column, 2-line cell cuts them off — those lists widen their cells. */
    fun longTitles(episodes: List<HGEpisode>): Boolean = episodes.any { it.title.trim().length > 9 }

    /** Source titles that carry a file name (「[15.21GB] 【极限2026】…」): one cell per row, four lines. */
    fun veryLongTitles(episodes: List<HGEpisode>): Boolean = episodes.any { it.title.trim().length > 22 }

    /** "第 3 集", or the source's own title when it is not just a number. */
    fun full(ep: HGEpisode): String {
        val t = ep.title.trim()
        return if (t.isEmpty() || numeric.matches(t)) "第 ${ep.ep} 集" else t
    }
}

/**
 * One episode cell: 44 dp, radius 12, current = accent tint + line + dot. [onGlass] keeps it a plain well, for grids
 * that already sit on a glass panel.
 */
@Composable
fun EpisodeCell(text: String, current: Boolean, modifier: Modifier = Modifier, textual: Boolean = false, colors: IdjColors = IdjThemeColors, label: String? = null, maxLines: Int = if (textual) 2 else 1, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val full = (label ?: text).trim()
    // Long-press shows the untruncated source title (file-name sources crop even a 1-column cell).
    var showFull by remember(text) { mutableStateOf(false) }
    val press = Modifier.pressLongClick(
        0.94f, label = label,
        longLabel = if (textual) "查看完整名称" else null,
        onLongClick = { if (textual && full.isNotEmpty()) showFull = true },
        onClick = onClick,
    )
    Box(
        modifier.heightIn(min = 44.dp).clip(shape)
            .background(if (current) colors.accentSoft else colors.glass)
            .then(if (current) Modifier.border(1.dp, colors.accentLine, shape) else Modifier)
            .then(press)
            .semantics { selected = current },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = if (current) colors.accent else if (colors.dark) Color.White.copy(0.94f) else colors.text,
            fontSize = if (textual) 13.sp else 15.sp, lineHeight = if (textual) 17.sp else 20.sp, fontWeight = FontWeight.SemiBold,
            maxLines = if (textual) maxLines else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = if (textual) Modifier.padding(horizontal = 8.dp, vertical = 6.dp) else Modifier,
        )
        if (current) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(5.dp).clip(CircleShape).background(colors.accent))
    }
    if (showFull) EpisodeNameDialog(full) { showFull = false }
}

/** Full source title of one episode, with copy, for cells that cannot show it all. */
@Composable
private fun EpisodeNameDialog(full: String, onDismiss: () -> Unit) {
    val c = IdjThemeColors
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    GlassAlert(
        onDismissRequest = onDismiss,
        title = "完整名称",
        actions = listOf(
            DialogAction("复制", ButtonTone.Glass, onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(full)); onDismiss() }),
            DialogAction("关闭", ButtonTone.Primary, onClick = onDismiss),
        ),
    ) {
        Text(full, color = c.text, fontSize = 14.sp, lineHeight = 21.sp)
    }
}

/** Columns for textual cells, from the number grid's columns. */
fun textColumns(numberColumns: Int): Int = when { numberColumns >= 10 -> 5; numberColumns >= 8 -> 4; else -> 3 }

/** Fixed-column rows for grids inside an already scrolling page. */
@Composable
fun EpisodeRows(
    episodes: List<HGEpisode>, range: List<Int>, columns: Int, current: Int?, textual: Boolean, modifier: Modifier = Modifier, gap: Dp = 8.dp,
    colors: IdjColors = IdjThemeColors, maxLines: Int = if (textual) 2 else 1, onPick: (Int) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        range.chunked(columns).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { i ->
                    val ep = episodes[i]
                    EpisodeCell(EpisodeNames.cell(ep, textual), i == current, Modifier.weight(1f).fillMaxHeight(), textual, colors, label = EpisodeNames.full(ep), maxLines = maxLines) { onPick(i) }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
