package com.huavod.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeDisplayTest {
    @Test
    fun testDateWithParenthesizedTag() {
        val d = EpisodeDisplay.parse("20261022(第1期)")
        assertEquals("2026-10-22", d.title)
        assertEquals("第1期", d.tag)
        assertTrue(d.isDateBased)
    }

    @Test
    fun testDateWithVersionTag() {
        val d = EpisodeDisplay.parse("20261225(加更版)")
        assertEquals("2026-12-25", d.title)
        assertEquals("加更版", d.tag)
    }

    @Test
    fun testDateWithFullWidthBrackets() {
        val d = EpisodeDisplay.parse("20261023（抢鲜版）")
        assertEquals("2026-10-23", d.title)
        assertEquals("抢鲜版", d.tag)
    }

    @Test
    fun testDateWithoutTag() {
        val d = EpisodeDisplay.parse("20261022")
        assertEquals("2026-10-22", d.title)
        assertNull(d.tag)
        assertTrue(d.isDateBased)
    }

    @Test
    fun testPlainEpisodeNameUnchanged() {
        val d = EpisodeDisplay.parse("第01集")
        assertEquals("第01集", d.title)
        assertNull(d.tag)
        assertFalse(d.isDateBased)
    }

    @Test
    fun testShortDigitsAreNotTreatedAsDate() {
        val d = EpisodeDisplay.parse("12345")
        assertEquals("12345", d.title)
        assertNull(d.tag)
        assertFalse(d.isDateBased)
    }

    @Test
    fun testTrimsWhitespace() {
        val d = EpisodeDisplay.parse("  20261022(第3期上)  ")
        assertEquals("2026-10-22", d.title)
        assertEquals("第3期上", d.tag)
    }
}
