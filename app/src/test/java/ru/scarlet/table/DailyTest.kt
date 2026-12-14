package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test

class DailyTest {
    @Test fun compactChips() {
        assertEquals("999", "999".prettyChips())
        assertEquals("1K", "1000".prettyChips())
        assertEquals("1,28K", "1280".prettyChips())
        assertEquals("999,99K", "999999".prettyChips())
        assertEquals("1,5M", "1500000".prettyChips())
        assertEquals("-2B", "-2000000000".prettyChips())
        assertEquals("1T", "1000000000000".prettyChips())
        assertTrue(("1" + "0".repeat(100)).prettyChips().length < 12)
    }

    @Test fun personalWalletHasOnlyDailySpinForFreeRandomChips() {
        val actions = Personal::class.java.methods.map { it.name }
        assertFalse("topUp" in actions)
        assertTrue("spinDaily" in actions)
    }
}
