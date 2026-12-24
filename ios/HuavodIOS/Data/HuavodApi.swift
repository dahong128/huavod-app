import Foundation

enum HuavodError: LocalizedError {
    case message(String)

    var errorDescription: String? {
        switch self {
        case .message(let s): return s
        }
    }
}

final class HuavodApi {
    static let shared = HuavodApi()
    static let baseURL = "https://huavod.com"
    static let userAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

    private let session: URLSession

    private init() {
        let config = URLSessionConfiguration.default
        config.httpCookieStorage = HTTPCookieStorage.shared
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 25
        self.session = URLSession(configuration: config)
    }

    private func getText(_ urlString: String, referer: String? = nil) async throws -> String {
        guard let url = URL(string: urlString) else {
            throw HuavodError.message("无效地址")
        }
        var req = URLRequest(url: url)
        req.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
        req.setValue("zh-CN,zh;q=0.9", forHTTPHeaderField: "Accept-Language")
        if let referer = referer {
            req.setValue(referer, forHTTPHeaderField: "Referer")
        }
        let (data, resp) = try await session.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        let text = String(data: data, encoding: .utf8) ?? ""
        if HtmlParser.isCloudflareChallenge(code: code, body: text) {
            throw HuavodError.message("网站开启了人机验证，请稍后再试")
        }
        guard (200..<300).contains(code) else {
            throw HuavodError.message("HTTP \(code)")
        }
        return text
    }

    func home() async throws -> [Section] {
        let html = try await getText("\(Self.baseURL)/")
        return try HtmlParser.parseHome(html: html)
    }

    func category(typeId: Int, page: Int) async throws -> PagedList {
        let html = try await getText("\(Self.baseURL)/vodshow/\(typeId)/page/\(page).html")
        return try HtmlParser.parseList(html: html)
    }

    func search(wd: String, page: Int) async throws -> PagedList {
        let trimmed = wd.trimmingCharacters(in: .whitespacesAndNewlines)
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        let encoded = trimmed.addingPercentEncoding(withAllowedCharacters: allowed) ?? trimmed
        let html = try await getText("\(Self.baseURL)/vodsearch/page/\(page)/wd/\(encoded).html")
        return try HtmlParser.parseSearch(html: html)
    }

    func detail(id: String) async throws -> VodDetail {
        let html = try await getText("\(Self.baseURL)/voddetail/\(id).html")
        return try HtmlParser.parseDetail(html: html, id: id)
    }

    func playerConfig(id: String, sid: Int, nid: Int) async throws -> PlayerConfig {
        let ep = "\(id)-\(sid)-\(nid)"
        let html = try await getText(
            "\(Self.baseURL)/Player/ec?episode=\(ep)",
            referer: "\(Self.baseURL)/vodplay/\(ep).html"
        )
        return try HtmlParser.parsePlayerConfig(html: html)
    }

    func resolveUrl(mt: String, episode: String) async throws -> String {
        guard let url = URL(string: "\(Self.baseURL)/Player/resolveUrl") else {
            throw HuavodError.message("无效解析接口")
        }
        var lastError = "解析失败"
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        let encodedMt = mt.addingPercentEncoding(withAllowedCharacters: allowed) ?? mt

        for attempt in 0..<5 {
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
            req.setValue("zh-CN,zh;q=0.9", forHTTPHeaderField: "Accept-Language")
            req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            req.setValue(Self.baseURL, forHTTPHeaderField: "Origin")
            req.setValue("\(Self.baseURL)/Player/ec?episode=\(episode)", forHTTPHeaderField: "Referer")
            req.httpBody = "token=\(encodedMt)".data(using: .utf8)

            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            let text = String(data: data, encoding: .utf8) ?? ""
            if HtmlParser.isCloudflareChallenge(code: code, body: text) {
                throw HuavodError.message("网站开启了人机验证，请稍后再试")
            }
            guard (200..<300).contains(code) else {
                throw HuavodError.message("HTTP \(code)")
            }

            if let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] {
                let resCode = (obj["code"] as? NSNumber)?.intValue ?? 0
                if resCode == 1 {
                    if let d = obj["data"] as? [String: Any],
                       let u = (d["url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !u.isEmpty {
                        return HtmlParser.resolveUrl(u)
                    }
                    lastError = "未返回播放地址"
                } else {
                    let kind = obj["error_kind"] as? String ?? ""
                    let msg = obj["msg"] as? String ?? "解析失败"
                    if kind == "too_early" {
                        lastError = "解析尚未就绪"
                    } else {
                        throw HuavodError.message(msg)
                    }
                }
            }

            if attempt < 4 {
                try await Task.sleep(nanoseconds: 1_500_000_000)
            }
        }
        throw HuavodError.message(lastError)
    }
}
