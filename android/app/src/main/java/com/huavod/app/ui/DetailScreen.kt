package com.huavod.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.huavod.app.data.Episode
import com.huavod.app.data.EpisodeDisplay
import com.huavod.app.data.HistoryStore
import com.huavod.app.data.HuavodApi
import com.huavod.app.data.PlaySource
import com.huavod.app.ui.components.AccentRed
import com.huavod.app.ui.components.BgCard
import com.huavod.app.ui.components.BgDark
import com.huavod.app.ui.components.BgSurface
import com.huavod.app.ui.components.Gold
import com.huavod.app.ui.components.TextMuted
import com.huavod.app.ui.components.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    vodId: String,
    historyStore: HistoryStore,
    onBack: () -> Unit,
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
    LaunchedEffect(vodId) { detailViewModel.load(vodId) }

    val detailTitle = (detailViewModel.state as? UiState.Success)?.data?.title.orEmpty()

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BgSurface,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                title = {
                    Text(
                        text = detailTitle.ifBlank { "详情" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 18.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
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
                    var expandDesc by remember(detail) { mutableStateOf(false) }

                    val currentSource = detail.sources.getOrNull(selectedSourceIdx)
                    val displayEpisodes = remember(currentSource, reversed) {
                        val list = currentSource?.episodes.orEmpty()
                        if (reversed) list.reversed() else list
                    }

                    val resumeEp: Pair<PlaySource, Episode>? = remember(detail, history) {
                        if (history != null) {
                            for (src in detail.sources) {
                                val ep = src.episodes.firstOrNull {
                                    it.sid == history.sid && it.nid == history.nid
                                }
                                if (ep != null) return@remember src to ep
                            }
                        }
                        val firstSrc = detail.sources.firstOrNull() ?: return@remember null
                        val firstEp = firstSrc.episodes.firstOrNull() ?: return@remember null
                        firstSrc to firstEp
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(120.dp)
                                        .height(176.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(BgCard)
                                ) {
                                    if (!detail.poster.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(detail.poster)
                                                .addHeader("User-Agent", HuavodApi.USER_AGENT)
                                                .size(300, 450)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = detail.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = detail.title,
                                        color = Color.White,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!detail.score.isNullOrBlank()) {
                                        Text(
                                            text = "★ ${detail.score}",
                                            color = Gold,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    detail.infoLines.take(4).forEach { line ->
                                        Text(
                                            text = line,
                                            color = TextSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (!detail.desc.isNullOrBlank()) {
                            item {
                                Text(
                                    text = detail.desc,
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    maxLines = if (expandDesc) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { expandDesc = !expandDesc }
                                )
                            }
                        }

                        item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val playLabel = if (history != null && resumeEp != null) {
                                    "继续播放 · ${history.epName.ifBlank { resumeEp.second.name }}"
                                } else {
                                    "播放第一集"
                                }
                                Button(
                                    onClick = {
                                        val target = resumeEp ?: return@Button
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
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(playLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { reversed = !reversed },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(if (reversed) "正序" else "倒序", color = TextSecondary)
                                }
                            }
                        }

                        if (detail.sources.isNotEmpty()) {
                            item {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    itemsIndexed(detail.sources) { index, src ->
                                        FilterChip(
                                            selected = index == selectedSourceIdx,
                                            onClick = { selectedSourceIdx = index },
                                            label = { Text("${src.name} (${src.episodes.size})", fontSize = 13.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = Color(0xFF3A161A),
                                                selectedLabelColor = Color.White,
                                                containerColor = BgCard,
                                                labelColor = TextSecondary
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            if (currentSource == null || displayEpisodes.isEmpty()) {
                                Text("暂无播放线路", color = TextMuted, fontSize = 14.sp)
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    displayEpisodes.forEach { ep ->
                                        val display = remember(ep.name) { EpisodeDisplay.parse(ep.name) }
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(BgCard)
                                                .clickable {
                                                    onPlay(
                                                        detail.id,
                                                        detail.title,
                                                        detail.poster,
                                                        ep.sid,
                                                        ep.nid,
                                                        ep.name,
                                                        currentSource
                                                    )
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = display.title,
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            display.tag?.let { tag ->
                                                Text(
                                                    text = tag,
                                                    color = TextSecondary,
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

                        item { Spacer(modifier = Modifier.height(20.dp)) }
                    }
                }
            }
        }
    }
}
