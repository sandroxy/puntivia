import BaiduMapAPI_WalkNavi
import BaiduNavigationDriver
import BaiduNavigationPlanning
import Foundation
import PuntiviaLocation
import PuntiviaMap
import UIKit

/// One foreground Baidu engine. Close explicitly when the host abandons a selection or leaves the screen.
@MainActor public final class NavigationSession {
    public enum Mode { case walking, cycling }
    public enum Stage { case open, planning, choosing, calculating, planned, guiding, exitRequested, exited, failed, closed }
    public struct Event {
        public let stage: Stage
        public let providerCode: Int?
        public let failure: String?
        public let receivedAt: Date
    }

    // Baidu uses process-wide managers. Keep the lease until all callbacks have been detached.
    private static var owner: NavigationSession?
    public private(set) var stage = Stage.open
    public var speech: ((String, Bool) -> Void)?
    public var onLocationError: ((Int) -> Void)?
    private let mode: Mode
    private let runtime: PuntiviaLocation
    private let driver = PVNavigationDriver()
    private let engine: MapUtilities
    private var listener: ((Event) -> Void)?
    private var withdrawal: Subscription?, timer: Timer?
    private var choices = [BMKWalkCycleRouteResult]()

    public init(runtime: PuntiviaLocation, mode: Mode, controller: UIViewController,
                listener: @escaping (Event) -> Void) throws {
        try runtime.requireConsent()
        guard Self.owner == nil else { throw LocationProblem("navigationBusy", stage: "navigation") }
        self.runtime = runtime
        self.mode = mode
        self.listener = listener
        engine = try MapUtilities(runtime: runtime)
        guard driver.open(mode == .cycling, controller: controller, options: BMKWalkCycleNavigationOptions()) else {
            driver.close()
            engine.close()
            throw LocationProblem("engineInitFailed", stage: "navigation")
        }
        driver.result = { [weak self] code in self?.receive(.plan(code)) }
        driver.calculation = { [weak self] code in self?.receive(.calculation(code)) }
        driver.exitResult = { [weak self] code in
            guard let self, self.stage == .guiding || self.stage == .exitRequested else { return }
            self.emit(.exited, code)
            self.close()
        }
        driver.speech = { [weak self] text, prior in
            guard let self, self.stage == .guiding else { return }
            self.speech?(text, prior)
        }
        driver.locationError = { [weak self] code in self?.onLocationError?(code) }
        do {
            withdrawal = try runtime.onConsentWithdrawn { [weak self] in self?.close() }
        } catch {
            driver.close()
            engine.close()
            throw error
        }
        Self.owner = self
    }

    private func receive(_ response: RouteResponse) {
        let pending: RouteResponse.Pending?
        switch stage {
        case .planning: pending = .alternatives
        case .calculating: pending = choices.isEmpty ? .single : .selection
        default: pending = nil
        }
        switch response.decision(while: pending) {
        case .ignore: return
        case .readAlternatives:
            choices = driver.alternatives()
            guard !choices.isEmpty else { fail("missingRoutes"); return }
            disarm()
            emit(.choosing, 0)
        case .ready:
            disarm()
            emit(.planned, 0)
        case .planFailed(let code): fail("planFailed", code)
        case .calculationFailed(let code): fail("calculationFailed", code)
        }
    }

    private func emit(_ value: Stage, _ code: Int? = nil, failure: String? = nil) {
        stage = value
        listener?(Event(stage: value, providerCode: code, failure: failure, receivedAt: Date()))
    }

    private func fail(_ reason: String, _ code: Int? = nil) {
        emit(.failed, code, failure: reason)
        close()
    }

    private func require(_ expected: Stage) throws {
        try runtime.requireConsent()
        guard stage == expected else { throw LocationProblem("invalidState", stage: "navigation") }
    }

    private func disarm() {
        timer?.invalidate()
        timer = nil
    }

