import BaiduMapAPI_Base
import BaiduMapAPI_Search
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor final class InspectorPlaceSearch: ObservableObject {
  struct Candidate: Identifiable {
    let id: String
    let title: String
    let address: String
    let place: InspectorPlace?
  }
  unowned let owner: PuntiviaInspectorController
  @Published var term = "" {
    didSet { if oldValue != term { edited(suggest: suggestionsEnabled) } }
  }
  @Published var city = "" {
    didSet { if oldValue != city { edited(suggest: suggestionsEnabled) } }
  }
  @Published var categoryTag = "" {
    didSet { if oldValue != categoryTag { edited(suggest: suggestionsEnabled) } }
  }
  @Published var scope = 0 {
    didSet { if oldValue != scope { edited(suggest: suggestionsEnabled) } }
  }
  @Published var radius = "2000" {
    didSet { if oldValue != radius { edited(suggest: suggestionsEnabled) } }
  }
  @Published var center: InspectorPlace?
  var centerDraftID = "searchCenter"
  private var submittedCenter: GeoPoint?
  @Published private(set) var rows = [Candidate]()
  @Published private(set) var busy = false
  @Published private(set) var searched = false
  @Published private(set) var more = false
  @Published private(set) var error: String?
  @Published private(set) var technical: String?
  private var service: PuntiviaSearch?, request: Subscription?, delay: DispatchWorkItem?
  var suggestionsEnabled = false
  private var submittedKeyword = ""
  private var revision = 0, nextPage = 0
  init(owner: PuntiviaInspectorController) {
    self.owner = owner
    city = owner.mapScreen.inspectedAddress?.city ?? ""
  }
  static func radiusMetres(_ text: String) -> Int? {
    guard let metres = Int(text.trimmingCharacters(in: .whitespacesAndNewlines)), metres > 0 else { return nil }
    return metres
  }
  var valid: Bool {
    !term.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
      && (scope == 1
        ? !city.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        : center != nil && Self.radiusMetres(radius) != nil)
  }
  func close() {
    revision += 1
    delay?.cancel()
    delay = nil
    request?.close()
    request = nil
    service?.close()
    service = nil
    busy = false
  }
  func edited(suggest: Bool = false) {
    close()
    rows = []
    searched = false
    more = false
    error = nil
    technical = nil
    nextPage = 0
    submittedCenter = nil
    guard suggest, !term.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
      !city.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    else { return }
    let work = DispatchWorkItem { [weak self] in self?.suggest() }
    delay = work
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35, execute: work)
  }
  private func suggest() {
    do {
      close()
      let service = try PuntiviaSearch(runtime: owner.runtime)
      self.service = service
      let token = revision
      busy = true
      let option = BMKSuggestionSearchOption()
      option.cityname = city.trimmingCharacters(in: .whitespacesAndNewlines)
      option.keyword = term.trimmingCharacters(in: .whitespacesAndNewlines)
      request = try service.submit(MapQueries.suggestions(option), timeoutMs: 30000) {
        [weak self] result in
        guard let self, self.revision == token else { return }
        self.busy = false
        self.searched = true
        do {
          let response = try result.get()
          if response.providerCode == Int(BMK_SEARCH_RESULT_NOT_FOUND.rawValue) {
            self.more = false
            self.technical = "suggestions · " + String(response.providerCode)
            return
          }
          guard response.providerCode == 0 else {
            throw LocationProblem(
              "providerFailed", stage: "suggestions", nativeCode: response.providerCode)
          }
          self.rows = (response.value?.suggestionList ?? []).enumerated().map { index, item in
            let name = item.key ?? ""
            let address = item.address ?? [item.city, item.district].compactMap { $0 }.joined()
            let point =
              (item.uid?.isEmpty == false) ? try? service.coordinate(of: item.location) : nil
            return Candidate(
              id: "suggest\(index)", title: name, address: address,
              place: point.map { InspectorPlace($0, name: name, address: address, uid: item.uid) })
          }
        } catch { self.failed(error) }
      }
    } catch { failed(error) }
  }
  func run(append: Bool = false, keyword selectedKeyword: String? = nil) {
    guard valid, !busy, !append || more else { return }
    close()
    let token = revision
    let page = append ? nextPage : 0
    if !append {
      rows = []
      searched = false
      nextPage = 0
      more = false
      submittedCenter = nil
    }
    busy = true
    error = nil
    technical = nil
    do {
      let service = try PuntiviaSearch(runtime: owner.runtime)
      self.service = service
      let query: MapQuery<BMKPOISearchResult>
      let keyword = (append ? submittedKeyword : selectedKeyword ?? term).trimmingCharacters(
        in: .whitespacesAndNewlines)
      submittedKeyword = keyword
      let tags = categoryTag.isEmpty ? [] : [categoryTag]
      if scope == 1 {
        let o = BMKPOICitySearchOption()
        o.city = city.trimmingCharacters(in: .whitespacesAndNewlines)
        o.keyword = keyword
        o.tags = tags
        o.isCityLimit = true
        o.pageIndex = page
        o.pageSize = 20
        query = MapQueries.placesInCity(o)
      } else {
        let point = try captureCenter(append: append) {
          guard let place = try owner.resolvedPlace(centerDraftID, fallback: center) else { throw LocationProblem("missingCoordinate", stage: "placeSearch") }
          let resolved = try place.mapPoint(owner.runtime)
          center = place
          return resolved
        }
        let o = BMKPOINearbySearchOption()
        o.location = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        o.keywords = [keyword]
        o.tags = tags
        guard let metres = Self.radiusMetres(radius) else {
          throw LocationProblem("invalidArgument", stage: "placeSearch")
        }
        o.radius = metres
        o.isRadiusLimit = true
        o.pageIndex = page
        o.pageSize = 20
        query = MapQueries.nearbyPlaces(o)
      }
      request = try service.submit(query, timeoutMs: 30000) { [weak self] result in
        guard let self, self.revision == token else { return }
        self.busy = false
        self.searched = true
        do {
          let response = try result.get()
          if response.providerCode == Int(BMK_SEARCH_RESULT_NOT_FOUND.rawValue) {
            self.more = false
            self.technical = query.operation + " · " + String(response.providerCode)
            return
          }
          guard response.providerCode == 0 else {
            throw LocationProblem(
              "providerFailed", stage: query.operation, nativeCode: response.providerCode)
          }
          let value = response.value
          let items = value?.poiInfoList ?? []
          let entries = try items.enumerated().map { i, poi -> Candidate in
            let point = try service.coordinate(of: poi.pt)
            let place = InspectorPlace(
              point, name: poi.name ?? "", address: poi.address ?? "", uid: poi.uid)
            return Candidate(id: place.id, title: place.title, address: place.detail, place: place)
          }
          var seen = Set(self.rows.map(\.id))
          self.rows += entries.filter { seen.insert($0.id).inserted }
          self.nextPage = page + 1
          self.more = self.nextPage < (value?.totalPageNum ?? 0)
          self.technical = query.operation + " · " + String(response.providerCode)
        } catch { self.failed(error) }
      }
    } catch { failed(error) }
  }
  private func failed(_ error: Error) {
    busy = false
    self.error = owner.copy("query_failed")
    technical = (error as? LocationProblem).map(owner.copy.problem) ?? error.localizedDescription
  }
  func detail(_ row: Candidate) -> String {
    guard scope == 0, let a = submittedCenter, let place = row.place,
      let b = try? place.mapPoint(owner.runtime),
      let metres = try? a.distance(to: b)
    else { return row.address }
    return [
      row.address, String(format: owner.copy("places_distance"), owner.copy.distance(metres)),
    ].filter { !$0.isEmpty }.joined(separator: " · ")
  }
  /// A fresh search resolves once; pagination, retry and resumed reading retain the same centre.
  func captureCenter(append: Bool, resolve: () throws -> GeoPoint) throws -> GeoPoint {
    if !append {
      submittedCenter = nil
      submittedCenter = try resolve()
    }
    guard let submittedCenter else { throw LocationProblem("missingCoordinate", stage: "placeSearch") }
    return submittedCenter
  }
}

