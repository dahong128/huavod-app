import Foundation
import SwiftSoup

enum HtmlParser {
    static let baseURL = "https://huavod.com/"

    private static let vodIdRegex = try! NSRegularExpression(pattern: #"/voddetail/(\d+)\.html"#)
    private static let playHrefRegex = try! NSRegularExpression(pattern: #"/vodplay/(\d+)-(\d+)-(\d+)\.html"#)
    private static let pageRatioRegex = try! NSRegularExpression(pattern: #"(\d+)\s*/\s*(\d+)"#)
    private static let pageNumRegex = try! NSRegularExpression(pattern: #"/page/(\d+)/"#)
    private static let bgUrlRegex = try! NSRegularExpression(
        pattern: #"background-image\s*:\s*url\(\s*['"]?([^'")]+)['"]?\s*\)"#,
        options: [.caseInsensitive]
    )

    static func isCloudflareChallenge(code: Int, body: String) -> Bool {
        guard code == 403 || code == 503 else { return false }
        return body.contains("challenge-platform")
            || body.contains("cf-chl")
            || body.contains("Just a moment")
    }

    static func resolveUrl(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") {
            return trimmed
        }
        if trimmed.hasPrefix("//") {
            return "https:\(trimmed)"
        }
        if let base = URL(string: baseURL), let resolved = URL(string: trimmed, relativeTo: base)?.absoluteURL {
            return resolved.absoluteString
        }
        return trimmed
    }

    static func parseHome(html: String) throws -> [Section] {
        let doc = try SwiftSoup.parse(html, baseURL)
        var sections: [Section] = []

        // Top hero carousel slides
        var heroItems: [Vod] = []
        var heroSeen = Set<String>()
        for slide in try doc.select(".slide-time-bj") {
            guard let link = try slide.select("> a[href*=/voddetail/]").first() else { continue }
            guard let id = extractFirstGroup(vodIdRegex, in: try link.attr("href")) else { continue }
            guard heroSeen.insert(id).inserted else { continue }

            let h3Title = try slide.select("h3.slide-info-title").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines)
            let attrTitle = try link.attr("title").trimmingCharacters(in: .whitespacesAndNewlines)
            let title = (h3Title?.isEmpty == false ? h3Title : (attrTitle.isEmpty ? nil : attrTitle))
            guard let finalTitle = title else { continue }

            let bgStyle = try slide.select(".slide-time-img3").first()?.attr("style") ?? ""
            let poster = extractFirstGroup(bgUrlRegex, in: bgStyle).map { resolveUrl($0) }
            let remark = try slide.select(".slide-info-type span").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines)

            heroItems.append(Vod(
                id: id,
                title: finalTitle,
                poster: poster?.isEmpty == false ? poster : nil,
                remark: remark?.isEmpty == false ? remark : nil
            ))
        }
        if !heroItems.isEmpty {
            sections.append(Section(title: "热门推荐", items: heroItems, wide: true))
        }

        // Sections identified by h2.this-name
        for h2 in try doc.select("h2.this-name") {
            let title = try h2.text().trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty && title != "友情链接" else { continue }
            guard let container = try findSectionContainer(from: h2) else { continue }

            var order: [String] = []
            var titles: [String: String] = [:]
            var posters: [String: String] = [:]
            var remarks: [String: String] = [:]

            for a in try container.select("a[href*=/voddetail/]") {
                guard let id = extractFirstGroup(vodIdRegex, in: try a.attr("href")) else { continue }
                if titles[id] == nil && posters[id] == nil && remarks[id] == nil && !order.contains(id) {
                    order.append(id)
                }

                if titles[id] == nil {
                    let attrTitle = try a.attr("title").trimmingCharacters(in: .whitespacesAndNewlines)
                    let imgAlt = (try a.select("img").first()?.attr("alt") ?? "")
                        .replacingOccurrences(of: "封面图", with: "")
                        .replacingOccurrences(of: "海报图片", with: "")
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    let subTitle = (try a.select(".time-title, .pagination-title, .vod-title").first()?.text() ?? "")
                        .replacingOccurrences(of: "\u{00a0}", with: " ")
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    let ownText = try a.text().trimmingCharacters(in: .whitespacesAndNewlines)

                    if let found = [attrTitle, imgAlt, subTitle, ownText].first(where: { !$0.isEmpty }) {
                        titles[id] = found
                    }
                }

                if posters[id] == nil, let img = try a.select("img").first(), let url = try extractImgUrl(img) {
                    posters[id] = url
                }

                if remarks[id] == nil, let rem = try a.select(".public-list-prb, .vod-sub-text").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines), !rem.isEmpty {
                    remarks[id] = rem
                }
            }

            let items: [Vod] = order.compactMap { id in
                guard let t = titles[id], !t.isEmpty else { return nil }
                return Vod(id: id, title: t, poster: posters[id], remark: remarks[id])
            }
            if !items.isEmpty {
                sections.append(Section(title: title, items: items, wide: false))
            }
        }

        return sections
    }

