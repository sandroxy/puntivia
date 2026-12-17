import BaiduMapAPI_Utils
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor struct InspectorCapabilitySamples: View {
  unowned let screen: InspectorToolsScreen
  @State private var search = ""
  private var t: InspectorText { screen.t }
  private struct Entry: Identifiable {
    let page: InspectorToolsScreen.Page
    let preset: String
    var id: String { preset.isEmpty ? page.rawValue : "sample.query." + preset }
    var title: String { preset.isEmpty ? page.rawValue : "sample_query_" + preset }
    var hint: String { title + "_hint" }
    init(_ page: InspectorToolsScreen.Page, preset: String = "") {
      self.page = page; self.preset = preset
    }
  }
  private var groups: [(String, [Entry])] {
    [
      ("sample_rendering", [.init(.sampleCluster), .init(.sampleHeat), .init(.sampleTrace)]),
      ("sample_coordinates", [.init(.sampleProjection)]),
      ("sample_location", [.init(.requests), .init(.sampleHotspot)]),
      ("sample_queries", ["aoi", "bus", "weather", "pickup", "district", "building"].map { .init(.sampleQuery, preset: $0) }),
      ("sample_host", screen.owner.policy != nil ? [.init(.sampleFavorites), .init(.sampleStartup)] : [.init(.sampleFavorites)]),
    ]
  }
  private func matches(_ item: Entry) -> Bool {
    let query = search.trimmingCharacters(in: .whitespacesAndNewlines)
    return query.isEmpty || [t(item.title), t(item.hint)].joined(separator: " ").localizedCaseInsensitiveContains(query)
  }
  var body: some View {
    InspectorInputField(t: t, title: t("samples_search"), placeholder: t("samples_search"),
      id: "samplesSearch", text: $search, kind: .search)
    ForEach(groups.indices, id: \.self) { index in
      let items = groups[index].1.filter(matches)
      if !items.isEmpty {
        InspectorToolComponents.section(t(groups[index].0))
        VStack(spacing: 0) {
          ForEach(items) { item in
            if item.id != items.first?.id { InspectorToolComponents.rule }
            Button {
              if item.preset.isEmpty { screen.open(item.page) }
              else { screen.openQuery(item.preset, title: t(item.title)) }
            } label: {
              InspectorToolComponents.row(t(item.title), hint: t(item.hint), icon: "chevron")
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + item.id)
          }
        }.toolPanel()
      }
    }
    if !groups.flatMap({ $0.1 }).contains(where: matches) {
      Text(t("no_matches")).font(InspectorToolComponents.font(13))
        .foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.top, 16)
        .accessibilityIdentifier("puntivia.samples.empty")
    }
  }
}

@MainActor struct InspectorStartupSample: View {
  let screen: InspectorToolsScreen
  var body: some View {
    if let policy = screen.owner.policy {
      Toggle(isOn: .init(get: { policy.coldLaunchScheduled() }, set: {
        policy.scheduleColdLaunch($0)
        screen.refreshValues()
        screen.notification.show(screen.t($0 ? "startup_scheduled" : "startup_cancelled"), kind: .info)
      })) {
        Text(screen.t("cold")).font(InspectorToolComponents.font(15, .semibold))
      }.padding(.vertical, 13).tint(Color(uiColor: .pvSwitchOn)).toolPanel()
        .accessibilityIdentifier("puntivia.cold")
      Text(screen.t("cold_hint")).font(InspectorToolComponents.font(12))
        .foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.top, 8)
    }
  }
}

@MainActor struct InspectorRenderSample: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject var state: InspectorMapLab
  @State private var error: String?
  private var t: InspectorText { screen.t }
  private var operation: String {
    screen.page == .sampleCluster
      ? "map_check_grid" : screen.page == .sampleHeat ? "map_heat_toggle" : "map_run_trace"
  }
  private func run(_ operation: String) {
    guard screen.owner.runtime.hasConsent else { screen.owner.accessAction(); return }
    error = nil
    do {
      guard let examples = state.examples else { throw LocationProblem("mapUnavailable", stage: "sample") }
      try examples.run(operation)
    } catch let problem as LocationProblem { error = t.problem(problem) }
    catch { self.error = error.localizedDescription }
  }
  var body: some View {
    Text(t("sample_render_hint")).font(InspectorToolComponents.font(13)).foregroundColor(
      InspectorToolComponents.color(.pvSub))
    Button {
      run(operation)
    } label: {
      InspectorToolComponents.primary(t("sample_start"))
    }.disabled(!state.ready).accessibilityIdentifier("puntivia.sample.start").padding(.top, 16)
    InspectorToolComponents.section(t("sample_status"))
    InspectorToolComponents.taskStatus(
      t(
        state.examples?.activeOperation == operation
          ? "sample_active"
          : state.examples?.activeOperation == nil ? "sample_none" : "sample_replaced"),
      hint: state.examples?.activeOperation == operation ? state.examples?.message : nil
    ).accessibilityIdentifier("puntivia.sample.result")
    if let error { InspectorToolComponents.receipt(error).padding(.top, 12) }
    Button {
      run("map_hide_render")
    } label: {
      InspectorToolComponents.action(t("sample_end"))
    }.disabled(state.examples?.activeOperation != operation).accessibilityIdentifier(
      "puntivia.sample.end"
    ).padding(.top, 12)
  }
}

