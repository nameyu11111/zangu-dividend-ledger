package com.zangu.ledger

import com.zangu.ledger.ui.Fmt
import org.junit.Assert.*
import org.junit.Test

class AlertFieldsTest {
    @Test fun preservesThresholdPrecision() {
        listOf(0.0, 3.0, 4.1234, 5.25, 6.75).forEach { assertEquals(it, Fmt.toNum(Fmt.threshold(it))) }
        assertEquals("5.25", Fmt.threshold(5.25))
        assertEquals("5", Fmt.threshold(5.0))
    }
    @Test fun preventsNonFiniteAmounts() {
        listOf("NaN", "Infinity", "-Infinity", "1e9999").forEach { assertNull(Fmt.toNum(it)) }
        assertEquals(1234.56, Fmt.toNum("1,234.56")!!, 0.00001)
    }
}