    private static func findSectionContainer(from h2: Element) throws -> Element? {
        var current = h2
        var best: Element?
        while let parent = current.parent() {
            let count = try parent.select("h2.this-name").size()
            if count == 1 {
                best = parent
                current = parent
            } else {
                break
            }
        }
        return best
    }

    static func parseList(html: String) throws -> PagedList {
        let doc = try SwiftSoup.parse(html, baseURL)
        var seen = Set<String>()
        var items: [Vod] = []

        for box in try doc.select("div.public-list-box") {
            guard let link = try box.select("a.public-list-exp[href*=/voddetail/]").first() else { continue }
            guard let id = extractFirstGroup(vodIdRegex, in: try link.attr("href")) else { continue }
            guard seen.insert(id).inserted else { continue }

            let attrTitle = try link.attr("title").trimmingCharacters(in: .whitespacesAndNewlines)
            let timeTitle = try box.select(".time-title").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let imgAlt = (try link.select("img").first()?.attr("alt") ?? "")
                .replacingOccurrences(of: "封面图", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard let title = [attrTitle, timeTitle, imgAlt].first(where: { !$0.isEmpty }) else { continue }

            let poster = try box.select("img").first().flatMap { try extractImgUrl($0) }
            let remark = try box.select("span.public-list-prb").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines)

            items.append(Vod(
                id: id,
                title: title,
                poster: poster,
                remark: remark?.isEmpty == false ? remark : nil
            ))
        }

        return PagedList(items: items, totalPages: try extractTotalPages(doc: doc))
    }

    static func parseSearch(html: String) throws -> PagedList {
        let doc = try SwiftSoup.parse(html, baseURL)
        var seen = Set<String>()
        var items: [Vod] = []

        for box in try doc.select("div.search-box") {
            guard let link = try box.select("a.public-list-exp[href*=/voddetail/]").first()
                    ?? box.select("a[href*=/voddetail/]").first() else { continue }
            guard let id = extractFirstGroup(vodIdRegex, in: try link.attr("href")) else { continue }
            guard seen.insert(id).inserted else { continue }

            let thumbTitle = try box.select(".thumb-txt").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let attrTitle = try link.attr("title").trimmingCharacters(in: .whitespacesAndNewlines)
            let imgAlt = (try box.select("img").first()?.attr("alt") ?? "")
                .replacingOccurrences(of: "封面图", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard let title = [thumbTitle, attrTitle, imgAlt].first(where: { !$0.isEmpty }) else { continue }

            let poster = try box.select("img").first().flatMap { try extractImgUrl($0) }
            let remark = try box.select(".public-list-prb").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines)

            items.append(Vod(
                id: id,
                title: title,
                poster: poster,
                remark: remark?.isEmpty == false ? remark : nil
            ))
        }

        return PagedList(items: items, totalPages: try extractTotalPages(doc: doc))
    }

    static func parseDetail(html: String, id: String) throws -> VodDetail {
        let doc = try SwiftSoup.parse(html, baseURL)
        let title = try doc.select("h1.slide-info-title").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let poster = try doc.select(".detail-pic img").first().flatMap { try extractImgUrl($0) }
        let scoreRaw = try doc.select(".detail-score .fraction").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines)
        let score = (scoreRaw?.isEmpty == false) ? scoreRaw : nil