@MainActor struct InspectorPlaceSearchPage: View {
  typealias UI = InspectorToolComponents
  let screen: InspectorToolsScreen
  @ObservedObject var search: InspectorPlaceSearch
  private var t: InspectorText { screen.t }
  private func radiusProblem(_ value: String) -> String? {
    InspectorPlaceSearch.radiusMetres(value) == nil ? t("radius_positive") : nil
  }
  var body: some View {
    InspectorInputField(
      t: t, title: t("search_term"), placeholder: t("place_keyword_placeholder"), id: "search_term",
      text: $search.term, kind: .search, submitted: { search.run() })
    InspectorChoiceField(
      t: t, title: t("places_scope"), id: "searchScope",
      names: [t("scope_nearby"), t("scope_city")], ids: ["scope.nearby", "scope.city"],
      index: search.scope, taskSwitch: true
    ) { search.scope = $0 }.padding(.top, 14)
    if search.scope == 0 {
      InspectorPlaceRow(
        screen: screen, title: t("search_center"), id: search.centerDraftID, place: search.center
      ) {
        search.center = $0
        search.edited()
      }.padding(.top, 14)
    }
    HStack(spacing: 14) {
      if search.scope == 1 {
        InspectorInputField(
          t: t, title: t("search_region"), placeholder: t("place_city_hint"), id: "search_region",
          text: $search.city, embedded: true)
      } else {
        InspectorInputField(
          t: t, title: t("search_radius"), placeholder: t("search_radius"), id: "searchRadius",
          text: $search.radius, kind: .integer, unit: "m",
          error: search.radius.isEmpty ? nil : radiusProblem(search.radius), embedded: true,
          validation: radiusProblem)
      }
      InspectorEngraving(kind: search.scope == 1 ? .blocks : .radius).frame(width: 84, height: 84)
    }.padding(.top, 14)
    InspectorPlaceCategoryField(t: t, tag: $search.categoryTag).padding(.top, 14)
    InspectorPlaceResults(screen: screen, search: search) { place in
      do {
        screen.owner.mapScreen.showWorkspacePoint(
          try place.mapPoint(screen.owner.runtime), name: place.name, identifier: place.uid,
          address: place.address)
      } catch { screen.notification.show(error.localizedDescription, kind: .error) }
    }
    Color.clear.frame(height: 1).onAppear {
      if search.center == nil { search.center = screen.owner.mapScreen.currentPlace; screen.owner.placeDraft(search.centerDraftID, place: search.center).usesCurrentLocation = true }
    }
    .onDisappear { search.close() }
  }
}

