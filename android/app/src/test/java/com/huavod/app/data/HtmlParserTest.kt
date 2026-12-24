package com.huavod.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlParserTest {
    private fun loadFixture(name: String): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("fixtures/$name")
            ?: throw AssertionError("Fixture not found: $name")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun testParseHome() {
        val sections = HtmlParser.parseHome(loadFixture("home.html"))
        assertTrue("Expected >= 8 sections, got ${sections.size}", sections.size >= 8)
        assertTrue(sections.any { it.title == "最新电影" })
        val bigSections = sections.filter { it.items.size >= 5 }
        assertTrue(bigSections.size >= 5)
        for (sec in bigSections) {
            for (item in sec.items) {
                assertTrue("Empty title in ${sec.title} (${item.id})", item.title.isNotBlank())
            }
        }
        val posterSections = bigSections.filter { !it.title.endsWith("榜单") }
        assertTrue(posterSections.size >= 5)
        for (sec in posterSections) {
            for (item in sec.items) {
                assertNotNull("Null poster in ${sec.title} (${item.id})", item.poster)
                assertTrue(item.poster!!.startsWith("https://"))
            }
        }
    }

    @Test
    fun testParseList() {
        val result = HtmlParser.parseList(loadFixture("show.html"))
        assertEquals(40, result.items.size)
        assertEquals(40, result.items.map { it.id }.toSet().size)
        assertTrue(result.totalPages > 1)
    }

    @Test
    fun testParseSearch() {
        val result = HtmlParser.parseSearch(loadFixture("search.html"))
        assertTrue(result.items.size >= 5)
        assertTrue(result.items.any { it.id == "122" })
    }

    @Test
    fun testParseDetail() {
        val detail = HtmlParser.parseDetail(loadFixture("detail.html"), "203689")
        assertEquals("现在就出发第四季", detail.title)
        assertEquals(2, detail.sources.size)
        assertEquals("高性能", detail.sources[0].name)
        assertEquals("投屏版", detail.sources[1].name)
        assertTrue(detail.sources[0].episodes.size > 100)
        assertEquals(1, detail.sources[0].episodes[0].sid)
        assertEquals(1, detail.sources[0].episodes[0].nid)
    }

    @Test
    fun testParsePlayerConfig() {
        val cfg = HtmlParser.parsePlayerConfig(loadFixture("ec_203689-1-1.html"))
        assertFalse(cfg.mt.isNullOrBlank())
        assertTrue(cfg.adDurationMs > 0L)
        assertTrue(cfg.name.startsWith("现在就出发第四季"))
    }
}
