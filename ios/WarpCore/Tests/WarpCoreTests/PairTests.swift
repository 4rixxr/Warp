import XCTest
@testable import WarpCore

final class PairTests: XCTestCase {
    private let link = "warp://pair?v=1&c=AEBA-GBAF-A2DS-SCJL&p=47800&h=192.168.1.5,10.0.0.2"

    func testRoundTrip() {
        XCTAssertEqual(makeLink(hosts: ["192.168.1.5", "8.8.8.8", "10.0.0.2"], port: 47800, secret: Data([1, 2, 3, 4, 5, 6, 7, 8, 9, 10])), link)
        XCTAssertEqual(parseLink(link), PairTarget(address: "192.168.1.5:47800,10.0.0.2:47800", code: "AEBA-GBAF-A2DS-SCJL"))
    }
    func testRejectsBadLinks() {
        for bad in ["https://x", link.replacingOccurrences(of: "v=1", with: "v=2"), link.replacingOccurrences(of: "10.0.0.2", with: "8.8.8.8"),
                    link.replacingOccurrences(of: "47800", with: "99999"), link + "&h=10.0.0.3", "warp://pair?v=1"] {
            XCTAssertNil(parseLink(bad), bad)
        }
        XCTAssertFalse(isLocalAddress("172.32.0.1"))
    }
}
