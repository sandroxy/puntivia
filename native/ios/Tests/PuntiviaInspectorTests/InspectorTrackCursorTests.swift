import XCTest
import UIKit
@testable import PuntiviaInspector

final class InspectorTrackCursorTests: XCTestCase {
    private let path = [CGPoint(x: 0, y: 0), CGPoint(x: 100, y: 0), CGPoint(x: 100, y: -100),
                        CGPoint(x: 100, y: -100), CGPoint(x: 200, y: -100), CGPoint(x: 100, y: -100),
                        CGPoint(x: 300, y: 20), CGPoint(x: 300, y: 120)]

    private func track(gap: Bool = false) throws -> InspectorTrack {
        var reader = try InspectorTrack.Reader(capacity: path.count)
        for (i, point) in path.enumerated() {
            let fields = ["session": "a", "attempt": i < 6 || gap ? "1" : "2",
                          "sequence": String(i + 1 + (gap && i >= 6 ? 1 : 0)),
                          "coordinateSystem": "wgs84", "sampledAtMs": String(i * 1000),
                          "latitude": String(-Double(point.y) / 100000), "longitude": String(Double(point.x) / 100000)]
            try reader.accept(.init(id: "f\(i)", receivedAtMs: Int64(i * 1000), outcome: "fixAccepted",
                                    fields: fields, arguments: [:], actual: [:]))
        }
        return try reader.finish()
    }

    func testGapsFadeOnlyDuringPlaybackAndNeverAddTravel() throws {
        let data = try track(gap: true)
        XCTAssertEqual(data.cuts,[6])
        XCTAssertEqual(InspectorTrackCursor.visibility(data,index: 6,progress: 5000,rate: 0),1)
        XCTAssertEqual(InspectorTrackCursor.visibility(try track(),index: 6,progress: 5000,rate: 1),1)
        XCTAssertEqual(InspectorTrackCursor.visibility(data,index: 6,progress: 5000,rate: 1),0)
        let fading = InspectorTrackCursor.visibility(data,index: 4,progress: 4920,rate: 1)
        XCTAssertEqual(fading,0.48,accuracy: 0.01)
        XCTAssertEqual(fading,InspectorTrackCursor.visibility(data,index: 6,progress: 5080,rate: 1),accuracy: 0.001)
        XCTAssertEqual(InspectorTrackCursor.visibility(data,index: 6,progress: 5300,rate: 4),1)
        XCTAssertEqual(data.lastStop(at: 5000),6)
        XCTAssertEqual(data.playback?.durationMs,6000)
        XCTAssertEqual(try data.playback?.frame(at: 5000).sampledAtMs,6000)
    }

    @MainActor func testGapPatternFitsTheViewportAndAlwaysLeavesSpace() {
        let gaps = UIBezierPath(), size = CGSize(width: 200,height: 100)
        InspectorTrackMap.appendGap(gaps,from: .zero,to: CGPoint(x: 27,y: 0),size: size)
        XCTAssertTrue(gaps.isEmpty)
        InspectorTrackMap.appendGap(gaps,from: .zero,to: CGPoint(x: 28,y: 0),size: size)
        var strokes = 0
        gaps.cgPath.applyWithBlock { if $0.pointee.type == .addLineToPoint { strokes += 1 } }
        XCTAssertEqual(strokes,2)
        gaps.removeAllPoints()
        InspectorTrackMap.appendGap(gaps,from: CGPoint(x: -100000000,y: 10),to: CGPoint(x: 100000000,y: 10),size: size)
        XCTAssertTrue((-40...0).contains(gaps.bounds.minX) && (200...240).contains(gaps.bounds.maxX))
    }

    private var framing: InspectorTrackFraming {
        InspectorTrackFraming(area: CGRect(x: 0, y: 0, width: 390, height: 500), controlsBottom: 60,
                              follow: CGRect(x: 330, y: 392, width: 48, height: 48), landscape: false)
    }

