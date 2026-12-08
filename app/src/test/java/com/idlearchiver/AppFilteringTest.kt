package com.idlearchiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilteringTest {
    private val now = 1_800_000_000_000L

    private fun app(
        packageName: String = "com.example.app",
        label: String = "测试应用",
        lastUsed: Long? = now - 40L * DAY_MILLIS,
        archivable: Boolean = true,
        whitelist: Boolean = false,
        self: Boolean = false
    ) = AppEntry(packageName, label, false, 0L, lastUsed, archivable, whitelist, self)

    @Test
    fun notArchivableFilter_isSeparateCategory() {
        val apps = listOf(
            app(packageName = "com.example.good", archivable = true),
            app(packageName = "com.example.blocked", archivable = false)
        )
        val result = AppFiltering.visibleApps(apps, AppFilter.NOT_ARCHIVABLE, "", 30, now)
        assertEquals(listOf("com.example.blocked"), result.map { it.packageName })
    }

    @Test
    fun overThresholdFilter_onlyArchivable() {
        val apps = listOf(
            app(packageName = "com.example.good", archivable = true),
            app(packageName = "com.example.blocked", archivable = false)
        )
        val result = AppFiltering.visibleApps(apps, AppFilter.OVER_THRESHOLD, "", 30, now)
        assertEquals(listOf("com.example.good"), result.map { it.packageName })
    }

    @Test
    fun search_matchesLabelAndPackageName_ignoreCase() {
        val apps = listOf(
            app(packageName = "com.taobao.app", label = "淘宝"),
            app(packageName = "com.jd.app", label = "京东")
        )
        assertEquals(1, AppFiltering.visibleApps(apps, AppFilter.ALL, "淘宝", 30, now).size)
        assertEquals(1, AppFiltering.visibleApps(apps, AppFilter.ALL, "JD", 30, now).size)
        assertEquals(2, AppFiltering.visibleApps(apps, AppFilter.ALL, "  ", 30, now).size)
        assertTrue(AppFiltering.visibleApps(apps, AppFilter.ALL, "微信", 30, now).isEmpty())
    }

    @Test
    fun whitelistOnlyForArchivableApps() {
        assertTrue(AppFiltering.canWhitelist(app(archivable = true)))
        assertFalse(AppFiltering.canWhitelist(app(archivable = false)))
        assertFalse(AppFiltering.canWhitelist(app(self = true)))

        val apps = listOf(
            app(packageName = "com.example.good", archivable = true, whitelist = true),
            app(packageName = "com.example.blocked", archivable = false, whitelist = true)
        )
        val result = AppFiltering.visibleApps(apps, AppFilter.WHITELIST, "", 30, now)
        assertEquals(listOf("com.example.good"), result.map { it.packageName })
    }

    @Test
    fun archivedPackages_followLatestSuccessfulLog() {
        val logs = listOf(
            ArchiveLog("com.example.app", "示例", ArchiveAction.ARCHIVE, 100L, true, "ok"),
            ArchiveLog("com.example.app", "示例", ArchiveAction.UNARCHIVE, 200L, true, "ok"),
            ArchiveLog("com.example.other", "其他", ArchiveAction.ARCHIVE, 300L, true, "ok")
        )
        assertEquals(setOf("com.example.other"), ArchiveState.archivedPackages(logs))
    }

    @Test
    fun failedArchiveLog_isIgnored() {
        val logs = listOf(
            ArchiveLog("com.example.app", "示例", ArchiveAction.ARCHIVE, 100L, false, "failed")
        )
        assertTrue(ArchiveState.archivedPackages(logs).isEmpty())
    }
}
