import BaiduMapAPI_Search
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor private final class GuideQuery: ObservableObject {
    private var service: PuntiviaSearch?
    private var ticket: Subscription?
    private var generation = 0
    @Published var receipt = ""
    @Published var operation = ""
    @Published var providerCode: Int?
    @Published var loading = false
    @Published var failed = false
    func edited() {
        close(); receipt = ""; operation = ""; providerCode = nil; failed = false
    }
    func close() {
        generation += 1
        if loading { receipt = "query_cancelled" }; loading = false
        ticket?.close()
        service?.close()
        ticket = nil
        service = nil
    }
    func run(_ preset: String, city: String, term: String, place: InspectorPlace?, screen: InspectorToolsScreen) {
        let t = screen.t
        let runtime = screen.owner.runtime
        guard runtime.hasConsent else {
            screen.owner.accessAction()
            return
        }
        do {
            if service == nil { service = try PuntiviaSearch(runtime: runtime) }
            guard let service else { return }
            func coordinateInput() throws -> GeoPoint {
                guard let place = try screen.owner.resolvedPlace("guide." + preset, fallback: place) else { throw LocationProblem("missingPoint", stage: "query") }
                return try place.mapPoint(runtime)
            }
            func native(_ point: GeoPoint) -> CLLocationCoordinate2D {
                .init(latitude: point.latitude, longitude: point.longitude)
            }
            func submit<T>(_ query: MapQuery<T>, describe: @escaping (T) -> String?) throws {
                ticket?.close()
                generation += 1; let current = generation
                operation = query.operation; providerCode = nil; loading = true; failed = false; receipt = t("query_loading")
                ticket = try service.submit(query, timeoutMs: 30000) { [weak self] result in
                    guard let self, current == self.generation else { return }
                    self.loading = false
                    switch result {
                    case .success(let response):
                        self.providerCode = response.providerCode
                        self.receipt = response.value.flatMap(describe) ?? t("field_absent")
                    case .failure(let error): self.failed = true; self.receipt = t.problem(error)
                    }
                }
            }
            func count<T>(_ values: [T]?) -> String? {
                values.map { t("native_result_count") + " · " + String($0.count) }
            }
            switch preset {
            case "aoi":
                let point = try coordinateInput()
                let bd = try CoordinateTransforms.convert(point, to: .bd09ll, region: runtime.operations.covers(point) ? .domestic : .overseas)
                let options = BMKAOISearchOption(); options.locations = InspectorCoordinateText.format(bd)
                try submit(MapQueries.areaOfInterest(options)) { count($0.aoiInfoList) }
            case "building":
                let opt = BMKBuildingSearchOption()
                opt.location = try native(coordinateInput())
                try submit(MapQueries.building(opt)) { count($0.buildingList) }
            case "pickup":
                let opt = BMKRecommendStopSearchOption()
                opt.location = try native(coordinateInput())
                try submit(MapQueries.pickupPoints(opt)) { count($0.recommendStopInfoList) }
            case "weather":
                let opt = BMKWeatherSearchOption()
                opt.districtID = term
                try submit(MapQueries.weather(opt)) { result in
                    return count(result.forecasts)
                }
            case "bus":
                let opt = BMKBusLineSearchOption()
                opt.city = city
                opt.busLineUid = term
                try submit(MapQueries.busLine(opt)) { $0.busLineName }
            case "district":
                let opt = BMKDistrictSearchOption()
                opt.city = city
                opt.district = term
                try submit(MapQueries.district(opt)) { $0.name }
            default: break
            }
        } catch let error as LocationProblem { loading = false; failed = true; receipt = t.problem(error) } catch {
            loading = false; failed = true
            receipt = error.localizedDescription
        }
    }
}

@MainActor struct InspectorGuideSearchPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let preset: String
    @StateObject private var query = GuideQuery()
    @State private var term = ""
    @State private var city = ""
    @State private var place: InspectorPlace?
    private var needsPoint: Bool { ["aoi", "building", "pickup"].contains(preset) }
    private var needsCity: Bool { ["bus", "district"].contains(preset) }
    private var t: InspectorText { screen.t }
    private func field(_ name: String, _ binding: Binding<String>) -> some View {
        InspectorInputField(t: t, title: t(name),
            placeholder: name == "coord_input" ? t("input_coordinate") : String(format: t("input_enter"), t(name)),
            id: "guide." + name, text: binding, kind: name == "coord_input" ? .coordinate : .text,
            next: needsCity && name == "search_region")
    }
    var body: some View {
        UI.section(t("guide_input"))
        VStack(spacing: 14) {
            if needsCity { field("search_region", $city) }
            if needsPoint {
                InspectorPlaceRow(screen: screen, title: t("sample_point"), id: "guide." + preset, place: place) {
                    place = $0; query.edited()
                }
            } else {
                field(preset == "bus" ? "line_uid" : preset == "weather" ? "district_code" : "search_term", $term)
            }
        }
        Button {
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            query.run(preset, city: city, term: term, place: place, screen: screen)
        } label: {
            UI.primary(t(query.loading ? "query_loading" : "submit_query"))
        }.disabled(query.loading || (needsPoint ? place == nil : term.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || (needsCity && city.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)))
            .accessibilityIdentifier("puntivia.guide.query").padding(.top, 16)
        if !query.receipt.isEmpty {
            UI.section(t("query_result"))
            UI.row(query.receipt == "query_cancelled" ? t("query_cancelled") : query.receipt)
                .toolPanel().accessibilityIdentifier("puntivia.guide.receipt")
        }
        if query.failed && !query.operation.isEmpty {
            UI.section(t("history_technical"))
            UI.row(t("query_operation"), hint: query.operation).toolPanel()
        }
        Color.clear.frame(height: 0)
        .onChange(of: city) { _ in query.edited() }
        .onChange(of: term) { _ in query.edited() }
        .onDisappear { query.close() }
    }
}
