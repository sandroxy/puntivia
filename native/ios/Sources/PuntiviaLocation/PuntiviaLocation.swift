import BaiduLocationDriver
import CoreLocation
import Foundation

@MainActor public final class PuntiviaLocation {
    public typealias Listener = (Result<LocationFix, LocationProblem>) -> Void
    private static var shared: PuntiviaLocation?
    public let coordinateSystem: CoordinateSystem
    public let allowsOverseas: Bool
    public private(set) var hasConsent = false
    public var diagnostics: ((_ stage: String, _ attempt: Int, _ elapsedMs: Int, _ nativeCode: Int?) -> Void)? {
        didSet { diagnosticsRevision += 1 }
    }
    private lazy var authorizationReader = CLLocationManager()
    private var diagnosticsRevision = 0
    private var journal = DiagnosticJournal()
    private var observers = [UUID: () -> Void]()
    private let observationStream = ProviderObservationStream()

    public var recentDiagnostics: [DiagnosticEvent] { journal.snapshot }

    /// Cancel to detach only this observer. Registration never starts a location request.
    public func observeDiagnostics(_ changed: @escaping () -> Void) -> Subscription {
        let id = UUID()
        observers[id] = changed
        return Subscription { [weak self] in self?.observers[id] = nil }
    }

    /// Observe every processed provider callback, including rejected samples, with its captured configuration.
    /// Delivery is asynchronous on the main actor. Registration never starts positioning or replays earlier data.
    /// Closing the subscription or withdrawing consent discards its queued deliveries. Storage remains host-owned.
    public func observeProviderObservations(_ observer: @escaping (ProviderObservation, ProviderConfiguration?) -> Void) -> Subscription {
        observationStream.observe(observer)
    }

    public func recordMapFailure(_ error: LocationProblem) {
        record(error.stage, attempt: 0, elapsed: 0, code: error.nativeCode, failure: true)
    }
    private var consentObservers = [UUID: (Bool) -> Void]()

    public func observeConsent(_ changed: @escaping (Bool) -> Void) -> Subscription {
        let id = UUID()
        consentObservers[id] = changed
        return Subscription { [weak self] in self?.consentObservers[id] = nil }
    }

    private var withdrawingConsent = false, regrantRequested = false
    private var withdrawals = [UUID: () -> Void]()
    private let requests = FixRequests()
    private let history = RequestHistory()
    public var requestHistory: [LocationRequestSnapshot] { history.snapshots() }
    /// Observe immutable request transitions on the main actor without starting positioning.
    /// Closing or withdrawing consent suppresses queued deliveries. Storage remains host-owned.
    public func observeRequests(_ observer: @escaping (LocationRequestSnapshot) -> Void) -> Subscription {
        history.observe(observer)
    }
    private(set) var driver: PVLocationDriver?
    public private(set) lazy var operations = LocationOperations(self)
    private var attempt = 0
    public var singleSettings = BaiduLocationSettings.initial
    public var watchSettings = BaiduLocationSettings.initial
    public private(set) var lastConfiguration: ProviderConfiguration?
    public var hasActiveRequests: Bool { requests.hasRequests }
    public private(set) var configurations: [ProviderConfiguration] = []
    public private(set) var callbacksInAttempt = 0, fixesInAttempt = 0
    public private(set) var lastCallback: ProviderObservation?
    public private(set) var lastAccepted: ProviderObservation?
    public var indoorAvailability: String { hasConsent ? PVLocationDriver.indoorAvailability() : "consentRequired" }
    public private(set) var indoorRequested = false
    private(set) var isSingle = false
    private var activeSettings = BaiduLocationSettings.initial
    private var singleRetry: DispatchWorkItem?
    private var forgetObservations: DispatchWorkItem?
    private var lastSampleTime: Date?
    private var bearing: Double?
    private var headingObservers = [UUID: (Double?) -> Void]()
    private var startedAt: TimeInterval = 0

