import BaiduMapAPI_Map
import PuntiviaLocation
import PuntiviaMap
import SwiftUI

/// One offline client survives page navigation; only native package state proves availability.
@MainActor final class InspectorOfflineMaps: ObservableObject {
    struct City: Identifiable {
        let id: Int32, name: String, bytes: Int64
        let children: [City]
        init(_ value: BMKOLSearchRecord) {
            id = value.cityID; name = value.cityName ?? ""; bytes = value.size
            children = (value.childCities as? [BMKOLSearchRecord] ?? []).map(City.init)
        }
        init(_ value: BMKOLUpdateElement) { id = value.cityID; name = value.cityName ?? ""; bytes = 0; children = [] }
    }
    struct Package: Identifiable {
        let city: City
        let status: Int32, progress: Int32
        let bytes: Int64, updateBytes: Int64?
        let update: Bool
        var id: Int32 { city.id }
        var statusKey: String {
            switch status {
            case 1: return "offline_downloading"
            case 2: return "offline_waiting"
            case 3: return "offline_paused"
            case 4: return update ? "offline_update_available" : "offline_available"
            case 5: return "offline_validation_failed"
            case 6: return "offline_network_failed"
            case 7: return "offline_storage_failed"
            case 8: return "offline_wifi_failed"
            case 9: return "offline_format_failed"
            case 10: return "offline_importing"
            default: return "offline_unknown"
            }
        }
        var primary: OfflineMaps.Action? {
            switch status { case 1, 2: return .pause; case 3, 5...9: return .download; case 4: return update ? .update : nil; default: return nil }
        }
        var actionKey: String {
            switch status { case 1, 2: return "pause_package"; case 3: return "offline_resume"; case 4: return "update_package"; default: return "offline_retry" }
        }
    }
    unowned let owner: PuntiviaInspectorController
    @Published private(set) var catalog = [City]()
    @Published private(set) var popular = [City]()
    @Published private(set) var results = [City]()
    @Published private(set) var packages = [Package]()
    @Published private(set) var error: String?
    @Published var query = ""
    private var client: OfflineMaps?
    private var searchWork: DispatchWorkItem?, refreshWork: DispatchWorkItem?
    private var known = [Int32: City]()
    init(owner: PuntiviaInspectorController) { self.owner = owner }
    func open() {
        guard owner.runtime.hasConsent else { return }
        perform {
            if client == nil {
                client = try OfflineMaps(runtime: owner.runtime) { [weak self] _ in self?.scheduleRefresh() }
            }
            catalog = try client!.cities().map(City.init)
                popular = try client!.hotCities().map(City.init)
                @MainActor func remember(_ cities: [City]) { for city in cities { known[city.id] = city; remember(city.children) } }
                remember(catalog); remember(popular)
            try refresh(); search()
        }
    }
    private func scheduleRefresh() {
        guard refreshWork == nil else { return }
        let work = DispatchWorkItem { [weak self] in
            guard let self else { return }; self.refreshWork = nil; self.perform { try self.refresh() }
        }
        refreshWork = work; DispatchQueue.main.asyncAfter(deadline: .now() + 0.2, execute: work)
    }
    private func refresh() throws {
        guard let client else { return }
        packages = try client.installed().map { value in
            Package(city: known[value.cityID] ?? City(value), status: value.status, progress: value.ratio,
                bytes: value.size, updateBytes: value.update ? value.serversize : nil, update: value.update)
        }.sorted { $0.id < $1.id }
    }
    func search() {
        searchWork?.cancel()
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { results = []; return }
        let work = DispatchWorkItem { [weak self] in
            guard let self else { return }
            self.perform { self.results = try self.client?.cities(named: text).map(City.init) ?? [] }
        }
        searchWork = work; DispatchQueue.main.asyncAfter(deadline: .now() + 0.25, execute: work)
    }
    @discardableResult func apply(_ action: OfflineMaps.Action, city: City) -> Bool {
        guard let client else { error = owner.copy("offline_unavailable"); return false }
        do {
            guard try client.apply(action, cityID: city.id) else { error = owner.copy("offline_rejected"); return false }
            try refresh(); error = nil; scheduleRefresh(); return true
        } catch let problem as LocationProblem { error = owner.copy.problem(problem) }
        catch { self.error = error.localizedDescription }
        return false
    }
    private func perform(_ work: () throws -> Void) {
        do { try work(); error = nil }
        catch let problem as LocationProblem { error = owner.copy.problem(problem) }
        catch { self.error = error.localizedDescription }
    }
    func close() {
        searchWork?.cancel(); refreshWork?.cancel(); refreshWork = nil
        client?.close(); client = nil; catalog = []; popular = []; results = []; packages = []; known = [:]
    }
}
