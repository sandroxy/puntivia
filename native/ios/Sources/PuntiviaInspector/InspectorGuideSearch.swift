import BaiduMapAPI_Search
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor private final class GuideQuery: ObservableObject {
    private var service: PuntiviaSearch?
    private var ticket: Subscription?
    @Published var receipt = ""
    func close() {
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
                let pair = coordinate.split(separator: ",", omittingEmptySubsequences: false).map {
                    Double($0.trimmingCharacters(in: .whitespaces))
                }
                guard pair.count == 2, let lat = pair[0], let lon = pair[1] else {
                    throw LocationProblem("invalidCoordinate", stage: "search")
                }
                return try GeoPoint(latitude: lat, longitude: lon, coordinateSystem: runtime.coordinateSystem)
            }
            func native(_ point: GeoPoint) -> CLLocationCoordinate2D {
                .init(latitude: point.latitude, longitude: point.longitude)
            }
            func submit<T>(_ query: MapQuery<T>, describe: @escaping (T) -> String?) throws {
                ticket?.close()
                receipt = t("request_pending")
                ticket = try service.submit(query, timeoutMs: 30000) { [weak self] result in
                    switch result {
                    case .success(let response):
                        self?.receipt =
                            query.operation + " · " + String(response.providerCode) + "\n"
                            + (response.value.flatMap(describe) ?? "—")
                    case .failure(let error): self?.receipt = t.problem(error)
                    }
                }
            }
            func count<T>(_ values: [T]?) -> String? {
                values.map { t("native_result_count") + " · " + String($0.count) }
            }
            switch preset {
            case "aoi": try submit(service.areaOfInterest(at: [coordinateInput()])) { count($0.aoiInfoList) }
            case "building":
                let opt = BMKBuildingSearchOption()
                opt.location = try native(coordinateInput())
                try submit(MapQueries.building(opt)) { count($0.buildingList) }
            case "reverse":
                let opt = BMKReverseGeoCodeSearchOption()
                opt.location = try native(coordinateInput())
                try submit(MapQueries.reverseAddress(opt)) { $0.address }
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
            case "suggest":
                let opt = BMKSuggestionSearchOption()
                opt.cityname = city
                opt.keyword = term
                try submit(MapQueries.suggestions(opt)) {
                    ($0.suggestionList ?? []).compactMap(\.key).joined(separator: "\n")
                }
            default: break
            }
        } catch let error as LocationProblem { receipt = t.problem(error) } catch {
            receipt = error.localizedDescription
        }
    }
}

@MainActor struct InspectorGuideSearchPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let preset: String
    @StateObject private var query = GuideQuery()
    @FocusState private var fieldFocused: Bool
    @State private var term = ""
    @State private var city = ""
    @State private var coordinate = ""
    private var needsPoint: Bool { ["aoi", "building", "reverse", "pickup"].contains(preset) }
    private var needsCity: Bool { ["bus", "district", "suggest"].contains(preset) }
    private var t: InspectorText { screen.t }
    private func field(_ name: String, _ binding: Binding<String>) -> some View {
        TextField(t(name), text: binding).textInputAutocapitalization(.never).disableAutocorrection(true)
            .focused($fieldFocused).submitLabel(.done).onSubmit { fieldFocused = false }
            .padding(.horizontal, 13).font(UI.font(15)).frame(minHeight: 44).accessibilityIdentifier(
                "puntivia.guide." + name)
    }
    var body: some View {
        UI.section(t("guide_input"))
        VStack(spacing: 0) {
            if needsCity {
                field("search_region", $city)
                UI.separator(inset: 13)
            }
            if needsPoint {
                field("coord_input", $coordinate)
            } else {
                field(preset == "bus" ? "line_uid" : preset == "weather" ? "district_code" : "search_term", $term)
            }
        }.toolPanel()
        Button {
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            query.run(preset, city: city, term: term, coordinate: coordinate, screen: screen)
        } label: {
            UI.action(t("submit_query"), icon: "locate")
        }.disabled(needsPoint ? coordinate.isEmpty : term.isEmpty || (needsCity && city.isEmpty))
            .accessibilityIdentifier("puntivia.guide.query").padding(.top, 10)
        UI.section(t("provider_receipt"))
        UI.receipt(query.receipt.isEmpty ? t("recent_none") : query.receipt).accessibilityIdentifier(
            "puntivia.guide.receipt"
        )
        .onAppear {
            if coordinate.isEmpty, let point = screen.owner.mapScreen.fix?.coordinate {
                coordinate = String(point.latitude) + ", " + String(point.longitude)
            }
        }
        .onDisappear { query.close() }
    }
}