    public static func configure(_ system: CoordinateSystem = .gcj02, allowsOverseas: Bool = false) throws -> PuntiviaLocation {
        guard system != .wgs84 else { throw LocationProblem("configurationConflict", stage: "configure") }
        if let shared {
            guard shared.coordinateSystem == system, shared.allowsOverseas == allowsOverseas else { throw LocationProblem("configurationConflict", stage: "configure") }
            return shared
        }
        let runtime = PuntiviaLocation(system, allowsOverseas: allowsOverseas)
        shared = runtime
        return runtime
    }

    private init(_ system: CoordinateSystem, allowsOverseas: Bool) {
        self.allowsOverseas = allowsOverseas
        coordinateSystem = system
        requests.becameEmpty = { [weak self] in self?.stopProvider() }
    }

    public var accessKey: String? {
        guard let key = Bundle.main.object(forInfoDictionaryKey: "PuntiviaBaiduAK") as? String,
              !key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return key
    }

    /// Close callbacks can change consent. Finish tearing down the old scope before applying their final choice.
    public func setConsent(_ granted: Bool) {
        if withdrawingConsent {
            regrantRequested = granted
            return
        }
        guard granted != hasConsent else { return }
        hasConsent = granted
        if granted {
            PVLocationDriver.setConsent(true)
        } else {
            withdrawingConsent = true
            regrantRequested = false
            withdrawConsent()
            withdrawingConsent = false
        }
        for id in consentObservers.keys {
            DispatchQueue.main.async { [weak self] in self?.consentObservers[id]?(granted) }
        }
        if !granted && regrantRequested { setConsent(true) }
    }

    private func withdrawConsent() {
        observationStream.invalidate()
        history.clear()
        Array(withdrawals.values).forEach { $0() }
        stopProvider()
        lastConfiguration = nil
        configurations.removeAll()
        callbacksInAttempt = 0; fixesInAttempt = 0
        lastCallback = nil
        lastAccepted = nil
        journal = DiagnosticJournal()
        headingObservers.removeAll()
        PVLocationDriver.setConsent(false)
        requests.failAll(LocationProblem("consentRequired", stage: "privacy"))
    }

    public func requireConsent() throws {
        guard hasConsent else { throw LocationProblem("consentRequired", stage: "privacy") }
    }

    public func onConsentWithdrawn(_ action: @escaping () -> Void) throws -> Subscription {
        try requireConsent()
        let id = UUID()
        withdrawals[id] = action
        return Subscription { [weak self] in self?.withdrawals[id] = nil }
    }

    public func requireSupportedPoint(_ point: GeoPoint) throws {
        try requireConsent()
        guard point.coordinateSystem == coordinateSystem || (allowsOverseas && point.coordinateSystem == .wgs84) else {
            throw LocationProblem("coordinateSystemMismatch", stage: "map")
        }
        guard try mapPoint(latitude: point.latitude, longitude: point.longitude).coordinateSystem == point.coordinateSystem
        else { throw LocationProblem("coordinateSystemMismatch", stage: "map") }
    }

