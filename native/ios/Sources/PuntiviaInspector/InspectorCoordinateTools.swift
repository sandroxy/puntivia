import BaiduMapAPI_Search
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor private final class CoordinateTask: ObservableObject {
    struct Row: Identifiable { let system: CoordinateSystem; let point: GeoPoint?; let problem: String?; var id: String { system.rawValue } }
    @Published var rows = [Row]()
    @Published var address: String?
    @Published var quality: String?
    @Published var error: String?
    @Published var technical: String?
    @Published var busy = false
    @Published private(set) var geocodedPoint: GeoPoint?
    private var service: PuntiviaSearch?
    private var request: Subscription?
    private var revision = 0

    func close() { revision += 1; request?.close(); request = nil; service?.close(); service = nil; busy = false }
    func edited() { close(); rows = []; address = nil; quality = nil; error = nil; technical = nil; geocodedPoint = nil }
    func showOnMap(screen: InspectorToolsScreen) {
        guard let original = geocodedPoint else { return }
        do {
            let runtime = screen.owner.runtime
            let covered = try runtime.operations.covers(original)
            // All result rows share the unrounded query point, never a displayed or round-tripped pair.
            let point = try CoordinateTransforms.convert(original, to: covered ? runtime.coordinateSystem : .wgs84,
                region: covered ? .domestic : .overseas)
            try runtime.requireSupportedPoint(point)
            error = nil; technical = nil
            screen.owner.mapScreen.showWorkspacePoint(point)
        } catch let problem as LocationProblem {
            error = screen.t("coordinate_map_failed"); technical = screen.t.problem(problem)
        } catch {
            self.error = screen.t("coordinate_map_failed"); technical = error.localizedDescription
        }
    }
    private func failure(_ problem: LocationProblem, screen: InspectorToolsScreen) {
        let key = problem.code == "timeout" ? "coordinate_query_timeout" : ["addressUnavailable", "missingCoordinate"].contains(problem.code) ? "coordinate_no_result" : problem.code == "coordinateSystemUnavailable" ? "coordinate_region_unavailable" : "coordinate_query_failed"
        error = screen.t(key); technical = screen.t.problem(problem)
    }
    private func coordinates(_ point: GeoPoint, screen: InspectorToolsScreen) throws {
        let region: CoordinateTransforms.Region = try screen.owner.runtime.operations.covers(point) ? .domestic : .overseas
        rows = [CoordinateSystem.wgs84, .gcj02, .bd09ll].map { system in
            do { return Row(system: system, point: try CoordinateTransforms.convert(point, to: system, region: region), problem: nil) }
            catch let problem as LocationProblem { return Row(system: system, point: nil, problem: screen.t(problem.code == "coordinateSystemUnavailable" ? "coordinate_region_unavailable" : "coordinate_conversion_failed")) }
            catch { return Row(system: system, point: nil, problem: error.localizedDescription) }
        }
    }
    func run(screen: InspectorToolsScreen, city: String, address: String, coordinate: String, system: CoordinateSystem) {
        edited()
        let runtime = screen.owner.runtime
        guard runtime.hasConsent else { screen.owner.accessAction(); return }
        do {
            if screen.page == .coordinateConversion {
                try coordinates(InspectorCoordinateText.parse(coordinate, system: system), screen: screen)
                return
            }
            let service = try PuntiviaSearch(runtime: runtime)
            self.service = service
            busy = true
            let generation = revision
            if screen.page == .geocoding {
                let options = BMKGeoCodeSearchOption(); options.city = city; options.address = address
                request = try service.submit(MapQueries.address(options), timeoutMs: 30000) { [weak self] result in
                    guard let self, self.revision == generation else { return }
                    defer { self.close() }
                    self.busy = false
                    do {
                        let response = try result.get()
                        guard response.providerCode == 0, let value = response.value else {
                            throw LocationProblem("providerFailed", stage: "address", nativeCode: response.providerCode)
                        }
                        let point = try service.coordinate(of: value.location)
                        try self.coordinates(point, screen: screen)
                        self.geocodedPoint = point
                        if value.precise != 1 { self.quality = screen.t("geocode_approximate_match") }
                    } catch let error as LocationProblem { self.failure(error, screen: screen) }
                    catch { self.error = error.localizedDescription }
                }
            } else {
                let input = try InspectorCoordinateText.parse(coordinate, system: system)
                let covered = try runtime.operations.covers(input)
                let expected: CoordinateSystem = covered ? runtime.coordinateSystem : .wgs84
                let point = try CoordinateTransforms.convert(input, to: expected, region: covered ? .domestic : .overseas)
                try runtime.requireSupportedPoint(point)
                let options = BMKReverseGeoCodeSearchOption()
                options.location = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
                request = try service.submit(MapQueries.reverseAddress(options), timeoutMs: 30000) { [weak self] result in
                    guard let self, self.revision == generation else { return }
                    defer { self.close() }
                    self.busy = false
                    do {
                        let response = try result.get()
                        guard response.providerCode == 0, let value = response.value else {
                            throw LocationProblem("providerFailed", stage: "reverseAddress", nativeCode: response.providerCode)
                        }
                        guard let text = value.address, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                            throw LocationProblem("addressUnavailable", stage: "reverseAddress")
                        }
                        self.address = text
                    } catch let error as LocationProblem { self.failure(error, screen: screen) }
                    catch { self.error = error.localizedDescription }
                }
            }
        } catch let error as LocationProblem { close(); self.failure(error, screen: screen) }
        catch { close(); self.error = screen.t("input_coordinate_error") }
    }
}

@MainActor struct InspectorCoordinateToolsPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @StateObject private var task = CoordinateTask()
    @State private var city = ""
    @State private var address = ""
    @State private var coordinate = ""
    @State private var system: CoordinateSystem
    private var t: InspectorText { screen.t }
    private let systems: [CoordinateSystem] = [.wgs84, .gcj02, .bd09ll]
    init(screen: InspectorToolsScreen) {
        self.screen = screen
        _system = State(initialValue: screen.owner.runtime.coordinateSystem)
    }
    private var forward: Bool { screen.page == .geocoding }
    private var action: String { forward ? "query_coordinates" : screen.page == .reverseGeocoding ? "query_address" : "convert_query" }
    private var valid: Bool {
        if forward { return !city.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        return (try? InspectorCoordinateText.parse(coordinate, system: system)) != nil
    }
    private func run() {
        screen.view.endEditing(true)
        task.run(screen: screen, city: city.trimmingCharacters(in: .whitespacesAndNewlines),
                 address: address.trimmingCharacters(in: .whitespacesAndNewlines), coordinate: coordinate, system: system)
    }
    private func copy(_ value: String, id: String) -> some View {
        Button {
            UIPasteboard.general.string = value
            screen.notification.show(t("copied"), kind: .success)
        } label: {
            UI.icon("copy", 17).frame(width: 48, height: 48)
                .modifier(InspectorButtonSurface(elevation: .embedded))
        }.accessibilityLabel(t("copy")).accessibilityIdentifier("puntivia.coordinateCopy." + id)
    }
    private func coordinateLabel(_ row: CoordinateTask.Row, interactive: Bool) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            let input = screen.page == .coordinateConversion && row.system == system
            Text(input ? row.system.displayName + "  ·  " + t("coordinate_original") : row.system.displayName)
                .font(UI.font(13, .semibold)).foregroundColor(UI.color(input ? .pvEtch : .pvSub))
            Group {
                if let point = row.point {
                    let raw = InspectorCoordinateText.format(point)
                    Text(verbatim: raw.replacingOccurrences(of: ",", with: ", "))
                        .font(Font(InspectorStyle.monospaced(15))).tracking(-0.5)
                        .accessibilityLabel(raw)
                } else {
                    Text(row.problem ?? "").font(UI.font(15))
                }
            }.fixedSize(horizontal: false, vertical: true)
                .foregroundColor(row.point == nil ? UI.color(.pvBad) : interactive ? .accentColor : UI.color(.pvInk))
                .accessibilityIdentifier("puntivia.coordinateResult." + row.id)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
    @Environment(\.sizeCategory) private var category
    private var query: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Group {
                    if forward {
                        InspectorInputField(t: t, title: t("search_region"), placeholder: t("geocode_city_placeholder"),
                                            id: "geocodeCity", text: $city, embedded: true, next: true)
                    } else {
                        InspectorChoiceField(t: t, title: t("coordinate_source_system"), id: "coordinateSource",
                                             names: systems.map(\.displayName), ids: systems.map { "coordinateSource." + $0.rawValue },
                                             index: systems.firstIndex(of: system)!, valueButton: true) { system = systems[$0] }
                    }
                }.frame(maxWidth: .infinity, alignment: .leading)
                let size: CGFloat = category >= .extraExtraLarge ? 74 : 94
                InspectorEngraving(kind: forward ? .blocks : .globe).frame(width: size, height: size)
            }
            if forward {
                InspectorInputField(t: t, title: t("address"), placeholder: t("geocode_address_placeholder"),
                                    id: "geocodeAddress", text: $address, embedded: true, submitted: { if valid { run() } })
            } else {
                InspectorInputField(t: t, title: t("coord_input"), placeholder: t("input_coordinate"),
                                    id: "coordinateInput", text: $coordinate, kind: .coordinate, embedded: true, submitted: { if valid { run() } })
            }
        }.padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 18)
            .background(InspectorMaterial(kind: .face, radius: 18))
    }
    var body: some View {
        VStack(spacing: 14) {
            query
            Button(action: run) {
                Text(t(action)).font(UI.font(15, .semibold)).frame(maxWidth: .infinity, minHeight: 48)
                    .overlay(alignment: .leading) { if task.busy { ProgressView().tint(Color(uiColor: screen.owner.display.accent.pvForeground)).padding(.leading, 16) } }
                    .modifier(InspectorButtonSurface(primary: true))
            }.disabled(!valid || task.busy).accessibilityIdentifier("puntivia.coordinateRun")
        }.padding(.top, 4)
        if let error = task.error {
            Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.top, 16)
                .accessibilityIdentifier("puntivia.coordinateError")
        }
        if let technical = task.technical { Text(technical).font(UI.font(11)).foregroundColor(UI.color(.pvMuted)).padding(.top, 5) }
        if !task.rows.isEmpty || task.address != nil {
            UI.section(t("coordinate_result"), aside: forward && task.geocodedPoint != nil ? t("coordinate_map_hint") : nil)
            if let quality = task.quality {
                Text(quality).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 10)
            }
            VStack(spacing: 0) {
                ForEach(Array(task.rows.enumerated()), id: \.element.id) { index, row in
                    if index > 0 { UI.rule }
                    Group {
                        if forward, let point = row.point, task.geocodedPoint != nil {
                            Button { task.showOnMap(screen: screen) } label: {
                                coordinateLabel(row, interactive: true).padding(.trailing, 54).padding(.vertical, 14).contentShape(Rectangle())
                            }
                                .buttonStyle(InspectorRowStyle()).accessibilityLabel(row.system.displayName)
                                .accessibilityValue(InspectorCoordinateText.format(point)).accessibilityHint(t("show_on_map"))
                                .accessibilityIdentifier("puntivia.coordinateMap." + row.id)
                        } else { coordinateLabel(row, interactive: false).padding(.trailing, row.point == nil ? 0 : 54).padding(.vertical, 14) }
                    }.overlay(alignment: .trailing) {
                        if let point = row.point { copy(InspectorCoordinateText.format(point), id: row.id) }
                    }
                }
                if let address = task.address {
                    HStack(alignment: .top, spacing: 10) {
                        Text(address).font(UI.font(16, .semibold)).fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading).accessibilityIdentifier("puntivia.addressResult")
                        copy(address, id: "address")
                    }.padding(.vertical, 14)
                }
            }
        }
        Color.clear.frame(height: 1)
            .onChange(of: city) { _ in task.edited() }.onChange(of: address) { _ in task.edited() }
            .onChange(of: coordinate) { _ in task.edited() }.onChange(of: system) { _ in task.edited() }
            .onDisappear { task.close() }
    }
}
