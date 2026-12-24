import XCTest
@testable import HuavodIOS

final class HtmlParserTests: XCTestCase {
    private func loadFixture(_ name: String) throws -> String {
        let bundle = Bundle(for: HtmlParserTests.self)
        guard let url = bundle.url(forResource: name, withExtension: "html", subdirectory: "fixtures")
                ?? bundle.url(forResource: name, withExtension: "html") else {
            throw NSError(domain: "FixtureMissing", code: 1, userInfo: [NSLocalizedDescriptionKey: "Fixture not found: \(name).html"])
        }
        return try String(contentsOf: url, encoding: .utf8)
    }

    func testParseHome() throws {
        let sections = try HtmlParser.parseHome(html: loadFixture("home"))
        XCTAssertGreaterThanOrEqual(sections.count, 8, "Expected >= 8 sections, got \(sections.count)")
        XCTAssertTrue(sections.contains { $0.title == "最新电影" })
        let bigSections = sections.filter { $0.items.count >= 5 }
        XCTAssertGreaterThanOrEqual(bigSections.count, 5)
        for sec in bigSections {
            for item in sec.items {
                XCTAssertFalse(item.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
        let posterSections = bigSections.filter { !$0.title.hasSuffix("榜单") }
        XCTAssertGreaterThanOrEqual(posterSections.count, 5)
        for sec in posterSections {
            for item in sec.items {
                let poster = try XCTUnwrap(item.poster, "Null poster in \(sec.title) (\(item.id))")
                XCTAssertTrue(poster.hasPrefix("https://"), "Poster not https: \(poster)")
            }
        }
    }

    func testParseList() throws {
        let result = try HtmlParser.parseList(html: loadFixture("show"))
        XCTAssertEqual(result.items.count, 40)
        XCTAssertEqual(Set(result.items.map(\.id)).count, 40)
        XCTAssertGreaterThan(result.totalPages, 1)
    }

    func testParseSearch() throws {
        let result = try HtmlParser.parseSearch(html: loadFixture("search"))
        XCTAssertGreaterThanOrEqual(result.items.count, 5)
        XCTAssertTrue(result.items.contains { $0.id == "122" })
    }

    func testParseDetail() throws {
        let detail = try HtmlParser.parseDetail(html: loadFixture("detail"), id: "203689")
        XCTAssertEqual(detail.title, "现在就出发第四季")
        XCTAssertEqual(detail.sources.count, 2)
        XCTAssertEqual(detail.sources[0].name, "高性能")
        XCTAssertEqual(detail.sources[1].name, "投屏版")
        XCTAssertGreaterThan(detail.sources[0].episodes.count, 100)
        XCTAssertEqual(detail.sources[0].episodes[0].sid, 1)
        XCTAssertEqual(detail.sources[0].episodes[0].nid, 1)
    }

    func testParsePlayerConfig() throws {
        let cfg = try HtmlParser.parsePlayerConfig(html: loadFixture("ec_203689-1-1"))
        XCTAssertFalse((cfg.mt ?? "").isEmpty)
        XCTAssertGreaterThan(cfg.adDurationMs, 0)
        XCTAssertTrue(cfg.name.hasPrefix("现在就出发第四季"), "Unexpected name: \(cfg.name)")
    }
}