@MainActor struct InspectorPlaceEndpoints: View {
  let first: InspectorPlaceRow
  let second: InspectorPlaceRow
  let id: String
  let swap: () -> Void
  @Environment(\.verticalSizeClass) private var verticalSize

  var body: some View {
    HStack(spacing: 8) {
      if verticalSize == .compact {
        first.control.frame(maxWidth: .infinity)
        exchange(horizontal: true)
        second.control.frame(maxWidth: .infinity)
      } else {
        VStack(spacing: 0) {
          endpoint(first, start: true)
          endpoint(second, start: false)
        }
        exchange(horizontal: false)
      }
    }
    .padding(.leading, 14).padding(.trailing, 12).padding(.vertical, 4)
    .background(InspectorMaterial(kind: .face, radius: 20))
  }

  private func exchange(horizontal: Bool) -> some View {
    Button(action: swap) {
      Image(systemName: horizontal ? "arrow.left.arrow.right" : "arrow.up.arrow.down")
        .font(.system(size: 20, weight: .medium))
        .frame(width: 48, height: 48).contentShape(Circle())
        .modifier(InspectorButtonSurface(radius: 24, elevation: .onFace))
    }.buttonStyle(InspectorPressStyle())
      .accessibilityLabel(first.screen.t("swap_endpoints")).accessibilityIdentifier("puntivia." + id)
  }

  private func endpoint(_ row: InspectorPlaceRow, start: Bool) -> some View {
    row.control.toolPanel(border: start).padding(.leading, 26).background(alignment: .leading) {
      Canvas { context, size in
        let center = size.height / 2
        let ink = GraphicsContext.Shading.color(Color(uiColor: .pvEtch))
        let dot = Path(ellipseIn: CGRect(x: 3, y: center - 5, width: 10, height: 10))
        var stem = Path()
        stem.move(to: CGPoint(x: 8, y: start ? center + 5 : 0))
        stem.addLine(to: CGPoint(x: 8, y: start ? size.height : center))
        context.stroke(stem, with: ink, lineWidth: 1)
        if start { context.stroke(dot, with: ink, lineWidth: 1) }
        else { context.fill(dot, with: ink) }
      }.frame(width: 16).accessibilityHidden(true)
    }
  }
}