@MainActor struct InspectorProjectionSample: View {
  unowned let screen: InspectorToolsScreen
  @State private var place: InspectorPlace?
  @State private var result: BaiduMercator.Point?
  @State private var error: String?
  private var t: InspectorText { screen.t }
  var body: some View {
    InspectorPlaceRow(screen: screen, title: t("sample_point"), id: "projectionPoint", place: place)
    {
      place = $0
      result = nil
      error = nil
    }
    Text(t("projection_hint")).font(InspectorToolComponents.font(13)).foregroundColor(
      InspectorToolComponents.color(.pvSub)
    ).padding(.top, 12)
    Button {
      do {
        result = nil
        guard let source = try screen.owner.resolvedPlace("projectionPoint", fallback: place)?.point() else { return }
        let bd = try CoordinateTransforms.convert(
          source, to: .bd09ll,
          region: screen.owner.runtime.operations.covers(source) ? .domestic : .overseas)
        result = try BaiduMercator.project(bd)
        error = nil
      } catch let problem as LocationProblem { error = t.problem(problem) } catch {
        self.error = error.localizedDescription
      }
    } label: {
      InspectorToolComponents.primary(t("projection_run"))
    }
    .disabled(place == nil).padding(.top, 16).accessibilityIdentifier("puntivia.projection.run")
    if let result {
      InspectorToolComponents.section("BD-09MC")
      VStack(spacing: 0) {
        InspectorToolComponents.row(
          t("projection_easting"), value: String(format: "%.3f", result.easting))
        InspectorToolComponents.rule
        InspectorToolComponents.row(
          t("projection_northing"), value: String(format: "%.3f", result.northing))
      }.monospacedDigit().inspectorReadingFace().accessibilityIdentifier("puntivia.projection.result")
    }
    if let error { InspectorToolComponents.receipt(error).padding(.top, 12) }
  }
}

/// Only identities created by this sample can be deleted. The ledger survives process restarts.
@MainActor private final class InspectorFavoriteStore: ObservableObject {
  @Published var items = [BMKFavPoiInfo]()
  @Published var loaded = false
  @Published var error: String?
  private let ledger = "puntivia.sample.favoriteIDs"
  private var tools: MapUtilities?
  private var owned: Set<String> { Set(UserDefaults.standard.stringArray(forKey: ledger) ?? []) }
  func owns(_ id: String) -> Bool { owned.contains(id) }
  func load(_ screen: InspectorToolsScreen) {
    perform(screen) { tools in
      items = try tools.favorites()
      loaded = true
      let existing = Set(items.compactMap(\.favId))
      UserDefaults.standard.set(Array(owned.intersection(existing)), forKey: ledger)
    }
  }
  func add(_ place: InspectorPlace, screen: InspectorToolsScreen) {
    perform(screen) { tools in
      let point = try place.mapPoint(screen.owner.runtime)
      let value = BMKFavPoiInfo()
      value.poiName = "Puntivia · " + UUID().uuidString
      value.pt = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
      let code = try tools.addFavorite(value)
      guard let item = try tools.favorites().first(where: { $0.poiName == value.poiName }),
        let id = item.favId
      else {
        throw LocationProblem("favoriteNotCreated", stage: "favorites", nativeCode: code)
      }
      var ids = owned
      ids.insert(id)
      UserDefaults.standard.set(Array(ids), forKey: ledger)
      // Once ownership is persisted, give the record a human-readable name.
      item.poiName = place.title
      guard try tools.updateFavorite(id, value: item) else {
        throw LocationProblem("favoriteNotUpdated", stage: "favorites")
      }
      items = try tools.favorites()
      screen.notification.show(screen.t("favorite_added"), kind: .success)
    }
  }
  func remove(_ item: BMKFavPoiInfo, screen: InspectorToolsScreen) {
    guard let id = item.favId, owns(id) else { return }
    perform(screen) { tools in
      guard try tools.removeFavorite(id) else {
        throw LocationProblem("favoriteNotRemoved", stage: "favorites")
      }
      var ids = owned
      ids.remove(id)
      UserDefaults.standard.set(Array(ids), forKey: ledger)
      items = try tools.favorites()
      screen.notification.show(screen.t("favorite_removed"), kind: .success)
    }
  }
  private func perform(_ screen: InspectorToolsScreen, _ action: (MapUtilities) throws -> Void) {
    guard screen.owner.runtime.hasConsent else {
      screen.owner.accessAction()
      return
    }
    do {
      if tools == nil { tools = try MapUtilities(runtime: screen.owner.runtime) }
      guard let tools else { return }
      error = nil
      try action(tools)
    } catch let problem as LocationProblem { error = screen.t.problem(problem) } catch {
      self.error = error.localizedDescription
    }
  }
  func close() {
    tools?.close()
    tools = nil
  }
}

