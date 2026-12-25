import XCTest
@testable import HuavodIOS

final class EpisodeDisplayTests: XCTestCase {
    func testDateWithParenthesizedTag() {
        let d = EpisodeDisplay(name: "20261022(第1期)")
        XCTAssertEqual(d.title, "2026-10-22")
        XCTAssertEqual(d.tag, "第1期")
        XCTAssertTrue(d.isDateBased)
    }

    func testDateWithVersionTag() {
        let d = EpisodeDisplay(name: "20261225(加更版)")
        XCTAssertEqual(d.title, "2026-12-25")
        XCTAssertEqual(d.tag, "加更版")
    }

    func testDateWithFullWidthBrackets() {
        let d = EpisodeDisplay(name: "20261023（抢鲜版）")
        XCTAssertEqual(d.title, "2026-10-23")
        XCTAssertEqual(d.tag, "抢鲜版")
    }

    func testDateWithoutTag() {
        let d = EpisodeDisplay(name: "20261022")
        XCTAssertEqual(d.title, "2026-10-22")
        XCTAssertNil(d.tag)
        XCTAssertTrue(d.isDateBased)
    }

    func testPlainEpisodeNameUnchanged() {
        let d = EpisodeDisplay(name: "第01集")
        XCTAssertEqual(d.title, "第01集")
        XCTAssertNil(d.tag)
        XCTAssertFalse(d.isDateBased)
    }

    func testShortDigitsAreNotTreatedAsDate() {
        let d = EpisodeDisplay(name: "12345")
        XCTAssertEqual(d.title, "12345")
        XCTAssertNil(d.tag)
        XCTAssertFalse(d.isDateBased)
    }

    func testTrimsWhitespace() {
        let d = EpisodeDisplay(name: "  20261022(第3期上)  ")
        XCTAssertEqual(d.title, "2026-10-22")
        XCTAssertEqual(d.tag, "第3期上")
    }
}
