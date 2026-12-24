import AVFoundation
import SwiftUI

@main
struct HuavodIOSApp: App {
    @StateObject private var history = HistoryStore()

    init() {
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
            try AVAudioSession.sharedInstance().setActive(true)
        } catch {
            // Audio session failure is non-fatal at launch
        }
    }

    var body: some Scene {
        WindowGroup {
            MainTabView()
                .environmentObject(history)
                .preferredColorScheme(.dark)
        }
    }
}
