package com.huavod.app.ui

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huavod.app.data.HistoryItem
import com.huavod.app.data.Section
import com.huavod.app.data.Vod
import com.huavod.app.ui.components.AccentRed
import com.huavod.app.ui.components.BgCard
import com.huavod.app.ui.components.BgDark
import com.huavod.app.ui.components.BgSurface
import com.huavod.app.ui.components.PosterCard
import com.huavod.app.ui.components.RankCard
import com.huavod.app.ui.components.TextMuted
import com.huavod.app.ui.components.TextSecondary
import com.huavod.app.ui.components.WideCard

private val CATEGORIES = listOf(
    1 to "电影",
    2 to "电视剧",
    3 to "综艺",
    4 to "动漫",
    5 to "短剧",
    42 to "纪录片",
    53 to "4K"
)

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onOpenDetail: (String) -> Unit
) {
    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            NavigationBar(containerColor = BgSurface) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color.White,
                    selectedTextColor = AccentRed,
                    indicatorColor = AccentRed,
                    unselectedIconColor = TextMuted,
                    unselectedTextColor = TextMuted
                )
                NavigationBarItem(
                    selected = viewModel.selectedTab == 0,
                    onClick = { viewModel.selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "首页") },
                    label = { Text("首页") },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = viewModel.selectedTab == 1,
                    onClick = { viewModel.selectedTab = 1 },
                    icon = { Icon(Icons.Default.GridView, contentDescription = "分类") },
                    label = { Text("分类") },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = viewModel.selectedTab == 2,
                    onClick = { viewModel.selectedTab = 2 },
                    icon = { Icon(Icons.Default.Search, contentDescription = "搜索") },
                    label = { Text("搜索") },
                    colors = navColors
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (viewModel.selectedTab) {
                0 -> HomeTab(
                    state = viewModel.homeState,
                    history = viewModel.historyList,
                    onRefresh = { viewModel.loadHome() },
                    onOpenDetail = onOpenDetail
                )
                1 -> CategoryTab(
                    selectedId = viewModel.selectedCategoryId,
                    onSelectCategory = { viewModel.selectedCategoryId = it },
                    viewModel = viewModel,
                    onOpenDetail = onOpenDetail
                )
                else -> SearchTab(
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
private fun HomeTab(
    state: UiState<List<Section>>,
    history: List<HistoryItem>,
    onRefresh: () -> Unit,
    onOpenDetail: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgSurface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "华视影院",
                color = AccentRed,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "刷新",
                    tint = TextSecondary
                )
            }
        }

        when (state) {
            is UiState.Loading -> LoadingBox()
            is UiState.Error -> ErrorBox(state.message, onRefresh)
            is UiState.Success -> {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (history.isNotEmpty()) {
                        item(key = "history") {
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
                                onOpenDetail = onOpenDetail
                            )
                        }
                    }
                    itemsIndexed(state.data, key = { idx, s -> "sec_${idx}_${s.title}" }) { _, sec ->
                        SectionRow(
                            title = sec.title,
                            items = sec.items,
                            wide = sec.wide,
                            onOpenDetail = onOpenDetail
                        )
                    }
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
    onOpenDetail: (String) -> Unit
) {
    val isRank = !wide && items.all { it.poster.isNullOrBlank() }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(items, key = { idx, vod -> "${vod.id}_$idx" }) { idx, vod ->
                when {
                    wide -> WideCard(vod = vod, onClick = { onOpenDetail(vod.id) })
                    isRank -> RankCard(rank = idx + 1, vod = vod, onClick = { onOpenDetail(vod.id) })
                    else -> PosterCard(
                        vod = vod,
                        onClick = { onOpenDetail(vod.id) },
                        modifier = Modifier.width(114.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryTab(
    selectedId: Int,
    onSelectCategory: (Int) -> Unit,
    viewModel: MainViewModel,
    onOpenDetail: (String) -> Unit
) {
    LaunchedEffect(selectedId) {
        viewModel.ensureCategoryLoaded(selectedId)
    }
    val state = viewModel.categoryStates[selectedId] ?: CategoryState(isLoading = true)

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(BgSurface)
        ) {
            items(CATEGORIES, key = { it.first }) { (id, label) ->
                FilterChip(
                    selected = id == selectedId,
                    onClick = { onSelectCategory(id) },
                    label = { Text(label, fontSize = 13.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentRed,
                        selectedLabelColor = Color.White,
                        containerColor = BgCard,
                        labelColor = TextSecondary
                    )
                )
            }
        }

        VodGridBody(
            items = state.items,
            isLoading = state.isLoading,
            isLoadingMore = state.isLoadingMore,
            error = state.error,
            endReached = state.endReached,
            emptyText = "暂无内容",
            onRetry = { viewModel.retryCategory(selectedId) },
            onLoadMore = { viewModel.loadMoreCategory(selectedId) },
            onOpenDetail = onOpenDetail
        )
    }
}

@Composable
private fun SearchTab(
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
                .background(BgSurface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = { Text("输入片名、演员或关键词...", color = TextMuted, fontSize = 14.sp) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空", tint = TextMuted)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = AccentRed,
                    unfocusedBorderColor = Color(0xFF33394D),
                    focusedContainerColor = BgCard,
                    unfocusedContainerColor = BgCard,
                    cursorColor = AccentRed
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    onSubmit()
                }),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    keyboard?.hide()
                    onSubmit()
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text("搜索", fontSize = 14.sp)
            }
        }

        if (state.lastSubmitted.isEmpty() && !state.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("请输入关键词开始搜索", color = TextMuted, fontSize = 15.sp)
            }
        } else {
            VodGridBody(
                items = state.items,
                isLoading = state.isLoading,
                isLoadingMore = state.isLoadingMore,
                error = state.error,
                endReached = state.endReached,
                emptyText = "未找到相关影片",
                onRetry = onSubmit,
                onLoadMore = onLoadMore,
                onOpenDetail = onOpenDetail
            )
        }
    }
}

@Composable
private fun VodGridBody(
    items: List<Vod>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    error: String?,
    endReached: Boolean,
    emptyText: String,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenDetail: (String) -> Unit
) {
    when {
        isLoading && items.isEmpty() -> LoadingBox()
        error != null && items.isEmpty() -> ErrorBox(error, onRetry)
        items.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(emptyText, color = TextMuted, fontSize = 15.sp)
        }
        else -> {
            val gridState = rememberLazyGridState()
            val shouldLoadMore by remember(items.size, endReached, isLoadingMore) {
                derivedStateOf {
                    val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    last >= items.size - 12 && !endReached && !isLoadingMore
                }
            }
            LaunchedEffect(shouldLoadMore) {
                if (shouldLoadMore) onLoadMore()
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 104.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(items, key = { idx, vod -> "${vod.id}_$idx" }) { _, vod ->
                    PosterCard(
                        vod = vod,
                        onClick = { onOpenDetail(vod.id) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = AccentRed)
                        }
                    }
                } else if (error != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("加载更多失败：$error", color = Color(0xFFFF8A80), fontSize = 13.sp)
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
        CircularProgressIndicator(color = AccentRed)
    }
}

@Composable
internal fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(message, color = Color(0xFFFF8A80), fontSize = 15.sp)
        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
        ) {
            Text("重试")
        }
    }
}
