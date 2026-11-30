import BaiduMapAPI_Map
import BaiduMapDriver
import Foundation
import PuntiviaLocation

@MainActor public final class OfflineMaps: NSObject, BMKOfflineMapDelegate {
    public enum Action { case download, update, pause, remove }
    public struct Event: Sendable {
        public let type, state: Int32
        public let receivedAt: Date
    }
    private let engine = PVMapDriver()
    private var client: BMKOfflineMap?
    private var closure: Subscription?
    private var listener: ((Event) -> Void)?
    public init(runtime: PuntiviaLocation, listener: @escaping (Event) -> Void) throws {
        self.listener = listener
        super.init()
        try runtime.requireConsent()
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        try PuntiviaMap.preparePrivacy(runtime)
        guard engine.acquire(key, bd09: runtime.coordinateSystem == .bd09ll, authentication: { code in
            if code != 0 { runtime.recordMapFailure(LocationProblem("authenticationFailed", stage: "offlineMap", nativeCode: Int(code))) }
        }) else { throw LocationProblem("providerFailed", stage: "offlineMap") }
        let offline = BMKOfflineMap()
        offline.delegate = self
        client = offline
        closure = try runtime.onConsentWithdrawn { [weak self] in self?.close() }
    }
    private func active() throws -> BMKOfflineMap {
        guard let client else { throw LocationProblem("closed", stage: "offlineMap") }
        return client
    }
    public func cities(named name: String? = nil) throws -> [BMKOLSearchRecord] {
        let service = try active()
        if let name, !name.isEmpty { return service.searchCity(name) ?? [] }
        return service.getOfflineCityList() ?? []
    }
    public func installed() throws -> [BMKOLUpdateElement] { try active().getAllUpdateInfo() ?? [] }
    public func hotCities() throws -> [BMKOLSearchRecord] { try active().getHotCityList() ?? [] }
    public func cityState(_ cityID: Int32) throws -> BMKOLUpdateElement? { try active().getUpdateInfo(cityID) }
    public func apply(_ action: Action, cityID: Int32) throws -> Bool {
        let service = try active()
        switch action {
        case .download: return service.start(cityID)
        case .update: return service.update(cityID)
        case .pause: return service.pause(cityID)
        case .remove: return service.remove(cityID)
        }
    }
    nonisolated public func onGetOfflineMapState(_ type: Int32, withState state: Int32) {
        let event = Event(type: type, state: state, receivedAt: Date())
        DispatchQueue.main.async { [weak self] in self?.listener?(event) }
    }
    public func close() {
        listener = nil
        client?.delegate = nil
        client = nil
        closure?.close(); closure = nil
        engine.close()
    }
}
