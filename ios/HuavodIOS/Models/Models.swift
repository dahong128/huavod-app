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
