import BaiduLocationDriver
import BMKLocationKit
import CoreLocation
import Foundation

/// Independent native acquisition. Every SDK outcome is delivered, including an outcome with both data and an error.
/// Retain the session until completion or close. Samples never replace the shared runtime's current fix.
@MainActor public final class BaiduLocationSession {
    public enum Output: String, Sendable { case gcj02, bd09ll, bd09mc, wgs84 }

    public struct Sample {
        /// Original SDK data. With a domestic BD09MC request, longitude/latitude contain easting/northing in metres.
        public let location: BMKLocation?
        public let error: NSError?
        public let receivedAt: Date
        public let networkState: Int?
        /// The manager's coordinate setting. Overseas results still follow the SDK's WGS-84 rule.
        public let coordinateType: Int
        public let accuracyAuthorization: Int
    }

    private let driver = PVLocationDriver()
    private var withdrawal: Subscription?
    private var deadline: DispatchWorkItem?
    private var listener: ((Result<Sample, LocationProblem>) -> Void)?
    public private(set) var effectiveSettings: [String: String] = [:]

    fileprivate init(runtime: PuntiviaLocation, output: Output, single: Bool, settings: BaiduLocationSettings,
                     timeoutMs: Int, listener: @escaping (Result<Sample, LocationProblem>) -> Void) throws {
        try runtime.requireConsent()
        guard timeoutMs > 0 else { throw LocationProblem("invalidTimeout", stage: "providerSession") }
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        let options = settings.arguments(single: single)
        if options["backgroundUpdates"] == "true",
           !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location") {
            throw LocationProblem("backgroundModeMissing", stage: "configuration")
        }
        if options["indoor"] == "true", runtime.indoorAvailability != "available" {
            throw LocationProblem(runtime.indoorAvailability, stage: "indoor")
        }
        self.listener = listener
        withdrawal = try runtime.onConsentWithdrawn { [weak self] in
            self?.fail(LocationProblem("consentRequired", stage: "privacy"))
        }
        let deadline = DispatchWorkItem { [weak self] in self?.fail(LocationProblem("timeout", stage: "providerSession")) }
        self.deadline = deadline
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(timeoutMs), execute: deadline)
        Task { [weak self, weak runtime] in
            guard let runtime else { return }
            let access = await runtime.accessState()
            guard let self, self.listener != nil else { return }
            guard access.servicesEnabled else { self.fail(LocationProblem("servicesDisabled", stage: "permission")); return }
            guard access.permission != .none else { self.fail(LocationProblem("permissionDenied", stage: "permission")); return }
            self.driver.authenticate(key) { [weak self] code in
                DispatchQueue.main.async {
                    guard let self, self.listener != nil else { return }
                    guard code == 0 else { self.fail(LocationProblem("authenticationFailed", stage: "providerSession", nativeCode: code)); return }
                    let started = self.driver.start(coordinateType: output.rawValue, single: single, options: options) {
                        [weak self] _, error, received, _, fields in
                        guard let self, let callback = self.listener else { return }
                        self.deadline?.cancel()
                        self.deadline = nil
                        guard let type = fields["coordinateType"] as? Int,
                              let accuracy = fields["providerAccuracyAuthorization"] as? Int else {
                            self.fail(LocationProblem("missingProviderState", stage: "providerSession"))
                            return
                        }
                        let sample = Sample(location: fields["nativeLocation"] as? BMKLocation, error: error as NSError?,
                                            receivedAt: received, networkState: fields["network"] as? Int,
                                            coordinateType: type, accuracyAuthorization: accuracy)
                        if single { self.close() }
                        callback(.success(sample))
                    }
                    self.effectiveSettings = self.driver.effectiveSettings
                    if !started { self.fail(LocationProblem("providerFailed", stage: "providerSession")) }
                }
            }
        }
    }

    private func fail(_ problem: LocationProblem) {
        guard let callback = listener else { return }
        close()
        callback(.failure(problem))
    }

    public func close() {
        listener = nil
        deadline?.cancel()
        deadline = nil
        withdrawal?.close()
        withdrawal = nil
        driver.stop()
    }
}

extension PuntiviaLocation {
    /// Starts a separate SDK manager, even while shared location subscriptions are active.
    public func openProviderSession(output: BaiduLocationSession.Output, single: Bool,
                                    settings: BaiduLocationSettings, firstOutcomeTimeoutMs: Int,
                                    listener: @escaping (Result<BaiduLocationSession.Sample, LocationProblem>) -> Void) throws -> BaiduLocationSession {
        try BaiduLocationSession(runtime: self, output: output, single: single, settings: settings,
                                 timeoutMs: firstOutcomeTimeoutMs, listener: listener)
    }
}
