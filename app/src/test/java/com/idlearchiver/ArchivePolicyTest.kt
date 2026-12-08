package com.idlearchiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivePolicyTest {
    private val now = 1_800_000_000_000L

    private fun app(
        packageName: String = "com.example.app",
        lastUsed: Long? = now - 40L * DAY_MILLIS,
        system: Boolean = false,
        whitelist: Boolean = false,
        archivable: Boolean = true,
        self: Boolean = false
    ) = AppEntry(packageName, "Test", system, 0L, lastUsed, archivable, whitelist, self)

    @Test
    fun daysUnused_floorCalculation() {
        assertEquals(30, UsageCalculator.daysUnused(now - 30L * DAY_MILLIS, now))
        assertEquals(30, UsageCalculator.daysUnused(now - 30L * DAY_MILLIS - DAY_MILLIS / 2, now))
        assertNull(UsageCalculator.daysUnused(null, now))
        assertNull(UsageCalculator.daysUnused(now + DAY_MILLIS, now))
    }

    @Test
    fun threshold_30And90() {
        assertTrue(ArchivePolicy.shouldAutoArchive(app(), Rules(thresholdDays = 30), now))
        assertFalse(ArchivePolicy.shouldAutoArchive(app(), Rules(thresholdDays = 90), now))
        assertTrue(
            ArchivePolicy.shouldAutoArchive(
                app(lastUsed = now - 90L * DAY_MILLIS),
                Rules(thresholdDays = 90),
                now
            )
        )
    }

    @Test
    fun whitelistAndMissingUsageAreExcluded() {
        assertFalse(ArchivePolicy.shouldAutoArchive(app(whitelist = true), Rules(), now))
        assertFalse(ArchivePolicy.shouldAutoArchive(app(lastUsed = null), Rules(), now))
        assertFalse(ArchivePolicy.shouldAutoArchive(app(self = true), Rules(), now))
        assertFalse(ArchivePolicy.shouldAutoArchive(app(archivable = false), Rules(), now))
    }

    @Test
    fun systemAppsRequireExplicitOptIn() {
        assertFalse(ArchivePolicy.shouldAutoArchive(app(system = true), Rules(includeSystem = false), now))
        assertTrue(ArchivePolicy.shouldAutoArchive(app(system = true), Rules(includeSystem = true), now))
    }
}
