import AVFoundation
import AVKit
import SwiftUI
import UIKit

struct PlayerView: View {
    let request: PlaybackRequest
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var history: HistoryStore

    @State private var player = AVPlayer()
    @State private var currentNid: Int
    @State private var displayTitle: String = ""
    @State private var showControls = false
    @State private var showOverlayBar = true
    @State private var hideBarTask: Task<Void, Never>?
    @State private var isLandscape = true
    @State private var isAdPlaying = false
    @State private var statusBadge: String?
    @State private var errorMessage: String?
    @State private var isLoading = true
    @State private var resumeNotice: String?
    @State private var playTask: Task<Void, Never>?
    @State private var saveTimer: Timer?
    @State private var endObserver: NSObjectProtocol?
    @State private var adEndedContinuation: CheckedContinuation<Void, Never>?

    private var topBarVisible: Bool {
        isAdPlaying || isLoading || errorMessage != nil || showOverlayBar
    }

    init(request: PlaybackRequest) {
        self.request = request
        _currentNid = State(initialValue: request.nid)
        _displayTitle = State(initialValue: request.title)
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            AVPlayerViewRepresentable(
                player: player,
                showsControls: showControls,
                onToggleOverlay: handleToggleOverlay,
                onControlInteraction: handleControlInteraction
            )
                .ignoresSafeArea()

            VStack {
                HStack(spacing: 10) {
                    Button {
                        saveCurrentPos()
                        cleanup()
                        OrientationManager.set(.portrait)
                        dismiss()
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "chevron.left")
                            Text("返回")
                        }
                        .font(.system(size: 14, weight: .medium))
                        .foregroundColor(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Color.black.opacity(0.65))
                        .cornerRadius(16)
                    }

                    Text(displayTitle)
                        .font(.system(size: 14, weight: .medium))
                        .foregroundColor(.white)
                        .lineLimit(1)

                    Spacer()

                    if !isAdPlaying && errorMessage == nil {
                        if let prev = prevNid() {
                            Button("上一集") { startEpisode(nid: prev) }
                                .font(.system(size: 12))
                                .foregroundColor(.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(Color.black.opacity(0.65))
                                .cornerRadius(12)
                        }
                        if let next = nextNid() {
                            Button("下一集") { startEpisode(nid: next) }
                                .font(.system(size: 12))
                                .foregroundColor(.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(Color.black.opacity(0.65))
                                .cornerRadius(12)
                        }
                    }

                    if UIDevice.current.userInterfaceIdiom == .phone {
                        Button {
                            isLandscape.toggle()
                            OrientationManager.set(isLandscape ? .landscape : .portrait)
                            handleControlInteraction()
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: isLandscape ? "rectangle.portrait" : "rectangle")
                                Text(isLandscape ? "竖屏" : "横屏")
                            }
                            .font(.system(size: 12))
                            .foregroundColor(.white)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Color.black.opacity(0.65))
                            .cornerRadius(12)
                        }
                    }

