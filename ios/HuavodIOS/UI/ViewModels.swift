import Foundation

enum LoadState<T> {
    case loading
    case error(String)
    case loaded(T)
}

@MainActor
final class HomeViewModel: ObservableObject {
    @Published var state: LoadState<[Section]> = .loading

    init() {
        Task { await load() }
    }

    func load() async {
        state = .loading
        do {
            let sections = try await HuavodApi.shared.home()
            state = sections.isEmpty ? .error("未解析到首页内容") : .loaded(sections)
        } catch {
            state = .error(error.localizedDescription)
        }
    }
}

struct CategoryPageData {
    var items: [Vod] = []
    var page: Int = 0
    var totalPages: Int = 1
    var isLoading: Bool = false
    var isLoadingMore: Bool = false
    var error: String?
    var endReached: Bool = false
}

@MainActor
final class CategoryViewModel: ObservableObject {
    @Published var selectedTypeId: Int = 1
    @Published var pages: [Int: CategoryPageData] = [:]

    func ensureLoaded(_ typeId: Int) {
        if let existing = pages[typeId], (!existing.items.isEmpty || existing.isLoading) {
            return
        }
        Task { await load(typeId: typeId, reset: true) }
    }

    func load(typeId: Int, reset: Bool) async {
        let current = pages[typeId] ?? CategoryPageData()
        if !reset && (current.isLoading || current.isLoadingMore || current.endReached) {
            return
        }
        let targetPage = reset ? 1 : current.page + 1
        var pending = reset ? CategoryPageData(isLoading: true) : current
        pending.isLoadingMore = !reset
        pending.error = nil
        pages[typeId] = pending

        do {
            let res = try await HuavodApi.shared.category(typeId: typeId, page: targetPage)
            var next = pages[typeId] ?? CategoryPageData()
            let existingIds = reset ? Set<String>() : Set(next.items.map(\.id))
            let merged = reset ? res.items : (next.items + res.items.filter { !existingIds.contains($0.id) })
            next.items = merged
            next.page = targetPage
            next.totalPages = max(1, res.totalPages)
            next.isLoading = false
            next.isLoadingMore = false
            next.error = nil
            next.endReached = res.items.isEmpty || targetPage >= next.totalPages
            pages[typeId] = next
        } catch {
            var next = pages[typeId] ?? CategoryPageData()
            next.isLoading = false
            next.isLoadingMore = false
            next.error = error.localizedDescription
            pages[typeId] = next
        }
    }
}

@MainActor
final class SearchViewModel: ObservableObject {
    @Published var query: String = ""
    @Published var lastSubmitted: String = ""
    @Published var data = CategoryPageData()

    func submit() {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        lastSubmitted = q
        data = CategoryPageData(isLoading: true)
        Task { await fetch(query: q, page: 1, reset: true) }
    }

    func loadMore() {
        guard !lastSubmitted.isEmpty, !data.isLoading, !data.isLoadingMore, !data.endReached else { return }
        let nextPage = data.page + 1
        data.isLoadingMore = true
        data.error = nil
        let q = lastSubmitted
        Task { await fetch(query: q, page: nextPage, reset: false) }
    }

    private func fetch(query: String, page: Int, reset: Bool) async {
        do {
            let res = try await HuavodApi.shared.search(wd: query, page: page)
            guard lastSubmitted == query else { return }
            let existingIds = reset ? Set<String>() : Set(data.items.map(\.id))
            data.items = reset ? res.items : (data.items + res.items.filter { !existingIds.contains($0.id) })
            data.page = page
            data.totalPages = max(1, res.totalPages)
            data.isLoading = false
            data.isLoadingMore = false
            data.error = nil
            data.endReached = res.items.isEmpty || page >= data.totalPages
        } catch {
            guard lastSubmitted == query else { return }
            data.isLoading = false
            data.isLoadingMore = false
            data.error = error.localizedDescription
        }
    }
}

@MainActor
final class DetailViewModel: ObservableObject {
    @Published var state: LoadState<VodDetail> = .loading

    func load(id: String) async {
        state = .loading
        do {
            let detail = try await HuavodApi.shared.detail(id: id)
            if detail.title.isEmpty && detail.sources.isEmpty {
                state = .error("未解析到视频详情")
            } else {
                state = .loaded(detail)
            }
        } catch {
            state = .error(error.localizedDescription)
        }
    }
}
