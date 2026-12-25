import Foundation

struct Vod: Codable, Hashable, Identifiable {
    let id: String
    let title: String
    let poster: String?
    let remark: String?
}

struct Section: Codable, Hashable, Identifiable {
    var id: String { title }
    let title: String
    let items: [Vod]
    var wide: Bool = false
}

struct Episode: Codable, Hashable, Identifiable {
    var id: String { "\(sid)-\(nid)" }
    let name: String
    let sid: Int
    let nid: Int
}

/// 选集名称的展示拆分：综艺等节目名称常为 `20261022(第1期)` 这种「日期前缀 + 版本/期数」格式，
/// 在等宽网格里整串单行显示会被截断成只剩日期，因此拆成日期主标题 + 版本/期数副标题两行展示。
struct EpisodeDisplay: Equatable {
    let title: String
    let tag: String?
    let isDateBased: Bool

    init(name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let chars = Array(trimmed)
        if chars.count >= 8, chars[0..<8].allSatisfy({ $0.isASCII && $0.isNumber }) {
            let s = String(chars[0..<8])
            let year = s.prefix(4)
            let month = s.dropFirst(4).prefix(2)
            let day = s.suffix(2)
            let rest = String(chars[8...])
            let tag = Self.stripBrackets(rest)
            self.title = "\(year)-\(month)-\(day)"
            self.tag = tag.isEmpty ? nil : tag
            self.isDateBased = true
        } else {
            self.title = trimmed
            self.tag = nil
            self.isDateBased = false
        }
    }

    private static func stripBrackets(_ raw: String) -> String {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let pairs: [(Character, Character)] = [("(", ")"), ("（", "）"), ("[", "]"), ("【", "】")]
        for (left, right) in pairs where text.count >= 2 && text.first == left && text.last == right {
            text = String(text.dropFirst().dropLast()).trimmingCharacters(in: .whitespacesAndNewlines)
            break
        }
        return text
    }
}

struct PlaySource: Codable, Hashable, Identifiable {
    var id: String { name }
    let name: String
    let episodes: [Episode]
}

struct VodDetail: Codable, Hashable, Identifiable {
    let id: String
    let title: String
    let poster: String?
    let score: String?
    let infoLines: [String]
    let desc: String?
    let sources: [PlaySource]
}

struct PagedList: Codable, Hashable {
    let items: [Vod]
    let totalPages: Int
}

struct PlayerConfig: Codable, Hashable {
    let inlineUrl: String?
    let mt: String?
    let adDurationMs: Int64
    let prerollUrl: String?
    let name: String
}

struct HistoryItem: Codable, Hashable, Identifiable {
    let id: String
    let title: String
    let poster: String?
    let sid: Int
    let nid: Int
    let epName: String
    let ts: TimeInterval
}
