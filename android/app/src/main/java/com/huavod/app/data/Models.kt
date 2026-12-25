package com.huavod.app.data

data class Vod(
    val id: String,
    val title: String,
    val poster: String?,
    val remark: String?
)

data class Section(
    val title: String,
    val items: List<Vod>,
    val wide: Boolean = false
)

/**
 * 选集名称展示拆分：综艺等节目名称常为 `20261022(第1期)` 这种「日期 + 版本/期数」格式，
 * 整串单行展示时容易被截断成只剩日期，拆成日期主标题 + 版本/期数副标题两行展示。
 */
data class EpisodeDisplay(
    val title: String,
    val tag: String?,
    val isDateBased: Boolean
) {
    companion object {
        private val DATE_PREFIX = Regex("""^(\d{4})(\d{2})(\d{2})(.*)$""")

        fun parse(name: String): EpisodeDisplay {
            val trimmed = name.trim()
            val match = DATE_PREFIX.matchEntire(trimmed)
            if (match != null) {
                val (year, month, day, rest) = match.destructured
                val tag = stripBrackets(rest)
                return EpisodeDisplay(
                    title = "$year-$month-$day",
                    tag = tag.ifEmpty { null },
                    isDateBased = true
                )
            }
            return EpisodeDisplay(title = trimmed, tag = null, isDateBased = false)
        }

        private fun stripBrackets(raw: String): String {
            var text = raw.trim()
            val pairs = listOf('(' to ')', '（' to '）', '[' to ']', '【' to '】')
            for ((left, right) in pairs) {
                if (text.length >= 2 && text.first() == left && text.last() == right) {
                    text = text.substring(1, text.length - 1).trim()
                    break
                }
            }
            return text
        }
    }
}

data class Episode(
    val name: String,
    val sid: Int,
    val nid: Int
)

data class PlaySource(
    val name: String,
    val episodes: List<Episode>
)

data class VodDetail(
    val id: String,
    val title: String,
    val poster: String?,
    val score: String?,
    val infoLines: List<String>,
    val desc: String?,
    val sources: List<PlaySource>
)

data class PagedList(
    val items: List<Vod>,
    val totalPages: Int
)

data class PlayerConfig(
    val inlineUrl: String?,
    val mt: String?,
    val adDurationMs: Long,
    val prerollUrl: String?,
    val name: String
)

data class HistoryItem(
    val id: String,
    val title: String,
    val poster: String?,
    val sid: Int,
    val nid: Int,
    val epName: String,
    val ts: Long
)
