import SwiftUI

struct PlaybackRequest: Identifiable {
    let id = UUID()
    let vodId: String
    let title: String
    let poster: String?
    let sid: Int
    let nid: Int
    let epNames: [String]
    let epNids: [Int]
}

struct DetailView: View {
    let vodId: String
    @EnvironmentObject private var history: HistoryStore
    @StateObject private var vm = DetailViewModel()
    @State private var selectedSourceIdx = 0
    @State private var reversed = false
    @State private var expandDesc = false
    @State private var playbackRequest: PlaybackRequest?

    var body: some View {
        ZStack {
            AppTheme.bgDark.ignoresSafeArea()
            switch vm.state {
            case .loading:
                ProgressView("加载详情中...")
                    .tint(AppTheme.accentRed)
                    .foregroundColor(AppTheme.textSecondary)
            case .error(let msg):
                ErrorStateView(message: msg) {
                    Task { await vm.load(id: vodId) }
                }
            case .loaded(let detail):
                detailBody(detail)
            }
        }
        .navigationTitle(titleText)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(AppTheme.bgSurface, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .task(id: vodId) {
            await vm.load(id: vodId)
            if case .loaded(let detail) = vm.state, let h = history.get(id: vodId) {
                if let idx = detail.sources.firstIndex(where: { $0.episodes.contains { $0.sid == h.sid } }) {
                    selectedSourceIdx = idx
                }
            }
        }
        .fullScreenCover(item: $playbackRequest) { req in
            PlayerView(request: req)
                .environmentObject(history)
        }
    }

    private var titleText: String {
        if case .loaded(let detail) = vm.state, !detail.title.isEmpty {
            return detail.title
        }
        return "详情"
    }

    @ViewBuilder
    private func detailBody(_ detail: VodDetail) -> some View {
        let hist = history.get(id: detail.id)
        let safeIdx = min(selectedSourceIdx, max(0, detail.sources.count - 1))
        let currentSource = detail.sources.indices.contains(safeIdx) ? detail.sources[safeIdx] : nil
        let eps = reversed ? (currentSource?.episodes.reversed() ?? []) : (currentSource?.episodes ?? [])
        let resumeTarget = findResumeTarget(detail: detail, history: hist)

        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(alignment: .top, spacing: 14) {
                    CachedAsyncImage(urlString: detail.poster, maxPixelSize: 450)
                        .frame(width: 118, height: 172)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                    VStack(alignment: .leading, spacing: 6) {
                        Text(detail.title)
                            .font(.system(size: 20, weight: .bold))
                            .foregroundColor(.white)
                            .lineLimit(2)

                        if let score = detail.score, !score.isEmpty {
                            Text("★ \(score)")
                                .font(.system(size: 14, weight: .bold))
                                .foregroundColor(AppTheme.gold)
                        }

                        ForEach(Array(detail.infoLines.prefix(4).enumerated()), id: \.offset) { _, line in
                            Text(line)
                                .font(.system(size: 12))
                                .foregroundColor(AppTheme.textSecondary)
                                .lineLimit(2)
                        }
                    }
                    Spacer(minLength: 0)
                }

                if let desc = detail.desc, !desc.isEmpty {
                    Text(desc)
                        .font(.system(size: 13))
                        .foregroundColor(AppTheme.textMuted)
                        .lineLimit(expandDesc ? nil : 3)
                        .onTapGesture { expandDesc.toggle() }
                }

                HStack(spacing: 10) {
                    Button {
                        if let (src, ep) = resumeTarget {
                            launchPlay(detail: detail, source: src, episode: ep)
                        }
                    } label: {
                        Text(playLabel(history: hist, target: resumeTarget))
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 11)
                            .background(AppTheme.accentRed)
                            .cornerRadius(10)
                    }

                    Button {
                        reversed.toggle()
                    } label: {
                        Text(reversed ? "正序" : "倒序")
                            .font(.system(size: 14))
                            .foregroundColor(AppTheme.textSecondary)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 11)
                            .background(AppTheme.bgCard)
                            .cornerRadius(10)
                    }
                }

                if !detail.sources.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(Array(detail.sources.enumerated()), id: \.offset) { idx, src in
                                let active = idx == safeIdx
                                Button {
                                    selectedSourceIdx = idx
                                } label: {
                                    Text("\(src.name) (\(src.episodes.count))")
                                        .font(.system(size: 13, weight: active ? .semibold : .regular))
                                        .foregroundColor(active ? .white : AppTheme.textSecondary)
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 7)
                                        .background(active ? Color(hex: 0x3A161A) : AppTheme.bgCard)
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 16)
                                                .stroke(active ? AppTheme.accentRed : Color.clear, lineWidth: 1)
                                        )
                                        .cornerRadius(16)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }

                if let src = currentSource, !eps.isEmpty {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 90, maximum: 180), spacing: 8)], spacing: 8) {
                        ForEach(eps) { ep in
                            let isCurrent = hist?.sid == ep.sid && hist?.nid == ep.nid
                            Button {
                                launchPlay(detail: detail, source: src, episode: ep)
                            } label: {
                                EpisodeTile(name: ep.name, isCurrent: isCurrent)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                } else {
                    Text("暂无播放线路")
                        .foregroundColor(AppTheme.textMuted)
                        .font(.system(size: 14))
                }
            }
            .padding(16)
        }
    }

    private func findResumeTarget(detail: VodDetail, history: HistoryItem?) -> (PlaySource, Episode)? {
        if let h = history {
            for src in detail.sources {
                if let ep = src.episodes.first(where: { $0.sid == h.sid && $0.nid == h.nid }) {
                    return (src, ep)
                }
            }
        }
        guard let firstSrc = detail.sources.first, let firstEp = firstSrc.episodes.first else {
            return nil
        }
        return (firstSrc, firstEp)
    }

    private func playLabel(history: HistoryItem?, target: (PlaySource, Episode)?) -> String {
        if let h = history, target != nil, !h.epName.isEmpty {
            return "继续播放 · \(h.epName)"
        }
        return "播放第一集"
    }

    private func launchPlay(detail: VodDetail, source: PlaySource, episode: Episode) {
        history.save(
            id: detail.id,
            title: detail.title,
            poster: detail.poster,
            sid: episode.sid,
            nid: episode.nid,
            epName: episode.name
        )
        playbackRequest = PlaybackRequest(
            vodId: detail.id,
            title: detail.title,
            poster: detail.poster,
            sid: episode.sid,
            nid: episode.nid,
            epNames: source.episodes.map(\.name),
            epNids: source.episodes.map(\.nid)
        )
    }
}

private struct EpisodeTile: View {
    let name: String
    let isCurrent: Bool

    var body: some View {
        let display = EpisodeDisplay(name: name)
        VStack(spacing: 2) {
            Text(display.title)
                .font(.system(size: 13, weight: isCurrent ? .semibold : .regular))
                .foregroundColor(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            if let tag = display.tag {
                Text(tag)
                    .font(.system(size: 11, weight: isCurrent ? .semibold : .medium))
                    .foregroundColor(isCurrent ? Color(hex: 0xFF9AA0) : AppTheme.textSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 34)
        .padding(.horizontal, 6)
        .padding(.vertical, 8)
        .background(isCurrent ? Color(hex: 0x3A161A) : AppTheme.bgCard)
        .overlay(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .stroke(isCurrent ? AppTheme.accentRed : Color.clear, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }
}
