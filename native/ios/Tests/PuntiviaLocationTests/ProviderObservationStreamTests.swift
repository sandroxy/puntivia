import XCTest
@testable import PuntiviaLocation

@MainActor final class ProviderObservationStreamTests: XCTestCase {
    private func sample(_ index: Int, _ outcome: String) -> ProviderObservation {
        ProviderObservation(coordinate: nil, attempt: 7, sequence: index, receivedAt: Date(), sampledAt: nil,
            accuracyMeters: nil, source: .unknown, permission: .precise, simulatedBySoftware: nil,
            producedByAccessory: nil, outcome: outcome, nativeCode: nil, floor: nil, buildingID: nil, buildingName: nil)
    }
    func testAdjacentCallbacksAreNotReplacedByTheLatestSnapshot() {
        var pending = [@MainActor () -> Void](), received = [String]()
        let stream = ProviderObservationStream { pending.append($0) }
        let handle = stream.observe { observation, _ in received.append("\(observation.sequence):\(observation.outcome)") }
        stream.publish(sample(1, "fixAccepted"), configuration: nil)
        stream.publish(sample(2, "sampleOutOfOrder"), configuration: nil)
        stream.publish(sample(3, "fixAccepted"), configuration: nil)
        XCTAssertTrue(received.isEmpty)
        pending.forEach { $0() }
        XCTAssertEqual(received, ["1:fixAccepted", "2:sampleOutOfOrder", "3:fixAccepted"])
        handle.close()
    }
    func testCancellationAndWithdrawalSuppressQueuedDeliveries() {
        var pending = [@MainActor () -> Void](), received = [Int]()
        let stream = ProviderObservationStream { pending.append($0) }
        let cancelled = stream.observe { _, _ in XCTFail("Cancelled observer") }
        let retained = stream.observe { observation, _ in received.append(observation.sequence) }
        stream.publish(sample(1, "fixAccepted"), configuration: nil)
        cancelled.close(); stream.invalidate()
        stream.publish(sample(2, "fixAccepted"), configuration: nil)
        pending.forEach { $0() }
        XCTAssertEqual(received, [2]); retained.close()
    }
    func testConfigurationIsCapturedWithTheCallbackAndRegistrationIsPassive() {
        var pending = [@MainActor () -> Void](), profiles = [Bool]()
        let stream = ProviderObservationStream { pending.append($0) }
        let handle = stream.observe { _, configuration in profiles.append(configuration!.single) }
        XCTAssertTrue(pending.isEmpty)
        let single = ProviderConfiguration(providerVersion: "fixture", attempt: 1, single: true,
            usesVendorDefaults: false, overrides: [], coordinateSystem: .gcj02, arguments: [:], values: [:])
        let watch = ProviderConfiguration(providerVersion: "fixture", attempt: 2, single: false,
            usesVendorDefaults: false, overrides: [], coordinateSystem: .gcj02, arguments: [:], values: [:])
        stream.publish(sample(1, "fixAccepted"), configuration: single)
        stream.publish(sample(2, "fixAccepted"), configuration: watch)
        pending.forEach { $0() }
        XCTAssertEqual(profiles, [true, false]); handle.close()
    }
}
