import CoreLocation
import UIKit

public struct LocationAccess: Equatable, Sendable {
    public enum Permission: Sendable { case none, approximate, precise }
    public let servicesEnabled: Bool
    public let permission: Permission

    @MainActor static func snapshot(_ manager: CLLocationManager) async -> Self {
        let enabled = await Task.detached { CLLocationManager.locationServicesEnabled() }.value
        return Self(servicesEnabled: enabled, permission: permission(of: manager))
    }
    @MainActor static func permission(of manager: CLLocationManager) -> Permission {
        guard [.authorizedAlways, .authorizedWhenInUse].contains(manager.authorizationStatus) else { return .none }
        return manager.accuracyAuthorization == .fullAccuracy ? .precise : .approximate
    }
}

/// Authorization callbacks and foreground transitions are observable without starting Core Location.
@MainActor final class AccessObserver: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var report: ((LocationAccess) -> Void)?
    private var last: LocationAccess?
    private var pending: Task<Void, Never>?
    private var foreground: NSObjectProtocol?

    init(_ report: @escaping (LocationAccess) -> Void) {
        self.report = report
        super.init()
        manager.delegate = self
        foreground = NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification,
            object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.refresh() } }
        refresh()
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        Task { @MainActor [weak self] in self?.refresh() }
    }

    private func refresh() {
        guard report != nil else { return }
        pending?.cancel()
        pending = Task { [weak self] in
            guard let self else { return }
            let next = await LocationAccess.snapshot(manager)
            guard !Task.isCancelled, next != last else { return }
            last = next
            report?(next)
        }
    }

    func close() {
        report = nil
        pending?.cancel()
        manager.delegate = nil
        if let foreground { NotificationCenter.default.removeObserver(foreground) }
        foreground = nil
    }
    deinit { if let foreground { NotificationCenter.default.removeObserver(foreground) } }
}