    private func begin(_ pending: Stage, timeoutMs: Int) throws {
        guard timeoutMs > 0 else { throw LocationProblem("invalidTimeout", stage: "navigation") }
        disarm()
        let deadline = Timer(timeInterval: Double(timeoutMs) / 1000, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, self.stage == pending else { return }
                self.fail("timeout")
            }
        }
        timer = deadline
        RunLoop.main.add(deadline, forMode: .common)
        emit(pending)
    }

    /// For multi-route requests, select a result from .choosing and wait for .planned before starting.
    public func plan(from start: GeoPoint, to end: GeoPoint, alternatives: Bool, timeoutMs: Int) throws {
        try require(.open)
        guard start.coordinateSystem == end.coordinateSystem else {
            throw LocationProblem("coordinateSystemMismatch", stage: "navigation")
        }
        try runtime.requireSupportedPoint(start)
        try runtime.requireSupportedPoint(end)
        guard timeoutMs > 0 else { throw LocationProblem("invalidTimeout", stage: "navigation") }
        driver.enableAlternatives(alternatives)
        let pending: Stage = alternatives ? .planning : .calculating
        try begin(pending, timeoutMs: timeoutMs)
        guard stage == pending else { return }
        let origin = CLLocationCoordinate2D(latitude: start.latitude, longitude: start.longitude)
        let destination = CLLocationCoordinate2D(latitude: end.latitude, longitude: end.longitude)
        switch mode {
        case .walking:
            let a = BMKWalkNaviRouteNodeInfo(), b = BMKWalkNaviRouteNodeInfo()
            a.location = origin
            b.location = destination
            let options = BMKWalkNaviLaunchParam()
            options.startNode = a
            options.endNode = b
            driver.planWalk(options)
        case .cycling:
            let a = BMKCycleNaviRouteNodeInfo(), b = BMKCycleNaviRouteNodeInfo()
            a.location = origin
            b.location = destination
            let options = BMKCycleNaviLaunchParam()
            options.startNode = a
            options.endNode = b
            driver.planRide(options)
        }
    }

    public func alternatives() throws -> [BMKWalkCycleRouteResult] {
        try require(.choosing)
        return choices
    }

    public func selectAlternative(_ index: Int, timeoutMs: Int) throws {
        try require(.choosing)
        guard choices.indices.contains(index) else { throw LocationProblem("invalidAlternative", stage: "navigation") }
        try begin(.calculating, timeoutMs: timeoutMs)
        if stage == .calculating { driver.selectAlternative(index) }
    }

    /// The native delegate is weak. Keep it alive for the desired guidance interval.
    public func setGuidance(_ delegate: BMKWalkCycleRouteGuidanceDelegate?) throws {
        try require(.planned)
        driver.setGuidance(delegate)
    }

    private func start(visible: () -> Bool, operation: () -> Bool) async throws {
        let accepted = try await GuidanceStart.run(validate: {
            try require(.planned)
            guard visible() else { throw LocationProblem("missingView", stage: "navigation") }
        }, checkAccess: {
            let access = await runtime.accessState()
            return access.servicesEnabled && access.permission != .none
        }, denied: {
            LocationProblem("permissionRequired", stage: "navigation")
        }, start: operation)
        guard stage == .planned else { throw LocationProblem("invalidState", stage: "navigation") }
        guard accepted else {
            fail("startDeclined")
            throw LocationProblem("startDeclined", stage: "navigation")
        }
        emit(.guiding)
    }

    public func start(in controller: UIViewController, push: Bool) async throws {
        try await start(visible: { controller.viewIfLoaded?.window != nil }) {
            driver.start(controller, push: push)
        }
    }

    public func startLight(in view: UIView) async throws {
        try await start(visible: { view.window != nil }) { driver.startLight(view) }
    }

    public func stop(timeoutMs: Int) throws {
        try require(.guiding)
        try begin(.exitRequested, timeoutMs: timeoutMs)
        if stage == .exitRequested { driver.exitGuidance() }
    }

    public func close() {
        guard stage != .closed else { return }
        disarm()
        withdrawal?.close()
        withdrawal = nil
        speech = nil
        onLocationError = nil
        choices = []
        driver.close()
        engine.close()
        Self.owner = nil
        emit(.closed)
        listener = nil
    }
}
