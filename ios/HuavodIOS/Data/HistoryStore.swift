import Foundation

@MainActor
final class HistoryStore: ObservableObject {
    @Published private(set) var items: [HistoryItem] = []

    private let defaults = UserDefaults.standard
    private let historyKey = "huavod_history_json"
    private let maxItems = 30

    init() {
        load()
    }

    private func load() {
        guard let data = defaults.data(forKey: historyKey),
              let decoded = try? JSONDecoder().decode([HistoryItem].self, from: data) else {
            items = []
            return
        }
        items = decoded.sorted { $0.ts > $1.ts }
    }

    func save(id: String, title: String, poster: String?, sid: Int, nid: Int, epName: String) {
        var updated = items.filter { $0.id != id }
        updated.insert(
            HistoryItem(
                id: id,
                title: title,
                poster: poster,
                sid: sid,
                nid: nid,
                epName: epName,
                ts: Date().timeIntervalSince1970
            ),
            at: 0
        )
        items = Array(updated.prefix(maxItems))
        if let data = try? JSONEncoder().encode(items) {
            defaults.set(data, forKey: historyKey)
        }
    }

    func get(id: String) -> HistoryItem? {
        items.first { $0.id == id }
    }

    private func posKey(id: String, sid: Int, nid: Int) -> String {
        "pos_\(id)_\(sid)_\(nid)"
    }

    func savePos(id: String, sid: Int, nid: Int, seconds: Double) {
        guard seconds.isFinite && seconds >= 0 else { return }
        defaults.set(seconds, forKey: posKey(id: id, sid: sid, nid: nid))
    }

    func getPos(id: String, sid: Int, nid: Int) -> Double {
        defaults.double(forKey: posKey(id: id, sid: sid, nid: nid))
    }
}
