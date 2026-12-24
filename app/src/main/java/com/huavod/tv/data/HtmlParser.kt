package com.huavod.tv.data

import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.util.regex.Pattern

object HtmlParser {
    const val BASE_URL = "https://huavod.com/"

    private val VOD_ID_PATTERN = Pattern.compile("/voddetail/(\\d+)\\.html")
    private val PLAY_HREF_PATTERN = Pattern.compile("/vodplay/(\\d+)-(\\d+)-(\\d+)\\.html")
    private val PAGE_RATIO_PATTERN = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)")
    private val PAGE_NUM_PATTERN = Pattern.compile("/page/(\\d+)/")
    private val BG_URL_PATTERN = Pattern.compile("background-image\\s*:\\s*url\\(\\s*['\"]?([^'\")]+)['\"]?\\s*\\)", Pattern.CASE_INSENSITIVE)

    fun isCloudflareChallenge(code: Int, body: String): Boolean {
        if (code != 403 && code != 503) return false
        return body.contains("challenge-platform") ||
            body.contains("cf-chl") ||
            body.contains("Just a moment")
    }

    fun parseHome(html: String): List<Section> {
        val doc = Jsoup.parse(html, BASE_URL)
        val sections = mutableListOf<Section>()

        // Top hero carousel slides
        val heroItems = mutableListOf<Vod>()
        val heroSeen = LinkedHashSet<String>()
        for (slide in doc.select(".slide-time-bj")) {
            val link = slide.selectFirst("> a[href*=/voddetail/]") ?: continue
            val href = link.attr("href")
            val id = extractVodId(href) ?: continue
            if (!heroSeen.add(id)) continue

            val title = slide.selectFirst("h3.slide-info-title")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: link.attr("title").trim().takeIf { it.isNotEmpty() }
                ?: continue

            val bgStyle = slide.selectFirst(".slide-time-img3")?.attr("style").orEmpty()
            val poster = extractBgUrl(bgStyle)?.let { resolveUrl(it) }
            val remark = slide.selectFirst(".slide-info-type span")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }

            heroItems.add(Vod(id = id, title = title, poster = poster, remark = remark))
        }
        if (heroItems.isNotEmpty()) {
            sections.add(Section(title = "热门推荐", items = heroItems, wide = true))
        }

        // Content sections identified by h2.this-name
        for (h2 in doc.select("h2.this-name")) {
            val title = h2.text().trim()
            if (title.isEmpty() || title == "友情链接") continue

            val container = findSectionContainer(h2) ?: continue
            val vodMap = LinkedHashMap<String, MutableVodBuilder>()

            for (a in container.select("a[href*=/voddetail/]")) {
                val id = extractVodId(a.attr("href")) ?: continue
                val builder = vodMap.getOrPut(id) { MutableVodBuilder(id) }

                // Candidate title from various places
                if (builder.title.isNullOrBlank()) {
                    val attrTitle = a.attr("title").trim()
                    val imgAlt = a.selectFirst("img")?.attr("alt")
                        ?.replace("封面图", "")
                        ?.replace("海报图片", "")
                        ?.trim().orEmpty()
                    val subTitle = a.selectFirst(".time-title, .pagination-title, .vod-title")?.text()?.trim().orEmpty()
                    val ownText = a.text().trim()
                    builder.title = listOf(attrTitle, imgAlt, subTitle, ownText)
                        .firstOrNull { it.isNotEmpty() }
                }

                // Candidate poster from img inside link
                if (builder.poster.isNullOrBlank()) {
                    val img = a.selectFirst("img")
                    if (img != null) {
                        builder.poster = extractImgUrl(img)
                    }
                }

                // Candidate remark badge
                if (builder.remark.isNullOrBlank()) {
                    val rem = a.selectFirst(".public-list-prb, .vod-sub-text")?.text()?.trim()
                    if (!rem.isNullOrEmpty()) {
                        builder.remark = rem
                    }
                }
            }

            val items = vodMap.values.mapNotNull { it.build() }
            if (items.isNotEmpty()) {
                sections.add(Section(title = title, items = items, wide = false))
            }
        }

        return sections
    }

    private fun findSectionContainer(h2: Element): Element? {
        var current: Element = h2
        var best: Element? = null
        while (true) {
            val parent = current.parent() ?: break
            val h2Count = parent.select("h2.this-name").size
            if (h2Count == 1) {
                best = parent
                current = parent
            } else {
                break
            }
        }
        return best
    }

    fun parseList(html: String): PagedList {
        val doc = Jsoup.parse(html, BASE_URL)
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<Vod>()

        for (box in doc.select("div.public-list-box")) {
            val link = box.selectFirst("a.public-list-exp[href*=/voddetail/]") ?: continue
            val id = extractVodId(link.attr("href")) ?: continue
            if (!seen.add(id)) continue

            val title = link.attr("title").trim()
                .takeIf { it.isNotEmpty() }
                ?: box.selectFirst(".time-title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: link.selectFirst("img")?.attr("alt")?.replace("封面图", "")?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: continue

            val poster = box.selectFirst("img")?.let { extractImgUrl(it) }
            val remark = box.selectFirst("span.public-list-prb")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }

            items.add(Vod(id = id, title = title, poster = poster, remark = remark))
        }

        val totalPages = extractTotalPages(doc)
        return PagedList(items = items, totalPages = totalPages)
    }

    fun parseSearch(html: String): PagedList {
        val doc = Jsoup.parse(html, BASE_URL)
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<Vod>()

        for (box in doc.select("div.search-box")) {
            val link = box.selectFirst("a.public-list-exp[href*=/voddetail/]")
                ?: box.selectFirst("a[href*=/voddetail/]")
                ?: continue
            val id = extractVodId(link.attr("href")) ?: continue
            if (!seen.add(id)) continue

            val title = box.selectFirst(".thumb-txt")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: link.attr("title").trim().takeIf { it.isNotEmpty() }
                ?: box.selectFirst("img")?.attr("alt")?.replace("封面图", "")?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: continue

            val poster = box.selectFirst("img")?.let { extractImgUrl(it) }
            val remark = box.selectFirst(".public-list-prb")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }

            items.add(Vod(id = id, title = title, poster = poster, remark = remark))
        }

        val totalPages = extractTotalPages(doc)
        return PagedList(items = items, totalPages = totalPages)
    }

    fun parseDetail(html: String, id: String): VodDetail {
        val doc = Jsoup.parse(html, BASE_URL)
        val title = doc.selectFirst("h1.slide-info-title")?.text()?.trim().orEmpty()
        val poster = doc.selectFirst(".detail-pic img")?.let { extractImgUrl(it) }
        val score = doc.selectFirst(".detail-score .fraction")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
        val infoLines = doc.select(".detail-info .slide-info")
            .map { it.text().replace('\u00a0', ' ').trim() }
            .filter { it.isNotEmpty() }
        val desc = doc.selectFirst("#height_limit")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }

        val tabNames = doc.select(".anthology-tab a.swiper-slide")
            .map { it.text().replace('\u00a0', ' ').trim() }
        val boxes = doc.select(".anthology-list-box")

        val sources = mutableListOf<PlaySource>()
        for (i in boxes.indices) {
            val box = boxes[i]
            val episodes = mutableListOf<Episode>()
            for (a in box.select("ul.anthology-list-play li a")) {
                val href = a.attr("href")
                val m = PLAY_HREF_PATTERN.matcher(href)
                if (!m.find()) continue
                val sid = m.group(2)?.toIntOrNull() ?: continue
                val nid = m.group(3)?.toIntOrNull() ?: continue
                val name = a.text().replace('\u00a0', ' ').trim()
                    .ifEmpty { "第${nid}集" }
                episodes.add(Episode(name = name, sid = sid, nid = nid))
            }
            if (episodes.isNotEmpty()) {
                val sourceName = tabNames.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: "线路${i + 1}"
                sources.add(PlaySource(name = sourceName, episodes = episodes))
            }
        }

        return VodDetail(
            id = id,
            title = title,
            poster = poster,
            score = score,
            infoLines = infoLines,
            desc = desc,
            sources = sources
        )
    }

    fun parsePlayerConfig(html: String): PlayerConfig {
        val marker = "let ConFig="
        var startIdx = html.indexOf(marker)
        if (startIdx < 0) {
            startIdx = html.indexOf("ConFig=")
            if (startIdx < 0) throw IllegalStateException("未找到播放器配置")
        }
        val braceStart = html.indexOf('{', startIdx)
        if (braceStart < 0) throw IllegalStateException("播放器配置格式异常")

        val jsonStr = extractBalancedJson(html, braceStart)
            ?: throw IllegalStateException("播放器配置解析失败")
        val obj = JSONObject(jsonStr)

        val inlineUrl = obj.optString("url", "").trim().takeIf { it.isNotEmpty() }
            ?.let { resolveUrl(it) }
        val mt = obj.optString("mt", "").trim().takeIf { it.isNotEmpty() }
        val adDurationMs = obj.optLong("ad_duration_ms", 0L).coerceAtLeast(0L)

        val adsObj = obj.optJSONObject("config")?.optJSONObject("ads")
        val adsState = adsObj?.optString("state", "0").orEmpty()
        val prerollUrl = if (adsState == "1") {
            adsObj?.optJSONObject("vod")?.optString("time", "")?.trim()
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("/") }
                ?.let { resolveUrl(it) }
        } else {
            null
        }

        val name = obj.optJSONObject("MesData")?.optString("name", "")?.trim().orEmpty()

        return PlayerConfig(
            inlineUrl = inlineUrl,
            mt = mt,
            adDurationMs = adDurationMs,
            prerollUrl = prerollUrl,
            name = name
        )
    }

    private fun extractBalancedJson(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(start, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun extractTotalPages(doc: Document): Int {
        val ratioText = doc.selectFirst(".page-small .rg10")?.text()
            ?.replace('\u00a0', ' ')?.trim()
        if (!ratioText.isNullOrEmpty()) {
            val m = PAGE_RATIO_PATTERN.matcher(ratioText)
            if (m.find()) {
                val total = m.group(2)?.toIntOrNull()
                if (total != null && total > 0) return total
            }
        }
        var maxPage = 1
        for (a in doc.select("a[href*=/page/]")) {
            val m = PAGE_NUM_PATTERN.matcher(a.attr("href"))
            if (m.find()) {
                val p = m.group(1)?.toIntOrNull() ?: 1
                if (p > maxPage) maxPage = p
            }
        }
        return maxPage
    }

    private fun extractVodId(href: String): String? {
        val m = VOD_ID_PATTERN.matcher(href)
        return if (m.find()) m.group(1) else null
    }

    private fun extractImgUrl(img: Element): String? {
        val dataSrc = img.attr("data-src").trim()
        if (dataSrc.isNotEmpty() && !dataSrc.startsWith("data:", ignoreCase = true)) {
            return resolveUrl(dataSrc)
        }
        val src = img.attr("src").trim()
        if (src.isNotEmpty() && !src.startsWith("data:", ignoreCase = true)) {
            return resolveUrl(src)
        }
        return null
    }

    private fun extractBgUrl(style: String): String? {
        val m = BG_URL_PATTERN.matcher(style)
        return if (m.find()) m.group(1)?.trim() else null
    }

    fun resolveUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        if (trimmed.startsWith("//")) {
            return "https:$trimmed"
        }
        return try {
            URI(BASE_URL).resolve(trimmed).toString()
        } catch (_: Exception) {
            trimmed
        }
    }

    private class MutableVodBuilder(val id: String) {
        var title: String? = null
        var poster: String? = null
        var remark: String? = null

        fun build(): Vod? {
            val t = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return Vod(
                id = id,
                title = t,
                poster = poster?.takeIf { it.isNotEmpty() },
                remark = remark?.takeIf { it.isNotEmpty() }
            )
        }
    }
}
