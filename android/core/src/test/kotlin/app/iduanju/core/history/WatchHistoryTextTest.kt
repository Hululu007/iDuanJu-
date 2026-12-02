package app.iduanju.core.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 回归：红果云端历史只带 id 时，历史里不能出现 19 位数字标题。 */
class WatchHistoryTextTest {
    private val sid = "7701914287287045145"

    @Test fun bareSnowflakeIsNotATitle() {
        assertTrue(WatchHistoryText.isBareId(sid))
        assertTrue(WatchHistoryText.isBareId("  $sid "))
        assertFalse(WatchHistoryText.isBareId("月薪八千被嫌弃"))
        assertFalse(WatchHistoryText.isBareId("1930"))
        assertEquals("", WatchHistoryText.cleanTitle(sid, sid))
        assertEquals("", WatchHistoryText.cleanTitle("", sid))
        assertEquals("", WatchHistoryText.cleanTitle(null, sid))
    }

    @Test fun cleanTitleKeepsRealNames() {
        assertEquals("月薪八千被嫌弃", WatchHistoryText.cleanTitle(" 月薪八千被嫌弃 ", sid))
        // 剧名本身是数字结尾（如「1998」）也照常保留，只要不是整串 id
        assertEquals("第1998章", WatchHistoryText.cleanTitle("第1998章", sid))
    }

    @Test fun displayTitleNeverShowsId() {
        assertEquals(WatchHistoryText.PLACEHOLDER, WatchHistoryText.displayTitle(sid, sid))
        assertEquals(WatchHistoryText.PLACEHOLDER, WatchHistoryText.displayTitle("", sid))
        assertEquals("月薪八千被嫌弃", WatchHistoryText.displayTitle("月薪八千被嫌弃", sid))
    }

    @Test fun mergeKeepsLocalMetaWhenCloudOnlyHasIds() {
        val (title, cover) = WatchHistoryText.mergeMeta(
            localTitle = "月薪八千被嫌弃",
            localCover = "https://img/cover.jpg",
            incomingTitle = sid,
            incomingCover = "",
            seriesId = sid,
        )
        assertEquals("月薪八千被嫌弃", title)
        assertEquals("https://img/cover.jpg", cover)
    }

    @Test fun mergeTakesCloudMetaWhenItIsReal() {
        val (title, cover) = WatchHistoryText.mergeMeta(
            localTitle = "",
            localCover = "",
            incomingTitle = "灵葫仙缘：凡夫问道",
            incomingCover = "https://img/linghu.jpg",
            seriesId = sid,
        )
        assertEquals("灵葫仙缘：凡夫问道", title)
        assertEquals("https://img/linghu.jpg", cover)
    }

    @Test fun mergeFillsMissingCoverFromCloud() {
        val (title, cover) = WatchHistoryText.mergeMeta(
            localTitle = "月薪八千被嫌弃",
            localCover = "",
            incomingTitle = "",
            incomingCover = "https://img/new.jpg",
            seriesId = sid,
        )
        assertEquals("月薪八千被嫌弃", title)
        assertEquals("https://img/new.jpg", cover)
    }
}