                    if let badge = statusBadge {
                        Text(badge)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundColor(AppTheme.gold)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 5)
                            .background(Color.black.opacity(0.78))
                            .cornerRadius(14)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, showControls ? 54 : 12)
                .opacity(topBarVisible ? 1 : 0)
                .allowsHitTesting(topBarVisible)
                .animation(.easeInOut(duration: 0.22), value: topBarVisible)

                Spacer()

                if let notice = resumeNotice {
                    Text(notice)
                        .font(.system(size: 13))
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(Color.black.opacity(0.78))
                        .cornerRadius(14)
                        .padding(.bottom, 28)
                }
            }

            if isLoading && errorMessage == nil {
                ProgressView()
                    .scaleEffect(1.3)
                    .tint(AppTheme.accentRed)
            }

            if let err = errorMessage {
                VStack(spacing: 14) {
                    Text("播放失败：\(err)")
                        .font(.system(size: 15))
                        .foregroundColor(AppTheme.textError)
                        .multilineTextAlignment(.center)
                    Button("重试") { startEpisode(nid: currentNid) }
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 22)
                        .padding(.vertical, 9)
                        .background(AppTheme.accentRed)
                        .cornerRadius(8)
                }
                .padding(24)
                .background(AppTheme.bgSurface.opacity(0.92))
                .cornerRadius(12)
                .padding(24)
            }
        }
        .statusBarHidden(true)
        .persistentSystemOverlays(.hidden)
        .onAppear {
            isLandscape = true
            OrientationManager.set(.landscape)
            startPositionSaver()
            startEpisode(nid: currentNid)
        }
        .onDisappear {
            saveCurrentPos()
            cleanup()
            OrientationManager.set(.portrait)
        }
    }

    private func currentEpName(for nid: Int) -> String {
        if let idx = request.epNids.firstIndex(of: nid), idx < request.epNames.count {
            return request.epNames[idx]
        }
        return "第\(nid)集"
    }

    private func prevNid() -> Int? {
        guard let idx = request.epNids.firstIndex(of: currentNid), idx > 0 else { return nil }
        return request.epNids[idx - 1]
    }

    private func nextNid() -> Int? {
        guard let idx = request.epNids.firstIndex(of: currentNid), idx + 1 < request.epNids.count else { return nil }
        return request.epNids[idx + 1]
    }

    private func startEpisode(nid: Int) {
        playTask?.cancel()
        hideBarTask?.cancel()
        resumeAdContinuationIfNeeded()
        removeEndObserver()
        player.pause()
        player.replaceCurrentItem(with: nil)

        currentNid = nid
        let epName = currentEpName(for: nid)
        displayTitle = "\(request.title) - \(epName)"
        errorMessage = nil
        statusBadge = nil
        resumeNotice = nil
        showControls = false
        showOverlayBar = true
        isAdPlaying = false
        isLoading = true

        history.save(
            id: request.vodId,
            title: request.title,
            poster: request.poster,
            sid: request.sid,
            nid: nid,
            epName: epName
        )

        playTask = Task { @MainActor in
            do {
                let cfg = try await HuavodApi.shared.playerConfig(id: request.vodId, sid: request.sid, nid: nid)
                guard !Task.isCancelled else { return }
                if !cfg.name.isEmpty {
                    displayTitle = cfg.name
                }
                if let inlineUrl = cfg.inlineUrl {
                    await playMainVideo(urlString: inlineUrl, nid: nid)
                    return
                }
                guard let mt = cfg.mt else {
                    throw HuavodError.message("未获取到播放凭证")
                }

                let waitMs = cfg.adDurationMs > 0 ? cfg.adDurationMs + 500 : 0
                let hasPreroll = (cfg.prerollUrl?.isEmpty == false)
                let epKey = "\(request.vodId)-\(request.sid)-\(nid)"

                if hasPreroll || waitMs > 0 {
                    isAdPlaying = true
                    showControls = false
                    player.isMuted = false
                    player.volume = 1.0

                    let startDate = Date()
                    if let prerollStr = cfg.prerollUrl, let adUrl = URL(string: prerollStr) {
                        let adItem = makePlayerItem(url: adUrl)
                        player.replaceCurrentItem(with: adItem)
                        isLoading = false
                        player.play()
                        installEndObserver(for: adItem) { [weak player] _ in
                            _ = player
                            Task { @MainActor in
                                self.resumeAdContinuationIfNeeded()
                            }
                        }
                    }

                    let waitSec = Double(waitMs) / 1000.0
                    let resolveTask = Task<String, Error> {
                        let elapsed = Date().timeIntervalSince(startDate)
                        let rem = max(0, waitSec - elapsed)
                        if rem > 0 {
                            try await Task.sleep(nanoseconds: UInt64(rem * 1_000_000_000))
                        }
                        return try await HuavodApi.shared.resolveUrl(mt: mt, episode: epKey)
                    }

                    while !Task.isCancelled {
                        let elapsed = Date().timeIntervalSince(startDate)
                        let remain = max(0, Int(ceil(waitSec - elapsed)))
                        statusBadge = hasPreroll ? "广告 · \(remain) 秒" : "加载中 \(remain) 秒"
                        if elapsed >= waitSec { break }
                        try await Task.sleep(nanoseconds: 250_000_000)
                    }
                    guard !Task.isCancelled else {
                        resolveTask.cancel()
                        return
                    }

                    let mainUrl = try await resolveTask.value
                    guard !Task.isCancelled else { return }

                    if hasPreroll && !hasCurrentItemEnded() {
                        statusBadge = "广告即将结束..."
                        await withCheckedContinuation { (cont: CheckedContinuation<Void, Never>) in
                            if hasCurrentItemEnded() {
                                cont.resume()
                            } else {
                                adEndedContinuation = cont
                            }
                        }
                    }
                    guard !Task.isCancelled else { return }

                    isAdPlaying = false
                    statusBadge = nil
                    await playMainVideo(urlString: mainUrl, nid: nid)
                } else {
                    let mainUrl = try await HuavodApi.shared.resolveUrl(mt: mt, episode: epKey)
                    guard !Task.isCancelled else { return }
                    await playMainVideo(urlString: mainUrl, nid: nid)
                }
            } catch is CancellationError {
                return
            } catch {
                guard !Task.isCancelled else { return }
                isAdPlaying = false
                isLoading = false
                statusBadge = nil
                errorMessage = error.localizedDescription
            }
        }
    }

    @MainActor
    private func playMainVideo(urlString: String, nid: Int) async {
        guard let url = URL(string: urlString) else {
            errorMessage = "无效视频地址"
            isLoading = false
            return
        }
        removeEndObserver()
        let item = makePlayerItem(url: url)
        player.replaceCurrentItem(with: item)
        isAdPlaying = false
        showControls = true
        showOverlayBar = true
        isLoading = false
        statusBadge = nil
        player.play()
        scheduleHideOverlay(after: 3.5)

        installEndObserver(for: item) { _ in
            Task { @MainActor in
                if let next = self.nextNid() {
                    self.history.savePos(id: self.request.vodId, sid: self.request.sid, nid: nid, seconds: 0)
                    self.startEpisode(nid: next)
                }
            }
        }

        // Attempt resume position after duration loads
        let savedPos = history.getPos(id: request.vodId, sid: request.sid, nid: nid)
        if savedPos > 30 {
            for _ in 0..<20 {
                guard !Task.isCancelled else { return }
                let dur = item.duration.seconds
                if dur.isFinite && dur > 90 {
                    if savedPos < dur - 60 {
                        let target = CMTime(seconds: savedPos, preferredTimescale: 600)
                        await player.seek(to: target)
                        resumeNotice = "已从 \(formatTime(savedPos)) 继续"
                        Task { @MainActor in
                            try? await Task.sleep(nanoseconds: 3_000_000_000)
                            resumeNotice = nil
                        }
                    }
                    break
                }
                try? await Task.sleep(nanoseconds: 300_000_000)
            }
        }
    }

    private func makePlayerItem(url: URL) -> AVPlayerItem {
        let headers: [String: String] = [
            "User-Agent": HuavodApi.userAgent,
            "Referer": "https://huavod.com/",
        ]
        let asset = AVURLAsset(url: url, options: ["AVURLAssetHTTPHeaderFieldsKey": headers])
        return AVPlayerItem(asset: asset)
    }

    private func hasCurrentItemEnded() -> Bool {
        guard let item = player.currentItem else { return true }
        if item.status == .failed { return true }
        let dur = item.duration.seconds
        let cur = item.currentTime().seconds
        if dur.isFinite && dur > 0 && cur.isFinite && cur >= dur - 0.5 {
            return true
        }
        return false
    }

    private func installEndObserver(for item: AVPlayerItem, handler: @escaping (Notification) -> Void) {
        removeEndObserver()
        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main,
            using: handler
        )
    }

    private func removeEndObserver() {
        if let obs = endObserver {
            NotificationCenter.default.removeObserver(obs)
            endObserver = nil
        }
    }

    private func resumeAdContinuationIfNeeded() {
        if let cont = adEndedContinuation {
            adEndedContinuation = nil
            cont.resume()
        }
    }

    private func startPositionSaver() {
        saveTimer?.invalidate()
        saveTimer = Timer.scheduledTimer(withTimeInterval: 10, repeats: true) { _ in
            Task { @MainActor in
                saveCurrentPos()
            }
        }
    }

    private func saveCurrentPos() {
        guard !isAdPlaying, errorMessage == nil else { return }
        let sec = player.currentTime().seconds
        if sec.isFinite && sec > 1 {
            history.savePos(id: request.vodId, sid: request.sid, nid: currentNid, seconds: sec)
        }
    }

    private func cleanup() {
        playTask?.cancel()
        playTask = nil
        hideBarTask?.cancel()
        hideBarTask = nil
        saveTimer?.invalidate()
        saveTimer = nil
        removeEndObserver()
        resumeAdContinuationIfNeeded()
        player.pause()
        player.replaceCurrentItem(with: nil)
    }

    private func scheduleHideOverlay(after seconds: Double = 3.5) {
        hideBarTask?.cancel()
        hideBarTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
            guard !Task.isCancelled else { return }
            if !isAdPlaying && !isLoading && errorMessage == nil {
                withAnimation(.easeInOut(duration: 0.22)) {
                    showOverlayBar = false
                }
            }
        }
    }

    private func handleToggleOverlay() {
        guard !isAdPlaying, !isLoading, errorMessage == nil else { return }
        let next = !showOverlayBar
        withAnimation(.easeInOut(duration: 0.22)) {
            showOverlayBar = next
        }
        if next {
            scheduleHideOverlay(after: 4.0)
        } else {
            hideBarTask?.cancel()
        }
    }

    private func handleControlInteraction() {
        guard !isAdPlaying, !isLoading, errorMessage == nil else { return }
        if showOverlayBar {
            scheduleHideOverlay(after: 4.0)
        }
    }

    private func formatTime(_ seconds: Double) -> String {
        let total = max(0, Int(seconds))
        return String(format: "%02d:%02d", total / 60, total % 60)
    }
}