@MainActor struct InspectorPlaceRow: View {
  let screen: InspectorToolsScreen, title: String, id: String
  let place: InspectorPlace?
  var pickerTitle: String? = nil
  let choose: (InspectorPlace) -> Void
  private func axis(_ label: String, _ value: Double) -> some View {
    HStack(spacing: 8) {
      Text(screen.t(label)).foregroundColor(Color(uiColor: .pvSub))
      Text(String(format: "%.8f°", locale: Locale(identifier: "en_US_POSIX"), value))
        .monospacedDigit().lineLimit(1).minimumScaleFactor(0.75).layoutPriority(1)
    }.font(InspectorToolComponents.font(14, .medium))
  }
  var body: some View { control.toolPanel() }
  var control: some View {
    Button {
      screen.pickPlace(id: id, title: pickerTitle ?? title, place: place, choose: choose)
    } label: {
      HStack(spacing: 10) {
        VStack(alignment: .leading, spacing: 4) {
          Text(title).font(InspectorToolComponents.font(12)).foregroundColor(Color(uiColor: .pvSub))
          if let place {
            if place.name.isEmpty && place.address.isEmpty {
              axis("longitude", place.longitude)
              axis("latitude", place.latitude)
            } else {
              Text(place.title).font(InspectorToolComponents.font(17, .medium))
            }
            if !place.detail.isEmpty {
              Text(place.detail).font(InspectorToolComponents.font(13)).foregroundColor(Color(uiColor: .pvSub))
            }
          } else {
            Text(screen.t("place_choose")).font(InspectorToolComponents.font(17, .medium))
              .foregroundColor(Color(uiColor: screen.owner.display.accent))
          }
        }.frame(maxWidth: .infinity, alignment: .leading).fixedSize(horizontal: false, vertical: true)
        InspectorToolComponents.icon("chevron", 12).foregroundColor(Color(uiColor: .pvSub))
      }.padding(.vertical, 12).frame(minHeight: 72).contentShape(Rectangle())
    }.buttonStyle(InspectorRowStyle()).accessibilityElement(children: .combine)
      .accessibilityIdentifier("puntivia." + id)
  }
}

@MainActor struct InspectorPlaceResults: View {
  let screen: InspectorToolsScreen
  @ObservedObject var search: InspectorPlaceSearch
  let choose: (InspectorPlace) -> Void
  var body: some View {
    if search.busy { ProgressView().frame(maxWidth: .infinity).padding(.top, 16) }
    if let error = search.error {
      Text(error).font(InspectorToolComponents.font(13)).foregroundColor(
        InspectorToolComponents.color(.pvBad)
      ).padding(.top, 12)
    }
    if search.searched && !search.rows.isEmpty {
      InspectorToolComponents.section(String(format: screen.t("places_loaded"), search.rows.count))
      LazyVStack(spacing: 0) {
        ForEach(Array(search.rows.enumerated()), id: \.element.id) { index, item in
          if index > 0 { InspectorToolComponents.rule }
          Button {
            if let place = item.place {
              choose(place)
            } else {
              search.edited()
              search.run(keyword: item.title)
            }
          } label: {
            HStack(spacing: 12) {
              Text(String(format: "%02d", index + 1))
                .font(InspectorToolComponents.numericSerif(14)).monospacedDigit()
                .foregroundColor(InspectorToolComponents.color(.pvSub)).accessibilityHidden(true)
              InspectorToolComponents.row(item.title, hint: search.detail(item), icon: screen.pickerDraft?.selectedID != nil && screen.pickerDraft?.selectedID == item.place?.id ? "check" : "pin")
            }.contentShape(Rectangle())
          }
          .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.place\(index)")
        }
      }.toolPanel()
      if search.more {
        Button {
          search.run(append: true)
        } label: {
          InspectorToolComponents.action(screen.t("places_more"))
        }
        .disabled(search.busy).padding(.top, 12).accessibilityIdentifier("puntivia.placesMore")
      }
    } else if search.searched && !search.busy && search.error == nil {
      Text(screen.t("place_results_empty")).font(InspectorToolComponents.font(13)).padding(.top, 16)
    }
    if search.error != nil, let technical = search.technical {
      DisclosureGroup(screen.t("request_details")) {
        Text(technical).font(InspectorToolComponents.font(12)).textSelection(.enabled)
          .accessibilityIdentifier("puntivia.queryTechnical")
      }.padding(.top, 12)
    }
  }
}

@MainActor struct InspectorPlaceSearchAction: View {
  let screen: InspectorToolsScreen
  @ObservedObject var search: InspectorPlaceSearch
  var body: some View {
    InspectorNavigationActions(
      t: screen.t,
      primary: .init(
        id: "run_places", title: screen.t("search_action"), enabled: search.valid,
        loading: search.busy
      ) { search.run() })
  }
}
