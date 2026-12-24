import SwiftUI

private let iosCategories: [(Int, String)] = [
    (1, "电影"),
    (2, "电视剧"),
    (3, "综艺"),
    (4, "动漫"),
    (5, "短剧"),
    (42, "纪录片"),
    (53, "4K"),
]

struct MainTabView: View {
    @EnvironmentObject private var history: HistoryStore
    @StateObject private var homeVM = HomeViewModel()
    @StateObject private var categoryVM = CategoryViewModel()
    @StateObject private var searchVM = SearchViewModel()

    var body: some View {
        TabView {
            HomeTabView(vm: homeVM)
                .tabItem {
                    Label("首页", systemImage: "house.fill")
                }

            CategoryTabView(vm: categoryVM)
                .tabItem {
                    Label("分类", systemImage: "square.grid.2x2.fill")
                }

            SearchTabView(vm: searchVM)
                .tabItem {
                    Label("搜索", systemImage: "magnifyingglass")
                }
        }
        .tint(AppTheme.accentRed)
    }
}

private struct HomeTabView: View {
    @EnvironmentObject private var history: HistoryStore
    @ObservedObject var vm: HomeViewModel

    var body: some View {
        NavigationStack {
            ZStack {
                AppTheme.bgDark.ignoresSafeArea()
                switch vm.state {
                case .loading:
                    ProgressView("加载中...")
                        .tint(AppTheme.accentRed)
                        .foregroundColor(AppTheme.textSecondary)
                case .error(let msg):
                    ErrorStateView(message: msg) {
                        Task { await vm.load() }
                    }
                case .loaded(let sections):
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 22) {
                            if !history.items.isEmpty {
                                let histVods = history.items.map {
                                    Vod(
                                        id: $0.id,
                                        title: $0.title,
                                        poster: $0.poster,
                                        remark: $0.epName.isEmpty ? nil : $0.epName
                                    )
                                }
                                SectionRowView(title: "继续观看", items: histVods, wide: false)
                            }

                            ForEach(Array(sections.enumerated()), id: \.offset) { _, sec in
                                SectionRowView(title: sec.title, items: sec.items, wide: sec.wide)
                            }
                        }
                        .padding(.top, 12)
                        .padding(.bottom, 24)
                    }
                    .refreshable {
                        await vm.load()
                    }
                }
            }
            .navigationTitle("华视影院")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(AppTheme.bgSurface, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .navigationDestination(for: String.self) { vodId in
                DetailView(vodId: vodId)
            }
        }
    }
}

private struct SectionRowView: View {
    let title: String
    let items: [Vod]
    let wide: Bool

    private var isRank: Bool {
        !wide && items.allSatisfy { ($0.poster ?? "").isEmpty }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title)
                .font(.system(size: 17, weight: .semibold))
                .foregroundColor(.white)
                .padding(.horizontal, 16)

            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 10) {
                    ForEach(Array(items.enumerated()), id: \.offset) { idx, vod in
                        NavigationLink(value: vod.id) {
                            if wide {
                                WideCardView(vod: vod)
                            } else if isRank {
                                RankCardView(rank: idx + 1, vod: vod)
                            } else {
                                PosterCardView(vod: vod, fixedWidth: 112)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 16)
            }
        }
    }
}

private struct CategoryTabView: View {
    @ObservedObject var vm: CategoryViewModel

    private let columns = [GridItem(.adaptive(minimum: 104, maximum: 150), spacing: 10)]

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(iosCategories, id: \.0) { (typeId, label) in
                            let selected = vm.selectedTypeId == typeId
                            Button {
                                vm.selectedTypeId = typeId
                                vm.ensureLoaded(typeId)
                            } label: {
                                Text(label)
                                    .font(.system(size: 13, weight: selected ? .semibold : .regular))
                                    .foregroundColor(selected ? .white : AppTheme.textSecondary)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 7)
                                    .background(selected ? AppTheme.accentRed : AppTheme.bgCard)
                                    .cornerRadius(16)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                }
                .background(AppTheme.bgSurface)

