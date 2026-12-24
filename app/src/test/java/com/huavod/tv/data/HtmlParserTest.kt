package com.huavod.tv.data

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
        assertTrue(
            "Expected section 最新电影, got ${sections.map { it.title }}",
            sections.any { it.title == "最新电影" }
        )
        val bigSections = sections.filter { it.items.size >= 5 }
        assertTrue("Expected >= 5 sections with >= 5 items, got ${bigSections.size}", bigSections.size >= 5)
        for (sec in bigSections) {
            for (item in sec.items) {
                assertTrue("Empty title in ${sec.title} (${item.id})", item.title.isNotBlank())
            }
        }
        val posterSections = bigSections.filter { !it.title.endsWith("榜单") }
        assertTrue("Expected >= 5 poster sections with >= 5 items, got ${posterSections.size}", posterSections.size >= 5)
        for (sec in posterSections) {
            for (item in sec.items) {
                assertNotNull("Null poster in ${sec.title} (${item.id})", item.poster)
                assertTrue(
                    "Poster not https in ${sec.title} (${item.id}): ${item.poster}",
                    item.poster!!.startsWith("https://")
                )
            }
        }
    }

    @Test
    fun testParseList() {
        val result = HtmlParser.parseList(loadFixture("show.html"))
        assertEquals(40, result.items.size)
        assertEquals(40, result.items.map { it.id }.toSet().size)
        assertTrue("Expected totalPages > 1, got ${result.totalPages}", result.totalPages > 1)
    }

    @Test
    fun testParseSearch() {
        val result = HtmlParser.parseSearch(loadFixture("search.html"))
        assertTrue("Expected >= 5 items, got ${result.items.size}", result.items.size >= 5)
        assertTrue("Expected id 122 in results", result.items.any { it.id == "122" })
    }

    @Test
    fun testParseDetail() {
        val detail = HtmlParser.parseDetail(loadFixture("detail.html"), "203689")
        assertEquals("现在就出发第四季", detail.title)
        assertEquals(2, detail.sources.size)
        assertEquals("高性能", detail.sources[0].name)
        assertEquals("投屏版", detail.sources[1].name)
        assertTrue(
            "Expected > 100 episodes, got ${detail.sources[0].episodes.size}",
            detail.sources[0].episodes.size > 100
        )
        assertEquals(1, detail.sources[0].episodes[0].sid)
        assertEquals(1, detail.sources[0].episodes[0].nid)
    }

    @Test
    fun testParsePlayerConfig() {
        val cfg = HtmlParser.parsePlayerConfig(loadFixture("ec_203689-1-1.html"))
        assertFalse("Expected non-empty mt", cfg.mt.isNullOrBlank())
        assertTrue("Expected adDurationMs > 0, got ${cfg.adDurationMs}", cfg.adDurationMs > 0L)
        assertTrue("Unexpected name: ${cfg.name}", cfg.name.startsWith("现在就出发第四季"))
    }
}