    func testOverviewProtectsTheCursorAlongAnEdgeButNotAcrossAGap() throws {
        let stops = try track().stops
        // Both samples clear the button. Only a cursor between them would hit it.
        let crossing = [CGPoint(x: 270, y: 430), CGPoint(x: 355, y: 344)]
        XCTAssertEqual(framing.adjustment(crossing, stops: Array(stops.prefix(2))),
                       CGRect(x: 32, y: 86, width: 270, height: 358))
        XCTAssertNil(framing.adjustment(crossing, stops: Array(stops[5...6])))
        // An empty corner of the bounding box needs no additional inset.
        let clear = [CGPoint(x: 32, y: 444), CGPoint(x: 358, y: 86)]
        XCTAssertNil(framing.adjustment(clear, stops: Array(stops.prefix(2))))
    }

    func testOverviewKeepsTheLongAxisWhenTheCursorWouldOverlapFollow() throws {
        let stops = Array(try track().stops.prefix(2))
        XCTAssertEqual(framing.available, CGRect(x: 32, y: 86, width: 326, height: 358))
        let wide = [CGPoint(x: 32, y: 416), CGPoint(x: 354, y: 416)]
        let tall = [CGPoint(x: 354, y: 86), CGPoint(x: 354, y: 416)]
        XCTAssertEqual(framing.adjustment(wide, stops: stops), CGRect(x: 32, y: 86, width: 326, height: 278))
        XCTAssertEqual(framing.adjustment(tall, stops: stops), CGRect(x: 32, y: 86, width: 270, height: 358))
    }

    func testTurnsUseRecordedOrderAndStayWithinOneSection() throws {
        let data = try track()
        func pose(_ i: Int, _ time: Int64) -> InspectorTrackCursor.Pose {
            .resolve(data, projected: path, index: i, progressMs: time)
        }
        XCTAssertEqual(pose(0, 920).angle, .pi / 4, accuracy: 0.001)
        XCTAssertEqual(pose(1, 1920).reach, 0.5, accuracy: 0.001)
        XCTAssertEqual(pose(2, 2500).reach, 0)
        XCTAssertEqual(pose(3, 3080).reach, 0.5, accuracy: 0.001)
        XCTAssertEqual(pose(4, 4000).reach, 0)
        // The last sample and the next section's first sample share a playback time.
        XCTAssertEqual(pose(5, 5000).angle, -.pi / 2, accuracy: 0.001)
        XCTAssertEqual(abs(pose(6, 5000).angle), .pi, accuracy: 0.001)
        XCTAssertEqual(pose(0, 920).angle, .pi / 4, accuracy: 0.001)
        let small = path.map { CGPoint(x: $0.x / 100, y: $0.y / 100) }
        XCTAssertEqual(InspectorTrackCursor.Pose.resolve(data, projected: small, index: 0, progressMs: 500).reach, 0)
    }

    @MainActor func testCenterStaysRoundAtSamplesBetweenFixesAndDuringReversal() throws {
        let data = try track()
        let cursor = InspectorTrackCursor()
        let canvas = try XCTUnwrap(CGContext(data: nil, width: 200, height: 200, bitsPerComponent: 8,
                                             bytesPerRow: 800, space: CGColorSpaceCreateDeviceRGB(),
                                             bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
        canvas.scaleBy(x: 4, y: 4)
        for dark in [false, true] {
            let ink: UIColor = dark ? .white : .black
            let edge: UIColor = dark ? .black : .white
            for ms: Int64 in [0, 500, 920, 1000, 2500, 4000, 4500, 5000, 6000] {
                let pose = InspectorTrackCursor.Pose.resolve(data, projected: path, index: data.lastStop(at: ms),
                                                             progressMs: ms)
                canvas.clear(CGRect(x: 0, y: 0, width: 50, height: 50))
                cursor.draw(canvas, at: CGPoint(x: 25, y: 25), pose: pose, ink: ink, edge: edge, dark: dark)
                let bytes = try XCTUnwrap(canvas.data).assumingMemoryBound(to: UInt8.self)
                // Sample both sides of the diagonal boundary to catch a diamond or square.
                func red(_ offset: Int) -> UInt8 { bytes[offset * (canvas.bytesPerRow + 4)] }
                XCTAssertEqual(red(100), dark ? 255 : 0)
                XCTAssertEqual(red(112), dark ? 255 : 0)
                XCTAssertEqual(red(115), dark ? 0 : 255)
            }
        }
    }
}
