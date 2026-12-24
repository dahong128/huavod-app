package com.huavod.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.huavod.tv.data.HistoryItem
import com.huavod.tv.data.HistoryStore
import com.huavod.tv.data.HuavodApi
import com.huavod.tv.data.Section
import com.huavod.tv.data.Vod
import com.huavod.tv.data.VodDetail
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Error(val message: String) : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
}

data class CategoryState(
    val items: List<Vod> = emptyList(),
    val page: Int = 0,
    val totalPages: Int = 1,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val endReached: Boolean = false
)

data class SearchState(
    val query: String = "",
    val lastSubmitted: String = "",
    val items: List<Vod> = emptyList(),
    val page: Int = 0,
    val totalPages: Int = 1,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val endReached: Boolean = false
)

class MainViewModel : ViewModel() {
    var selectedTab by mutableIntStateOf(0)

    private var initialHomeFocusConsumed = false

    fun consumeInitialHomeFocus(): Boolean {
        if (initialHomeFocusConsumed) return false
        initialHomeFocusConsumed = true
        return true
    }

    var homeState by mutableStateOf<UiState<List<Section>>>(UiState.Loading)
        private set

    var historyList by mutableStateOf<List<HistoryItem>>(emptyList())
        private set

    val categoryStates = mutableStateMapOf<Int, CategoryState>()

    var searchState by mutableStateOf(SearchState())
        private set

    init {
        loadHome()
    }

    fun refreshHistory(store: HistoryStore) {
        historyList = store.list()
    }

    fun loadHome() {
        homeState = UiState.Loading
        viewModelScope.launch {
            homeState = try {
                val sections = HuavodApi.home()
                if (sections.isEmpty()) {
                    UiState.Error("未解析到首页内容")
                } else {
                    UiState.Success(sections)
                }
            } catch (e: Exception) {
                UiState.Error(e.message ?: "加载失败")
            }
        }
    }

    fun ensureCategoryLoaded(typeId: Int) {
        val existing = categoryStates[typeId]
        if (existing != null && (existing.items.isNotEmpty() || existing.isLoading)) return
        loadCategoryPage(typeId, reset = true)
    }

    fun retryCategory(typeId: Int) {
        loadCategoryPage(typeId, reset = true)
    }

    fun loadMoreCategory(typeId: Int) {
        val st = categoryStates[typeId] ?: return
        if (st.isLoading || st.isLoadingMore || st.endReached) return
        if (st.page >= st.totalPages) {
            categoryStates[typeId] = st.copy(endReached = true)
            return
        }
        loadCategoryPage(typeId, reset = false)
    }

    private fun loadCategoryPage(typeId: Int, reset: Boolean) {
        val current = categoryStates[typeId] ?: CategoryState()
        val targetPage = if (reset) 1 else current.page + 1
        categoryStates[typeId] = if (reset) {
            CategoryState(isLoading = true)
        } else {
            current.copy(isLoadingMore = true, error = null)
        }

        viewModelScope.launch {
            try {
                val result = HuavodApi.category(typeId, targetPage)
                val existingIds = if (reset) emptySet() else current.items.map { it.id }.toSet()
                val newItems = result.items.filterNot { it.id in existingIds }
                val combined = if (reset) result.items else current.items + newItems
                val reachedEnd = result.items.isEmpty() || targetPage >= result.totalPages
                categoryStates[typeId] = CategoryState(
                    items = combined,
                    page = targetPage,
                    totalPages = result.totalPages.coerceAtLeast(1),
                    isLoading = false,
                    isLoadingMore = false,
                    error = null,
                    endReached = reachedEnd
                )
            } catch (e: Exception) {
                categoryStates[typeId] = (categoryStates[typeId] ?: CategoryState()).copy(
                    isLoading = false,
                    isLoadingMore = false,
                    error = e.message ?: "加载失败"
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        searchState = searchState.copy(query = query)
    }

    fun submitSearch() {
        val q = searchState.query.trim()
        if (q.isEmpty()) return
        searchState = SearchState(
            query = q,
            lastSubmitted = q,
            isLoading = true
        )
        loadSearchPage(q, page = 1, reset = true)
    }

    fun loadMoreSearch() {
        val st = searchState
        if (st.lastSubmitted.isEmpty() || st.isLoading || st.isLoadingMore || st.endReached) return
        if (st.page >= st.totalPages) {
            searchState = st.copy(endReached = true)
            return
        }
        loadSearchPage(st.lastSubmitted, page = st.page + 1, reset = false)
    }

    private fun loadSearchPage(query: String, page: Int, reset: Boolean) {
        val current = searchState
        if (!reset) {
            searchState = current.copy(isLoadingMore = true, error = null)
        }
        viewModelScope.launch {
            try {
                val result = HuavodApi.search(query, page)
                if (searchState.lastSubmitted != query) return@launch
                val existingIds = if (reset) emptySet() else current.items.map { it.id }.toSet()
                val newItems = result.items.filterNot { it.id in existingIds }
                val combined = if (reset) result.items else current.items + newItems
                val reachedEnd = result.items.isEmpty() || page >= result.totalPages
                searchState = searchState.copy(
                    items = combined,
                    page = page,
                    totalPages = result.totalPages.coerceAtLeast(1),
                    isLoading = false,
                    isLoadingMore = false,
                    error = null,
                    endReached = reachedEnd
                )
            } catch (e: Exception) {
                if (searchState.lastSubmitted != query) return@launch
                searchState = searchState.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    error = e.message ?: "搜索失败"
                )
            }
        }
    }
}

class DetailViewModel : ViewModel() {
    var state by mutableStateOf<UiState<VodDetail>>(UiState.Loading)
        private set

    fun load(id: String) {
        state = UiState.Loading
        viewModelScope.launch {
            state = try {
                val detail = HuavodApi.detail(id)
                if (detail.title.isBlank() && detail.sources.isEmpty()) {
                    UiState.Error("未解析到视频详情")
                } else {
                    UiState.Success(detail)
                }
            } catch (e: Exception) {
                UiState.Error(e.message ?: "加载失败")
            }
        }
    }
}