private struct AVPlayerViewRepresentable: UIViewControllerRepresentable {
    let player: AVPlayer
    let showsControls: Bool
    let onToggleOverlay: () -> Void
    let onControlInteraction: () -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(
            onToggleOverlay: onToggleOverlay,
            onControlInteraction: onControlInteraction
        )
    }

    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let vc = AVPlayerViewController()
        vc.player = player
        vc.showsPlaybackControls = showsControls
        vc.allowsPictureInPicturePlayback = true
        vc.canStartPictureInPictureAutomaticallyFromInline = true
        vc.view.backgroundColor = .black

        let tap = UITapGestureRecognizer(
            target: context.coordinator,
            action: #selector(Coordinator.handleTap(_:))
        )
        tap.cancelsTouchesInView = false
        tap.delegate = context.coordinator
        vc.view.addGestureRecognizer(tap)

        return vc
    }

    func updateUIViewController(_ vc: AVPlayerViewController, context: Context) {
        context.coordinator.onToggleOverlay = onToggleOverlay
        context.coordinator.onControlInteraction = onControlInteraction
        if vc.player !== player {
            vc.player = player
        }
        if vc.showsPlaybackControls != showsControls {
            vc.showsPlaybackControls = showsControls
        }
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var onToggleOverlay: () -> Void
        var onControlInteraction: () -> Void
        private var lastTouchOnControl = false

        init(
            onToggleOverlay: @escaping () -> Void,
            onControlInteraction: @escaping () -> Void
        ) {
            self.onToggleOverlay = onToggleOverlay
            self.onControlInteraction = onControlInteraction
        }

        func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer,
            shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
        ) -> Bool {
            true
        }

        func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer,
            shouldReceive touch: UITouch
        ) -> Bool {
            var view = touch.view
            var isControl = false
            while let current = view {
                if current is UIControl {
                    isControl = true
                    break
                }
                view = current.superview
            }
            lastTouchOnControl = isControl
            return true
        }

        @objc func handleTap(_ gesture: UITapGestureRecognizer) {
            guard gesture.state == .ended else { return }
            if lastTouchOnControl {
                onControlInteraction()
            } else {
                onToggleOverlay()
            }
        }
    }
}
