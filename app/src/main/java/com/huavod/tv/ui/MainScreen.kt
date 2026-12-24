package com.huavod.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Tab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import com.huavod.tv.data.HistoryItem
import com.huavod.tv.data.Section
import com.huavod.tv.data.Vod
import com.huavod.tv.ui.components.PosterCard
import com.huavod.tv.ui.components.RankCard
import com.huavod.tv.ui.components.WideCard

private data class TabDef(val label: String, val typeId: Int? = null)

private val MAIN_TABS = listOf(
    TabDef("首页"),
    TabDef("电影", 1),
    TabDef("电视剧", 2),
    TabDef("综艺", 3),
    TabDef("动漫", 4),
    TabDef("短剧", 5),
    TabDef("纪录片", 42),
    TabDef("4K", 53),
    TabDef("搜索")
)

private val BgDark = Color(0xFF0E1016)
private val AccentRed = Color(0xFFE50914)

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onOpenDetail: (String) -> Unit
) {
    val selectedTab = viewModel.selectedTab
    val tabRequesters = remember { List(MAIN_TABS.size) { FocusRequester() } }
    var isTabRowFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
    ) {
        // Header with brand & TabRow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "华视影院",
                color = AccentRed,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(24.dp))
            TabRow(
                selectedTabIndex = selectedTab,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { isTabRowFocused = it.hasFocus }
                    .focusProperties {
                        enter = { tabRequesters[selectedTab] }
                    }
            ) {
                MAIN_TABS.forEachIndexed { index, tab ->
                    Tab(
                        selected = index == selectedTab,
                        onFocus = { viewModel.selectedTab = index },
                        onClick = { viewModel.selectedTab = index },
                        modifier = Modifier
                            .focusRequester(tabRequesters[index])
                            .focusProperties {
                                left = if (index > 0) tabRequesters[index - 1] else FocusRequester.Cancel
                                right = if (index < MAIN_TABS.lastIndex) tabRequesters[index + 1] else FocusRequester.Cancel
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 15.sp,
                                fontWeight = if (index == selectedTab) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }

        // Content area
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val tab = MAIN_TABS[selectedTab]
            when {
                selectedTab == 0 -> HomeTabContent(
                    state = viewModel.homeState,
                    history = viewModel.historyList,
                    shouldAutoFocusFirstCard = { !isTabRowFocused && viewModel.consumeInitialHomeFocus() },
                    onRetry = { viewModel.loadHome() },
                    onOpenDetail = onOpenDetail
                )
                tab.typeId != null -> {
                    val typeId = tab.typeId
                    LaunchedEffect(typeId) {
                        viewModel.ensureCategoryLoaded(typeId)
                    }
                    val catState = viewModel.categoryStates[typeId] ?: CategoryState(isLoading = true)
                    CategoryTabContent(
                        state = catState,
                        onRetry = { viewModel.retryCategory(typeId) },
                        onLoadMore = { viewModel.loadMoreCategory(typeId) },
                        onOpenDetail = onOpenDetail
                    )
                }
                else -> SearchTabContent(
                    state = viewModel.searchState,
                    onQueryChange = { viewModel.updateSearchQuery(it) },
                    onSubmit = { viewModel.submitSearch() },
                    onLoadMore = { viewModel.loadMoreSearch() },
                    onOpenDetail = onOpenDetail
                )
            }
        }
    }
}

