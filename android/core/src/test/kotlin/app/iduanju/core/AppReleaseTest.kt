package app.iduanju.core

import app.iduanju.core.update.AppRelease
import org.junit.Assert.*
import org.junit.Test

class AppReleaseTest {
    private fun rel(tag: String, apk: Boolean = true, draft: Boolean = false) = """{"tag_name":"$tag","name":"n $tag","draft":$draft,"prerelease":true,
        "body":"### 修复\n- **a**\n\n### 校验\n```\nSHA256 x\n```","html_url":"https://github.com/x/$tag",
        "assets":[${if (apk) """{"name":"iDuanJu-$tag.apk","size":123,"digest":"sha256:ABCD","browser_download_url":"https://dl/$tag.apk"}""" else """{"name":"x.ipa"}"""}]}"""

    @Test fun parseAndCompare() {
        assertEquals(listOf(1, 5, 4), AppRelease.parseVersion("v1.5.4-android"))
        assertEquals(listOf(1, 5, 3), AppRelease.parseVersion("1.5.3-android"))
        assertNull(AppRelease.parseVersion("android-1"))
        assertTrue(AppRelease.compare(listOf(1, 5, 10), listOf(1, 5, 9)) > 0)
        assertEquals(0, AppRelease.compare(listOf(1, 5), listOf(1, 5, 0)))
        assertTrue(AppRelease.compare(listOf(1, 6), listOf(1, 5, 9)) > 0)
    }

    @Test fun picksNewestAndroidWithApk() {
        val json = "[" + listOf(
            rel("v1.5b3-45d3971", apk = false),
            rel("v1.5.3-android"),
            rel("v1.5.10-android", apk = false),
            rel("v1.6.0-android", draft = true),
            rel("v1.5.4-android"),
            rel("v1.5.2-android"),
        ).joinToString(",") + "]"
        val r = AppRelease.newestAndroid(json)!!
        assertEquals("v1.5.4-android", r.tag)
        assertEquals("1.5.4", r.versionName)
        assertEquals("https://dl/v1.5.4-android.apk", r.apkUrl)
        assertEquals("abcd", r.sha256)
        assertEquals("修复\n- a", AppRelease.plainNotes(r.notes))
    }

    @Test fun picksUnifiedMultiPlatformReleaseWithApk() {
        val unified = """{"tag_name":"v1.0.21-release","name":"i短剧 1.0.21","draft":false,"prerelease":false,
            "body":"统一发版","html_url":"https://github.com/x/v1.0.21-release",
            "assets":[{"name":"iDuanJu-1.0.21.ipa","size":456,"browser_download_url":"https://dl/1.0.21.ipa"},
                      {"name":"iDuanJu-1.0.21-release-android.apk","size":789,"digest":"sha256:BEEF","browser_download_url":"https://dl/1.0.21.apk"}]}"""
        val iosOnly = rel("v1.0.22-ios", apk = false)
        val json = "[" + listOf(rel("v1.0.20-release-android"), unified, iosOnly).joinToString(",") + "]"
        val r = AppRelease.newestAndroid(json)!!
        assertEquals("v1.0.21-release", r.tag)
        assertEquals("1.0.21", r.versionName)
        assertEquals("https://dl/1.0.21.apk", r.apkUrl)
        assertEquals("beef", r.sha256)

        val all = AppRelease.allAndroid(json)
        assertEquals(listOf("v1.0.21-release", "v1.0.20-release-android"), all.map { it.tag })
    }

    @Test fun noneWhenEmpty() { assertNull(AppRelease.newestAndroid("[]")) }

    /** 后缀版本（1.0.5.1）必须比 1.0.5 新——这是自有修复能被应用内升级收到的唯一前提。 */
    @Test fun fourPartSuffixIsNewer() {
        assertEquals(listOf(1, 0, 5, 1), AppRelease.parseVersion("v1.0.5.1-android"))
        assertTrue(AppRelease.compare(listOf(1, 0, 5, 1), listOf(1, 0, 5)) > 0)
        assertTrue(AppRelease.compare(listOf(1, 0, 5, 10), listOf(1, 0, 5, 2)) > 0)
        assertEquals(0, AppRelease.compare(listOf(1, 0, 6), listOf(1, 0, 6, 0)))
        // 反面教材：1.0.5-fix1 会被截成 [1,0,5]，与 1.0.5 相等 → 永远收不到升级（RELEASE.md 禁止）
        assertEquals(listOf(1, 0, 5), AppRelease.parseVersion("1.0.5-fix1-android"))
        assertEquals(0, AppRelease.compare(listOf(1, 0, 5), AppRelease.parseVersion("1.0.5-fix1-android")!!))
    }

    @Test fun picksNewestSuffixRelease() {
        val json = "[" + listOf(rel("v1.0.5-android"), rel("v1.0.5.2-android"), rel("v1.0.5.10-android")).joinToString(",") + "]"
        val r = AppRelease.newestAndroid(json)!!
        assertEquals("v1.0.5.10-android", r.tag)
        assertEquals("1.0.5.10", r.versionName)
    }

    /** 上游 1.0.21：自动检查受「自动检测更新」开关与 6 小时节流双重约束。 */
    @Test fun autoCheckRespectsToggleAndInterval() {
        val interval = 6 * 60 * 60 * 1000L
        assertFalse(AppRelease.shouldAutoCheck(autoCheckEnabled = false, lastCheckMs = 0L, nowMs = interval * 2, intervalMs = interval))
        assertFalse(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 10_000L, nowMs = 10_000L + interval - 1, intervalMs = interval))
        assertTrue(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 0L, nowMs = interval, intervalMs = interval))
        assertTrue(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 10_000L, nowMs = 10_000L + interval, intervalMs = interval))
    }
}
