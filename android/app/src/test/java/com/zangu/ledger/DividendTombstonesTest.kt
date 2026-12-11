package com.zangu.ledger

import com.zangu.ledger.data.local.DividendTombstones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 删除分红时登记的墓碑 key：要挡住除权日、到账日、以及自动入账 id 里带的原始日期 */
class DividendTombstonesTest {

    @Test
    fun `手动记录_除权日与到账日相同只留一个key`() {
        val keys = DividendTombstones.keysOf("d_600028_2026-06-15_1700000000000", "600028", "2026-06-15", "2026-06-15")
        assertEquals(listOf("600028|2026-06-15"), keys)
    }

    @Test
    fun `自动入账记录被改过除权日_原始日期也要挡住`() {
        val keys = DividendTombstones.keysOf("d_600028_2026-09-30", "600028", "2026-09-25", "2026-09-30")
        assertEquals(listOf("600028|2026-09-25", "600028|2026-09-30"), keys)
    }

    @Test
    fun `别的代码的id前缀不会被误认`() {
        val keys = DividendTombstones.keysOf("d_600028_2026-09-30", "601318", "2026-09-30", "2026-09-30")
        assertEquals(listOf("601318|2026-09-30"), keys)
    }

    @Test
    fun `空日期不产生空key`() {
        assertTrue(DividendTombstones.keysOf("x", "600028", "", "").isEmpty())
    }
}