@Composable
private fun HomeTabContent(
    state: UiState<List<Section>>,
    history: List<HistoryItem>,
    shouldAutoFocusFirstCard: () -> Boolean,
    onRetry: () -> Unit,
    onOpenDetail: (String) -> Unit
) {
    when (state) {
        is UiState.Loading -> LoadingBox()
        is UiState.Error -> ErrorBox(state.message, onRetry)
        is UiState.Success -> {
            val sections = state.data
            val firstCardFocus = remember { FocusRequester() }
            LaunchedEffect(sections) {
                if (shouldAutoFocusFirstCard()) {
                    try {
                        firstCardFocus.requestFocus()
                    } catch (_: Exception) {
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                var focusAssigned = false
                if (history.isNotEmpty()) {
                    focusAssigned = true
                    item(key = "history_row") {
                        SectionRow(
                            title = "继续观看",
                            items = history.map {
                                Vod(
                                    id = it.id,
                                    title = it.title,
                                    poster = it.poster,
                                    remark = it.epName.takeIf { n -> n.isNotBlank() }
                                )
                            },
                            wide = false,
                            firstCardFocus = firstCardFocus,
                            onOpenDetail = onOpenDetail
                        )
                    }
                }
                itemsIndexed(sections, key = { idx, s -> "sec_${idx}_${s.title}" }) { idx, section ->
                    val useFocus = if (!focusAssigned && idx == 0) {
                        focusAssigned = true
                        firstCardFocus
                    } else null
                    SectionRow(
                        title = section.title,
                        items = section.items,
                        wide = section.wide,
                        firstCardFocus = useFocus,
                        onOpenDetail = onOpenDetail
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionRow(
    title: String,
    items: List<Vod>,
    wide: Boolean,
    firstCardFocus: FocusRequester?,
    onOpenDetail: (String) -> Unit
) {
    val isRankSection = !wide && items.all { it.poster.isNullOrBlank() }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 36.dp, vertical = 8.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(items, key = { idx, vod -> "${vod.id}_$idx" }) { idx, vod ->
                val mod = if (idx == 0 && firstCardFocus != null) {
                    Modifier.focusRequester(firstCardFocus)
                } else {
                    Modifier
                }
                when {
                    wide -> WideCard(
                        vod = vod,
                        onClick = { onOpenDetail(vod.id) },
                        modifier = mod
                    )
                    isRankSection -> RankCard(
                        rank = idx + 1,
                        vod = vod,
                        onClick = { onOpenDetail(vod.id) },
                        modifier = mod
                    )
                    else -> PosterCard(
                        vod = vod,
                        onClick = { onOpenDetail(vod.id) },
                        modifier = mod
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryTabContent(
    state: CategoryState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenDetail: (String) -> Unit
) {
    when {
        state.isLoading && state.items.isEmpty() -> LoadingBox()
        state.error != null && state.items.isEmpty() -> ErrorBox(state.error, onRetry)
        state.items.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(text = "暂无内容", color = Color(0xFF9EA4B3), fontSize = 18.sp)
            }
        }
        else -> {
            val gridState = rememberLazyGridState()
            val shouldLoadMore by remember(state.items.size, state.endReached, state.isLoadingMore) {
                derivedStateOf {
                    val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    lastVisible >= state.items.size - 12 &&
                        !state.endReached &&
                        !state.isLoadingMore
                }
            }
            LaunchedEffect(shouldLoadMore) {
                if (shouldLoadMore) onLoadMore()
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(6),
                contentPadding = PaddingValues(horizontal = 36.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(state.items, key = { idx, vod -> "${vod.id}_$idx" }) { _, vod ->
                    PosterCard(
                        vod = vod,
                        onClick = { onOpenDetail(vod.id) }
                    )
                }
                if (state.isLoadingMore) {
                    item(span = { GridItemSpan(6) }) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = "正在加载更多...", color = Color(0xFF9EA4B3), fontSize = 14.sp)
                        }
                    }
                } else if (state.error != null) {
                    item(span = { GridItemSpan(6) }) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "加载更多失败：${state.error}",
                                color = Color(0xFFFF8A80),
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchTabContent(
    state: SearchState,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenDetail: (String) -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .background(Color(0xFF1D212D), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFF3E4559), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (state.query.isEmpty()) {
                    Text(
                        text = "输入片名、演员或关键词...",
                        color = Color(0xFF7D8597),
                        fontSize = 16.sp
                    )
                }
                BasicTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        onSubmit()
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(onClick = {
                keyboard?.hide()
                onSubmit()
            }) {
                Text(text = "搜索", fontSize = 16.sp)
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.isLoading && state.items.isEmpty() -> LoadingBox()
                state.error != null && state.items.isEmpty() -> ErrorBox(state.error, onSubmit)
                state.lastSubmitted.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = "请输入关键词开始搜索", color = Color(0xFF9EA4B3), fontSize = 18.sp)
                    }
                }
                state.items.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = "未找到相关影片", color = Color(0xFF9EA4B3), fontSize = 18.sp)
                    }
                }
                else -> {
                    val gridState = rememberLazyGridState()
                    val shouldLoadMore by remember(state.items.size, state.endReached, state.isLoadingMore) {
                        derivedStateOf {
                            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            lastVisible >= state.items.size - 12 &&
                                !state.endReached &&
                                !state.isLoadingMore
                        }
                    }
                    LaunchedEffect(shouldLoadMore) {
                        if (shouldLoadMore) onLoadMore()
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(6),
                        contentPadding = PaddingValues(horizontal = 36.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(state.items, key = { idx, vod -> "${vod.id}_$idx" }) { _, vod ->
                            PosterCard(vod = vod, onClick = { onOpenDetail(vod.id) })
                        }
                        if (state.isLoadingMore) {
                            item(span = { GridItemSpan(6) }) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = "正在加载更多...", color = Color(0xFF9EA4B3), fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LoadingBox() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text = "加载中...", color = Color(0xFFB8BDC9), fontSize = 18.sp)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = message, color = Color(0xFFFF8A80), fontSize = 18.sp)
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text(text = "重试", fontSize = 16.sp)
        }
    }
}
