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
