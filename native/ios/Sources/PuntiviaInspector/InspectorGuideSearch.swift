import BaiduMapAPI_Search
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor private final class GuideQuery: ObservableObject {
    private var service: PuntiviaSearch?
    private var ticket: Subscription?
    @Published var receipt = ""
    @Published var operation = ""
    @Published var providerCode: Int?
    @Published var loading = false
    func close() {
        if loading { receipt = "query_cancelled" }; loading = false
        ticket?.close()
        service?.close()
        ticket = nil
        service = nil
    }
    func run(_ preset: String, city: String, term: String, coordinate: String, screen: InspectorToolsScreen) {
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
                return try InspectorCoordinateText.parse(coordinate, system: runtime.coordinateSystem)
            }
            func native(_ point: GeoPoint) -> CLLocationCoordinate2D {
                .init(latitude: point.latitude, longitude: point.longitude)
            }
            func submit<T>(_ query: MapQuery<T>, describe: @escaping (T) -> String?) throws {
                ticket?.close()
                operation = query.operation; providerCode = nil; loading = true; receipt = t("query_loading")
                ticket = try service.submit(query, timeoutMs: 30000) { [weak self] result in
                    self?.loading = false
                    switch result {
                    case .success(let response):
                        self?.providerCode = response.providerCode
                        self?.receipt = response.value.flatMap(describe) ?? t("field_absent")
                    case .failure(let error): self?.receipt = t.problem(error)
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
                    let observation: BMKWeatherSearchNow? = result.realTimeWeather
                    return observation?.phenomenon ?? count(result.forecasts)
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
        } catch let error as LocationProblem { loading = false; receipt = t.problem(error) } catch {
            loading = false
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
    @State private var coordinate = ""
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
                field("coord_input", $coordinate)
                Text(screen.owner.runtime.coordinateSystem.displayName).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
            } else {
                field(preset == "bus" ? "line_uid" : preset == "weather" ? "district_code" : "search_term", $term)
            }
        }
        Button {
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            query.run(preset, city: city, term: term, coordinate: coordinate, screen: screen)
        } label: {
            UI.primary(t(query.loading ? "query_loading" : "submit_query"))
        }.disabled(query.loading || (needsPoint ? coordinate.isEmpty : term.isEmpty || (needsCity && city.isEmpty)))
            .accessibilityIdentifier("puntivia.guide.query").padding(.top, 10)
        UI.section(t("query_result"))
        VStack(spacing: 0) {
            UI.row(query.receipt.isEmpty ? t("recent_none") : query.receipt == "query_cancelled" ? t("query_cancelled") : query.receipt)
            if let code = query.providerCode { UI.rule; UI.row(t("query_provider_code"), value: String(code)) }
            if !query.operation.isEmpty { UI.rule; UI.row(t("query_operation"), hint: query.operation) }
        }.toolPanel().accessibilityIdentifier("puntivia.guide.receipt")
        .onAppear {
            if coordinate.isEmpty, let point = screen.owner.mapScreen.fix?.coordinate {
                coordinate = InspectorCoordinateText.format(point)
            }
        }
        .onDisappear { query.close() }
    }
}