                let data = vm.pages[vm.selectedTypeId] ?? CategoryPageData(isLoading: true)
                VodGridView(
                    data: data,
                    columns: columns,
                    emptyText: "暂无内容",
                    onRetry: { Task { await vm.load(typeId: vm.selectedTypeId, reset: true) } },
                    onLoadMore: { Task { await vm.load(typeId: vm.selectedTypeId, reset: false) } }
                )
            }
            .background(AppTheme.bgDark)
            .navigationTitle("分类")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(AppTheme.bgSurface, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .navigationDestination(for: String.self) { vodId in
                DetailView(vodId: vodId)
            }
            .onAppear {
                vm.ensureLoaded(vm.selectedTypeId)
            }
        }
    }
}

private struct SearchTabView: View {
    @ObservedObject var vm: SearchViewModel

    private let columns = [GridItem(.adaptive(minimum: 104, maximum: 150), spacing: 10)]

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    TextField("输入片名、演员或关键词...", text: $vm.query)
                        .textFieldStyle(.plain)
                        .foregroundColor(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .background(AppTheme.bgCard)
                        .cornerRadius(10)
                        .submitLabel(.search)
                        .onSubmit { vm.submit() }

                    Button("搜索") { vm.submit() }
                        .font(.system(size: 14, weight: .medium))
                        .foregroundColor(.white)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(AppTheme.accentRed)
                        .cornerRadius(10)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(AppTheme.bgSurface)

                if vm.lastSubmitted.isEmpty && !vm.data.isLoading {
                    Spacer()
                    Text("请输入关键词开始搜索")
                        .foregroundColor(AppTheme.textMuted)
                        .font(.system(size: 15))
                    Spacer()
                } else {
                    VodGridView(
                        data: vm.data,
                        columns: columns,
                        emptyText: "未找到相关影片",
                        onRetry: { vm.submit() },
                        onLoadMore: { vm.loadMore() }
                    )
                }
            }
            .background(AppTheme.bgDark)
            .navigationTitle("搜索")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(AppTheme.bgSurface, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .navigationDestination(for: String.self) { vodId in
                DetailView(vodId: vodId)
            }
        }
    }
}

private struct VodGridView: View {
    let data: CategoryPageData
    let columns: [GridItem]
    let emptyText: String
    let onRetry: () -> Void
    let onLoadMore: () -> Void

    var body: some View {
        ZStack {
            AppTheme.bgDark.ignoresSafeArea()
            if data.isLoading && data.items.isEmpty {
                ProgressView("加载中...")
                    .tint(AppTheme.accentRed)
                    .foregroundColor(AppTheme.textSecondary)
            } else if let err = data.error, data.items.isEmpty {
                ErrorStateView(message: err, onRetry: onRetry)
            } else if data.items.isEmpty {
                Text(emptyText)
                    .foregroundColor(AppTheme.textMuted)
                    .font(.system(size: 15))
            } else {
                ScrollView {
                    LazyVGrid(columns: columns, spacing: 14) {
                        ForEach(Array(data.items.enumerated()), id: \.offset) { idx, vod in
                            NavigationLink(value: vod.id) {
                                PosterCardView(vod: vod)
                            }
                            .buttonStyle(.plain)
                            .onAppear {
                                if idx >= data.items.count - 10 {
                                    onLoadMore()
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.top, 12)
                    .padding(.bottom, 24)

                    if data.isLoadingMore {
                        ProgressView()
                            .tint(AppTheme.accentRed)
                            .padding(.vertical, 16)
                    } else if let err = data.error {
                        Text("加载更多失败：\(err)")
                            .font(.caption)
                            .foregroundColor(AppTheme.textError)
                            .padding(.vertical, 12)
                    }
                }
            }
        }
    }
}

struct ErrorStateView: View {
    let message: String
    let onRetry: () -> Void

    var body: some View {
        VStack(spacing: 14) {
            Text(message)
                .foregroundColor(AppTheme.textError)
                .multilineTextAlignment(.center)
                .font(.system(size: 15))
                .padding(.horizontal, 24)
            Button("重试", action: onRetry)
                .foregroundColor(.white)
                .padding(.horizontal, 22)
                .padding(.vertical, 9)
                .background(AppTheme.accentRed)
                .cornerRadius(8)
        }
    }
}