@MainActor struct InspectorFavoriteSample: View {
  unowned let screen: InspectorToolsScreen
  @StateObject private var store = InspectorFavoriteStore()
  @State private var place: InspectorPlace?
  @State private var deleting: BMKFavPoiInfo?
  private var t: InspectorText { screen.t }
  private func hint(_ item: BMKFavPoiInfo) -> String {
    let ownership = t(store.owns(item.favId ?? "") ? "favorite_owned" : "favorite_external")
    if let named = try? InspectorCoordinateText.parse(item.poiName ?? "", system: screen.owner.runtime.coordinateSystem),
      abs(named.longitude - item.pt.longitude) < 0.000001,
      abs(named.latitude - item.pt.latitude) < 0.000001 { return ownership }
    return String(format: "%.6f,%.6f", item.pt.longitude, item.pt.latitude) + "\n" + ownership
  }
  var body: some View {
    Text(t("favorites_hint")).font(InspectorToolComponents.font(13)).foregroundColor(
      InspectorToolComponents.color(.pvSub))
    InspectorPlaceRow(screen: screen, title: t("sample_point"), id: "favoritePoint", place: place) {
      place = $0
    }.padding(.top, 12)
    Button {
      do { if let place = try screen.owner.resolvedPlace("favoritePoint", fallback: place) { store.add(place, screen: screen) } }
      catch { screen.notification.show(error.localizedDescription, kind: .error) }
    } label: {
      InspectorToolComponents.primary(t("favorite_add"))
    }.disabled(place == nil).padding(.top, 12).accessibilityIdentifier("puntivia.favorite.add")
    InspectorToolComponents.section(
      t("sample_favorites"), aside: store.loaded ? String(store.items.count) : "")
    VStack(spacing: 0) {
      if !screen.owner.runtime.hasConsent {
        InspectorToolComponents.row(t("map_consent_gate")).accessibilityIdentifier("puntivia.favorite.consent")
      } else if store.loaded && store.items.isEmpty { InspectorToolComponents.row(t("favorite_empty")) }
      ForEach(store.items.indices, id: \.self) { index in
        let item = store.items[index]
        if index > 0 { InspectorToolComponents.rule }
        InspectorToolComponents.row(
            item.poiName ?? t("field_absent"),
            hint: hint(item))
          .padding(.trailing, store.owns(item.favId ?? "") ? 44 : 0)
          .overlay(alignment: .trailing) {
          if store.owns(item.favId ?? "") {
            InspectorObjectRow<EmptyView>.action("trash", title: t("sample_delete"),
              id: "favorite.delete." + (item.favId ?? ""), destructive: true) {
              deleting = item
            }
          }
        }
      }
    }.toolPanel()
    if let error = store.error { InspectorToolComponents.receipt(error).padding(.top, 12) }
    Button {
      store.load(screen)
    } label: {
      InspectorToolComponents.action(t("sample_refresh"))
    }.padding(.top, 12)
      .onAppear {
        // Opening the catalogue must not make a privacy decision or request one.
        if screen.owner.runtime.hasConsent { store.load(screen) }
      }.onDisappear { store.close() }
      .alert(
        t("sample_delete"),
        isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })
      ) {
        Button(t("cancel"), role: .cancel) { deleting = nil }
        Button(t("sample_delete"), role: .destructive) {
          if let item = deleting { store.remove(item, screen: screen) }
          deleting = nil
        }
      } message: {
        Text(deleting?.poiName ?? "")
      }
  }
}
