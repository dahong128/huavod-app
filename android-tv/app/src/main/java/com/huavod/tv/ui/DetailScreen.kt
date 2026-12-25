package com.huavod.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.huavod.tv.data.Episode
import com.huavod.tv.data.EpisodeDisplay
import com.huavod.tv.data.HistoryStore
import com.huavod.tv.data.HuavodApi
import com.huavod.tv.data.PlaySource

private val DetailBg = Color(0xFF0E1016)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun DetailScreen(
    vodId: String,
    historyStore: HistoryStore,
    onPlay: (
        vodId: String,
        title: String,
        poster: String?,
        sid: Int,
        nid: Int,
        epName: String,
        source: PlaySource
    ) -> Unit,
    detailViewModel: DetailViewModel = viewModel(key = "detail_$vodId")
) {
    val context = LocalContext.current
    LaunchedEffect(vodId) {
        detailViewModel.load(vodId)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DetailBg)
    ) {
        when (val state = detailViewModel.state) {
            is UiState.Loading -> LoadingBox()
            is UiState.Error -> ErrorBox(state.message) { detailViewModel.load(vodId) }
            is UiState.Success -> {
                val detail = state.data
                val history = remember(vodId, detail) { historyStore.get(vodId) }
                var selectedSourceIdx by remember(detail) {
                    val idx = if (history != null) {
                        detail.sources.indexOfFirst { src ->
                            src.episodes.any { it.sid == history.sid }
                        }.takeIf { it >= 0 } ?: 0
                    } else 0
                    mutableIntStateOf(idx)
                }
                var reversed by remember(detail) { mutableStateOf(false) }

                val currentSource = detail.sources.getOrNull(selectedSourceIdx)
                val displayEpisodes = remember(currentSource, reversed) {
                    val list = currentSource?.episodes.orEmpty()
                    if (reversed) list.reversed() else list
                }

                val playButtonFocus = remember { FocusRequester() }
                LaunchedEffect(detail) {
                    try {
                        playButtonFocus.requestFocus()
                    } catch (_: Exception) {
                    }
                }

                val resumeEpisode: Pair<PlaySource, Episode>? = remember(detail, history) {
                    if (history != null) {
                        for (src in detail.sources) {
                            val ep = src.episodes.firstOrNull { it.sid == history.sid && it.nid == history.nid }
                            if (ep != null) return@remember src to ep
                        }
                    }
                    val firstSrc = detail.sources.firstOrNull() ?: return@remember null
                    val firstEp = firstSrc.episodes.firstOrNull() ?: return@remember null
                    firstSrc to firstEp
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 40.dp, vertical = 28.dp)
                ) {
                    // Top info block
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        // Poster
                        Box(
                            modifier = Modifier
                                .width(180.dp)
                                .height(260.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF1E222E))
                        ) {
                            if (!detail.poster.isNullOrBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(detail.poster)
                                        .addHeader("User-Agent", HuavodApi.USER_AGENT)
                                        .size(360, 520)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = detail.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        // Metadata & actions
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = detail.title,
                                    color = Color.White,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (!detail.score.isNullOrBlank()) {
                                    Text(
                                        text = "★ ${detail.score}",
                                        color = Color(0xFFFFD166),
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            detail.infoLines.take(4).forEach { line ->
                                Text(
                                    text = line,
                                    color = Color(0xFFB8BDC9),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!detail.desc.isNullOrBlank()) {
                                Text(
                                    text = detail.desc,
                                    color = Color(0xFF9EA4B3),
                                    fontSize = 14.sp,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val playLabel = if (history != null && resumeEpisode != null) {
                                    "继续播放 · ${history.epName.ifBlank { resumeEpisode.second.name }}"
                                } else {
                                    "播放第一集"
                                }
                                Button(
                                    onClick = {
                                        val target = resumeEpisode ?: return@Button
                                        onPlay(
                                            detail.id,
                                            detail.title,
                                            detail.poster,
                                            target.second.sid,
                                            target.second.nid,
                                            target.second.name,
                                            target.first
                                        )
                                    },
                                    modifier = Modifier.focusRequester(playButtonFocus)
                                ) {
                                    Text(text = playLabel, fontSize = 15.sp, maxLines = 1)
                                }

                                Button(onClick = { reversed = !reversed }) {
                                    Text(
                                        text = if (reversed) "正序" else "倒序",
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // Source chips
                    if (detail.sources.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            itemsIndexed(detail.sources) { index, src ->
                                FilterChip(
                                    selected = index == selectedSourceIdx,
                                    onClick = { selectedSourceIdx = index }
                                ) {
                                    Text(
                                        text = "${src.name} (${src.episodes.size})",
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    // Episodes grid
                    if (currentSource == null || displayEpisodes.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = "暂无播放线路", color = Color(0xFF9EA4B3), fontSize = 16.sp)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(6),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            items(displayEpisodes, key = { "${it.sid}_${it.nid}" }) { ep ->
                                val display = remember(ep.name) { EpisodeDisplay.parse(ep.name) }
                                Button(
                                    onClick = {
                                        onPlay(
                                            detail.id,
                                            detail.title,
                                            detail.poster,
                                            ep.sid,
                                            ep.nid,
                                            ep.name,
                                            currentSource
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = display.title,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        display.tag?.let { tag ->
                                            Text(
                                                text = tag,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