    /// Baidu uses WGS-84 outside its domestic basemap coverage.
    public func mapPoint(latitude: Double, longitude: Double) throws -> GeoPoint {
        try requireConsent()
        let point = try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: coordinateSystem)
        if covered(point) { return point }
        guard allowsOverseas else { throw LocationProblem("coordinateSystemUnavailable", stage: "map") }
        return try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: .wgs84)
    }

    private func covered(_ point: GeoPoint) -> Bool {
        PVLocationDriver.covers(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude), bd09: coordinateSystem == .bd09ll)
    }

    public func accessState() async -> LocationAccess { await LocationAccess.snapshot(CLLocationManager()) }

    /// Delivers an initial snapshot and subsequent changes without acquiring a position.
    public func observeAccess(_ listener: @escaping (LocationAccess) -> Void) -> Subscription {
        let observer = AccessObserver(listener)
        return Subscription { observer.close() }
    }

    public func locate(timeoutMs: Int, listener: @escaping Listener) throws -> Subscription {
        try request(once: true, timeoutMs: timeoutMs, origin: .caller, listener: listener)
    }

    public func watch(firstFixTimeoutMs: Int, listener: @escaping Listener) throws -> Subscription {
        try request(once: false, timeoutMs: firstFixTimeoutMs, origin: .caller, listener: listener)
    }

    public func locate(timeoutMs: Int, origin: LocationRequestSnapshot.Origin, listener: @escaping Listener) throws -> Subscription {
        try request(once: true, timeoutMs: timeoutMs, origin: origin, listener: listener)
    }
    public func watch(firstFixTimeoutMs: Int, origin: LocationRequestSnapshot.Origin, listener: @escaping Listener) throws -> Subscription {
        try request(once: false, timeoutMs: firstFixTimeoutMs, origin: origin, listener: listener)
    }

    public enum Freshness { case stale, recovered }

    /// Silence is nonterminal. Cancelling this handle also cancels its independent silence timer.
    public func watch(firstFixTimeoutMs: Int, staleAfterMs: Int, freshness: @escaping (Freshness) -> Void,
                      listener: @escaping Listener) throws -> Subscription {
        try watch(firstFixTimeoutMs: firstFixTimeoutMs, staleAfterMs: staleAfterMs, origin: .caller, freshness: freshness, listener: listener)
    }
    public func watch(firstFixTimeoutMs: Int, staleAfterMs: Int, origin: LocationRequestSnapshot.Origin,
                      freshness: @escaping (Freshness) -> Void, listener: @escaping Listener) throws -> Subscription {
        guard staleAfterMs > 0 else { throw LocationProblem("invalidTimeout", stage: "configuration") }
        var deadline: Timer?
        var stale = false
        var closed = false
        let handle = try request(once: false, timeoutMs: firstFixTimeoutMs, origin: origin) { [weak self] result in
            deadline?.invalidate()
            deadline = nil
            var recovered = false
            if case .success = result {
                recovered = stale
                stale = false
                let timer = Timer(timeInterval: Double(staleAfterMs) / 1000, repeats: false) { _ in
                    MainActor.assumeIsolated {
                        guard !closed else { return }
                        stale = true
                        self?.trace("watchStale")
                        freshness(.stale)
                    }
                }
                deadline = timer
                RunLoop.main.add(timer, forMode: .common)
            } else { closed = true }
            if recovered { self?.trace("watchRecovered") }
            listener(result)
            if recovered && !closed { freshness(.recovered) }
        }
        let monitor = Subscription { closed = true; deadline?.invalidate(); deadline = nil; handle.close() }
        monitor.servingSubscription = handle
        return monitor
    }

    private func request(once: Bool, timeoutMs: Int, origin: LocationRequestSnapshot.Origin, listener: @escaping Listener) throws -> Subscription {
        guard timeoutMs > 0 else { throw LocationProblem("invalidTimeout", stage: "configuration") }
        try requireConsent()
        guard let key = accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        let settings = once ? singleSettings : watchSettings
        if driver == nil || (!once && isSingle) {
            let arguments = settings.arguments(single: once)
            if arguments["backgroundUpdates"] == "true",
               !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location") {
                throw LocationProblem("backgroundModeMissing", stage: "configuration")
            }
            if arguments["indoor"] == "true", indoorAvailability != "available" {
                throw LocationProblem(indoorAvailability, stage: "indoor")
            }
        }
        let id = history.open(single: once, timeoutMs: timeoutMs, origin: origin)
        let subscription = requests.add(once: once, timeoutMs: timeoutMs, callback: { [weak self] result in
            switch result {
            case .success: self?.history.delivered(id, sample: self?.lastAccepted)
            case .failure(let error): self?.history.finish(id, state: .failed, error: error)
            }
            listener(result)
        }, cancelled: { [weak self] in
            if self?.history.finish(id, state: .cancelled) == true { self?.trace("requestCancelled") }
        }) { [weak self] in self?.trace("firstFixTimeout") }
        subscription.locationRequestID = id
        if driver != nil {
            if once || !isSingle {
                if lastConfiguration?.attempt == attempt { subscription.configuration = lastConfiguration }
                history.bind(id, attempt: attempt, configuration: subscription.configuration)
                trace("joinedProvider")
                return subscription
            }
            let watermark = lastSampleTime
            stopProvider()
            lastSampleTime = watermark
        }
        isSingle = once
        lastConfiguration = nil
        callbacksInAttempt = 0; fixesInAttempt = 0; lastCallback = nil
        activeSettings = settings
        forgetObservations?.cancel()
        forgetObservations = nil
        let provider = PVLocationDriver()
        driver = provider
        attempt += 1
        history.bindAll(attempt: attempt, configuration: nil)
        let generation = attempt
        startedAt = ProcessInfo.processInfo.systemUptime
        trace("checkingPermission")
        // Apple may consult a system service here; keep the synchronous lookup off the UI thread.
        DispatchQueue.global(qos: .userInitiated).async {
            let enabled = CLLocationManager.locationServicesEnabled()
            DispatchQueue.main.async { [weak self] in
                guard let self, self.attempt == generation, let provider = self.driver else { return }
                guard enabled else { self.requests.failAll(LocationProblem("servicesDisabled", stage: "permission")); return }
                let status = CLLocationManager().authorizationStatus
                guard [.authorizedAlways, .authorizedWhenInUse].contains(status) else {
                    self.requests.failAll(LocationProblem("permissionDenied", stage: "permission")); return
                }
                self.authenticate(provider, key: key)
            }
        }
        return subscription
    }

    /// True bearing of the handset's natural top edge during an active location session. Nil means unavailable.
    public func observeDeviceHeading(_ changed: @escaping (Double?) -> Void) throws -> Subscription {
        try requireConsent()
        let id = UUID()
        headingObservers[id] = changed
        if headingObservers.count == 1 { connectHeading() }
        changed(bearing)
        return Subscription { [weak self] in
            guard let self else { return }
            self.headingObservers[id] = nil
            if self.headingObservers.isEmpty { self.driver?.observeHeading(nil); self.bearing = nil }
        }
    }
    private func publishHeading(_ value: Double?) {
        guard bearing != value else { return }
        bearing = value
        for id in Array(headingObservers.keys) { headingObservers[id]?(value) }
    }
    private func connectHeading() {
        guard !headingObservers.isEmpty else { return }
        driver?.observeHeading { [weak self] value in self?.publishHeading(value?.doubleValue) }
    }

    private func authenticate(_ provider: PVLocationDriver, key: String) {
        trace("authenticating")
        let generation = attempt
        provider.authenticate(key) { [weak self] status in
            MainActor.assumeIsolated {
                guard let self, self.attempt == generation, let active = self.driver else { return }
                self.trace("authenticationResult", status, failure: status != 0)
                guard status == 0 else {
                    self.requests.failAll(LocationProblem("authenticationFailed", stage: "locationAuthentication", nativeCode: status))
                    return
                }
                let started = active.start(self.coordinateSystem == .bd09ll, single: self.isSingle,
                                           options: self.activeSettings.arguments(single: self.isSingle)) { [weak self] sample, error, received, system, fields in
                    MainActor.assumeIsolated {
                        guard let self, self.attempt == generation, self.driver != nil else { return }
                        let floor = fields["floor"] as? String, building = fields["buildingID"] as? String
                        let name = fields["buildingName"] as? String
                        let indoor = [floor, building, name].contains { $0?.isEmpty == false }
                        var details = LocationDetails(source: system ? .system : .unknown, environment: indoor ? .indoor : .unknown, floor: floor)
                        details.supplement = LocationSupplement(fields)
                        details.buildingID = building; details.buildingName = name
                        details.address = fields["address"] as? String; details.locationDescription = fields["description"] as? String
                        details.nearbyPlaces = fields["places"] as? [String] ?? []
                        details.poiRegion = fields["poiRegion"] as? String
                        details.networkState = fields["network"] as? Int
                        self.receive(sample, error: error, received: received, details: details)
                    }
                }
                if started {
                    let configuration = ProviderConfiguration(providerVersion: PVLocationDriver.sdkVersion(), attempt: generation, single: self.isSingle,
                        usesVendorDefaults: self.activeSettings.usesVendorDefaults,
                        overrides: Set(BaiduLocationSettings.Option.allCases.filter(self.activeSettings.overrides)), coordinateSystem: self.coordinateSystem,
                        arguments: self.activeSettings.recordedArguments(single: self.isSingle),
                        values: active.effectiveSettings)
                    self.lastConfiguration = configuration
                    if self.configurations.count == 8 { self.configurations.removeFirst() }
                    self.configurations.append(configuration)
                    self.requests.assign(configuration)
                    self.history.bindAll(attempt: generation, configuration: configuration)
                    self.indoorRequested = active.effectiveSettings["indoor"] == "true"
                    if self.indoorRequested { self.trace("indoorRequested") }
                    self.connectHeading(); self.trace("providerStarted")
                } else { self.requests.failAll(LocationProblem("providerFailed", stage: "initialize")) }
            }
        }
    }

    private func receive(_ sample: CLLocation?, error: Error?, received: Date, details: LocationDetails) {
        let native = error as NSError?
        var captured = details
        if let sample {
            if sample.verticalAccuracy >= 0, sample.altitude.isFinite { captured.altitudeMeters = sample.altitude }
            if sample.speed >= 0, sample.speed.isFinite { captured.speedMetersPerSecond = sample.speed }
            if (0..<360).contains(sample.course) { captured.courseDegrees = sample.course }
        }
        func observed(_ outcome: String, point: GeoPoint? = nil) {
            let accuracy = sample?.horizontalAccuracy
            callbacksInAttempt += 1
            let observation = ProviderObservation(coordinate: point, attempt: attempt, sequence: callbacksInAttempt, receivedAt: received, sampledAt: sample?.timestamp,
                accuracyMeters: accuracy.flatMap { $0 >= 0 && $0.isFinite ? $0 : nil }, source: details.source,
                permission: LocationAccess.permission(of: authorizationReader), simulatedBySoftware: sample?.sourceInformation?.isSimulatedBySoftware,
                producedByAccessory: sample?.sourceInformation?.isProducedByAccessory,
                outcome: outcome, nativeCode: native?.code, floor: details.floor, buildingID: details.buildingID, buildingName: details.buildingName, details: captured, requestIDs: history.activeIDs(attempt: attempt))
            lastCallback = observation
            history.observed(observation)
            observationStream.publish(observation, configuration: lastConfiguration)
            if outcome == "fixAccepted" { fixesInAttempt += 1; lastAccepted = lastCallback }
            else if isSingle && ["providerUnavailable", "coordinateRejected", "sampleTimeRepeated", "sampleOutOfOrder"].contains(outcome) {
                let generation = attempt
                singleRetry?.cancel()
                let retry = DispatchWorkItem { [weak self] in
                    guard let self, self.attempt == generation, let driver = self.driver, self.hasConsent else { return }
                    self.trace("singleRetry")
                    if !driver.retrySingle() { self.requests.failAll(LocationProblem("providerFailed", stage: "singleRetry")) }
                }
                singleRetry = retry
                DispatchQueue.main.asyncAfter(deadline: .now() + 1.2, execute: retry)
            }
        }
        trace("providerCallback", native?.code)
        let extrasOnly = sample != nil && native.map(PVLocationDriver.isSupplementError) == true
        if let native, !extrasOnly {
            let code: String
            switch PVLocationDriver.disposition(native) {
            case .retry:
                observed("providerUnavailable")
                trace("providerUnavailable", native.code)
                requests.rejectSample(LocationProblem("providerFailed", stage: "location", nativeCode: native.code,
                                                      nativeDomain: native.domain), endsActiveWatch: false)
                return
            case .denied: code = "permissionDenied"
            case .authentication: code = "authenticationFailed"
            default: code = "providerFailed"
            }
            observed(code)
            trace(code, native.code, failure: true)
            requests.failAll(LocationProblem(code, stage: "location", nativeCode: native.code, nativeDomain: native.domain))
            return
        }
        // Core Location defines negative horizontal accuracy as an invalid coordinate.
        guard let sample, sample.horizontalAccuracy >= 0, sample.horizontalAccuracy.isFinite, let point = try? GeoPoint(latitude: sample.coordinate.latitude,
            longitude: sample.coordinate.longitude, coordinateSystem: coordinateSystem) else {
            observed("invalidFix")
            trace("invalidFix", failure: true)
            requests.failAll(LocationProblem("invalidFix", stage: "location")); return
        }
        guard let resolved = try? mapPoint(latitude: point.latitude, longitude: point.longitude) else {
            observed("coordinateRejected")
            trace("coordinateRejected")
            requests.rejectSample(LocationProblem("coordinateSystemUnavailable", stage: "location"), endsActiveWatch: true)
            return
        }
        if let previous = lastSampleTime, sample.timestamp <= previous {
            let reason = sample.timestamp == previous ? "sampleTimeRepeated" : "sampleOutOfOrder"
            observed(reason, point: resolved)
            trace(reason)
            return
        }
        lastSampleTime = sample.timestamp
        observed("fixAccepted", point: resolved)
        if extrasOnly { trace("supplementUnavailable", native?.code) }
        trace("fixAccepted")
        requests.deliver(LocationFix(coordinate: resolved, sampledAtMs: Int64(sample.timestamp.timeIntervalSince1970 * 1000),
            receivedAtMs: Int64(received.timeIntervalSince1970 * 1000),
            horizontalAccuracyMeters: sample.horizontalAccuracy, details: captured))
    }

    private func stopProvider() {
        guard let current = driver else { return }
        operations.providerStopped()
        driver = nil
        singleRetry?.cancel()
        singleRetry = nil
        current.stop()
        indoorRequested = false
        let forget = DispatchWorkItem { [weak self] in
            guard let self, self.driver == nil else { return }
            self.lastCallback = nil; self.lastAccepted = nil
            for observer in Array(self.observers.values) { observer() }
        }
        forgetObservations?.cancel()
        forgetObservations = forget
        DispatchQueue.main.asyncAfter(deadline: .now() + 300, execute: forget)
        lastSampleTime = nil
        publishHeading(nil)
        trace("providerStopped")
    }

    private func trace(_ stage: String, _ code: Int? = nil, failure: Bool = false) {
        let revision = diagnosticsRevision
        let generation = attempt
        let elapsed = Int((ProcessInfo.processInfo.systemUptime - startedAt) * 1000)
        record(stage, attempt: generation, elapsed: elapsed, code: code,
               failure: failure || ["providerUnavailable", "coordinateRejected", "firstFixTimeout"].contains(stage))
        guard diagnostics != nil else { return }
        DispatchQueue.main.async { [weak self] in
            guard let self, self.diagnosticsRevision == revision else { return }
            self.diagnostics?(stage, generation, elapsed, code)
        }
    }

    private func record(_ stage: String, attempt: Int, elapsed: Int, code: Int?, failure: Bool) {
        journal.record(DiagnosticEvent(stage: stage, attempt: attempt, elapsedMs: elapsed, recordedAt: Date(), nativeCode: code, failure: failure))
        for id in observers.keys {
            DispatchQueue.main.async { [weak self] in self?.observers[id]?() }
        }
    }
}