        let infoLines: [String] = try doc.select(".detail-info .slide-info").compactMap { el in
            let t = try el.text().replacingOccurrences(of: "\u{00a0}", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
            return t.isEmpty ? nil : t
        }
        let descRaw = try doc.select("#height_limit").first()?.text().trimmingCharacters(in: .whitespacesAndNewlines)
        let desc = (descRaw?.isEmpty == false) ? descRaw : nil

        let tabNames: [String] = try doc.select(".anthology-tab a.swiper-slide").map { el in
            try el.text().replacingOccurrences(of: "\u{00a0}", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let boxes = try doc.select(".anthology-list-box").array()

        var sources: [PlaySource] = []
        for (idx, box) in boxes.enumerated() {
            var episodes: [Episode] = []
            for a in try box.select("ul.anthology-list-play li a") {
                let href = try a.attr("href")
                let ns = href as NSString
                guard let m = playHrefRegex.firstMatch(in: href, range: NSRange(location: 0, length: ns.length)),
                      m.numberOfRanges >= 4 else { continue }
                let sidStr = ns.substring(with: m.range(at: 2))
                let nidStr = ns.substring(with: m.range(at: 3))
                guard let sid = Int(sidStr), let nid = Int(nidStr) else { continue }
                let rawName = try a.text().replacingOccurrences(of: "\u{00a0}", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
                episodes.append(Episode(name: rawName.isEmpty ? "第\(nid)集" : rawName, sid: sid, nid: nid))
            }
            if !episodes.isEmpty {
                let srcName = (idx < tabNames.count && !tabNames[idx].isEmpty) ? tabNames[idx] : "线路\(idx + 1)"
                sources.append(PlaySource(name: srcName, episodes: episodes))
            }
        }

        return VodDetail(
            id: id,
            title: title,
            poster: poster,
            score: score,
            infoLines: infoLines,
            desc: desc,
            sources: sources
        )
    }

    static func parsePlayerConfig(html: String) throws -> PlayerConfig {
        guard let markerRange = html.range(of: "let ConFig=") ?? html.range(of: "ConFig=") else {
            throw NSError(domain: "HuavodParser", code: 1, userInfo: [NSLocalizedDescriptionKey: "未找到播放器配置"])
        }
        guard let braceIdx = html[markerRange.lowerBound...].firstIndex(of: "{") else {
            throw NSError(domain: "HuavodParser", code: 2, userInfo: [NSLocalizedDescriptionKey: "播放器配置格式异常"])
        }
        guard let jsonStr = extractBalancedJSON(in: html, from: braceIdx),
              let data = jsonStr.data(using: .utf8),
              let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw NSError(domain: "HuavodParser", code: 3, userInfo: [NSLocalizedDescriptionKey: "播放器配置解析失败"])
        }

        let inlineRaw = (obj["url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let inlineUrl = inlineRaw.isEmpty ? nil : resolveUrl(inlineRaw)

        let mtRaw = (obj["mt"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let mt = mtRaw.isEmpty ? nil : mtRaw

        let adDurationMs: Int64
        if let n = obj["ad_duration_ms"] as? NSNumber {
            adDurationMs = max(0, n.int64Value)
        } else if let s = obj["ad_duration_ms"] as? String, let v = Int64(s) {
            adDurationMs = max(0, v)
        } else {
            adDurationMs = 0
        }

        var prerollUrl: String?
        if let cfg = obj["config"] as? [String: Any],
           let ads = cfg["ads"] as? [String: Any],
           let state = ads["state"] as? String,
           state == "1",
           let vod = ads["vod"] as? [String: Any],
           let timeStr = (vod["time"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
           (timeStr.hasPrefix("http://") || timeStr.hasPrefix("https://") || timeStr.hasPrefix("/")) {
            prerollUrl = resolveUrl(timeStr)
        }

        let name = ((obj["MesData"] as? [String: Any])?["name"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        return PlayerConfig(
            inlineUrl: inlineUrl,
            mt: mt,
            adDurationMs: adDurationMs,
            prerollUrl: prerollUrl,
            name: name
        )
    }

    private static func extractBalancedJSON(in text: String, from start: String.Index) -> String? {
        var depth = 0
        var inString = false
        var escaped = false
        var idx = start
        while idx < text.endIndex {
            let ch = text[idx]
            if inString {
                if escaped {
                    escaped = false
                } else if ch == "\\" {
                    escaped = true
                } else if ch == "\"" {
                    inString = false
                }
            } else {
                if ch == "\"" {
                    inString = true
                } else if ch == "{" {
                    depth += 1
                } else if ch == "}" {
                    depth -= 1
                    if depth == 0 {
                        return String(text[start...idx])
                    }
                }
            }
            idx = text.index(after: idx)
        }
        return nil
    }

    private static func extractTotalPages(doc: Document) throws -> Int {
        if let el = try doc.select(".page-small .rg10").first() {
            let text = try el.text().replacingOccurrences(of: "\u{00a0}", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
            if let totalStr = extractGroup(pageRatioRegex, group: 2, in: text),
               let total = Int(totalStr), total > 0 {
                return total
            }
        }
        var maxPage = 1
        for a in try doc.select("a[href*=/page/]") {
            let href = try a.attr("href")
            if let pStr = extractFirstGroup(pageNumRegex, in: href),
               let p = Int(pStr), p > maxPage {
                maxPage = p
            }
        }
        return maxPage
    }

    private static func extractImgUrl(_ img: Element) throws -> String? {
        let dataSrc = try img.attr("data-src").trimmingCharacters(in: .whitespacesAndNewlines)
        if !dataSrc.isEmpty && !dataSrc.lowercased().hasPrefix("data:") {
            return resolveUrl(dataSrc)
        }
        let src = try img.attr("src").trimmingCharacters(in: .whitespacesAndNewlines)
        if !src.isEmpty && !src.lowercased().hasPrefix("data:") {
            return resolveUrl(src)
        }
        return nil
    }

    private static func extractFirstGroup(_ regex: NSRegularExpression, in text: String) -> String? {
        extractGroup(regex, group: 1, in: text)
    }

    private static func extractGroup(_ regex: NSRegularExpression, group: Int, in text: String) -> String? {
        let ns = text as NSString
        guard let m = regex.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)),
              m.numberOfRanges > group else { return nil }
        let range = m.range(at: group)
        guard range.location != NSNotFound else { return nil }
        return ns.substring(with: range)
    }
}
