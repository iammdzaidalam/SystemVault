package com.safebackup.app.core.partition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartitionManagerTest {

    @Test
    fun shellQuote_wrapsAndEscapesSingleQuotes() {
        assertEquals("'/dev/block/by-name/boot'", PartitionManager.shellQuote("/dev/block/by-name/boot"))
        assertEquals("'a'\\''b'", PartitionManager.shellQuote("a'b"))
        assertEquals("'\$(reboot); rm -rf /'", PartitionManager.shellQuote("\$(reboot); rm -rf /"))
    }

    @Test
    fun partitionName_validation() {
        listOf("boot", "system", "boot_a", "vendor_boot", "modem.b").forEach {
            assertTrue(it, PartitionManager.isValidPartitionName(it))
        }
        listOf("", ".", "..", "../boot", "boot; reboot", "a b", "boot'", "x".repeat(65)).forEach {
            assertFalse(it, PartitionManager.isValidPartitionName(it))
        }
    }

    @Test
    fun candidatePaths_includeSlotAndMapper() {
        val paths = PartitionManager.candidatePaths("system", "_a")
        assertEquals("/dev/block/by-name/system_a", paths.first())
        assertTrue("/dev/block/mapper/system_a" in paths)
        assertTrue("/dev/block/by-name/system" in paths)
        assertFalse(paths.any { it.endsWith("/super") })
    }

    @Test
    fun candidatePaths_withoutSlot() {
        val paths = PartitionManager.candidatePaths("boot", "")
        assertEquals("/dev/block/by-name/boot", paths.first())
        assertTrue(paths.all { it.endsWith("/boot") })
    }
}
