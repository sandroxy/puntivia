import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor struct InspectorPlacePicker: View {
  typealias UI = InspectorToolComponents
  let screen: InspectorToolsScreen
  @ObservedObject var draft: InspectorPlaceDraft
  @ObservedObject var search: InspectorPlaceSearch
  @ObservedObject var stars: InspectorStars
  private let systems: [CoordinateSystem] = [.wgs84, .gcj02, .bd09ll]
  private var t: InspectorText { screen.t }
  private func choose(_ place: InspectorPlace, current: Bool = false) {
    draft.selectedID = place.id
    draft.usesCurrentLocation = current
    screen.placeSelection?(place)
    screen.back()
  }
  var body: some View {
    if screen.owner.mapScreen.currentPlace != nil || screen.owner.mapScreen.resolvedSelectedPlace != nil {
      VStack(spacing: 0) {
        if let place = screen.owner.mapScreen.currentPlace {
          Button {
            choose(place, current: true)
          } label: {
            UI.row(t("place_pick_current"), hint: place.detail, icon: "locate")
          }.accessibilityIdentifier("puntivia.pickerCurrent")
        }
        if let place = screen.owner.mapScreen.resolvedSelectedPlace {
          if screen.owner.mapScreen.currentPlace != nil { UI.rule }
          Button {
            choose(place)
          } label: {
            UI.row(t("place_pick_selected"), hint: place.title, icon: "pin")
          }.accessibilityIdentifier("puntivia.pickerSelected")
        }
      }.buttonStyle(InspectorRowStyle()).toolPanel().padding(.vertical, 14)
    }
    InspectorChoiceField(
      t: t, title: t("place_source"), id: "placeSource",
      names: [t("place_by_name"), t("stars"), t("place_by_coordinate")],
      ids: ["placeSource.search", "placeSource.stars", "placeSource.coordinate"], index: draft.source
    ) {
      draft.source = $0
      search.suggestionsEnabled = draft.source == 0
      search.close()
      if draft.source == 1 { stars.load(pointsOnly: true) }
    }
    if draft.source == 0 {
      VStack(spacing: 14) {
        InspectorInputField(
          t: t, title: t("search_region"), placeholder: t("place_city_hint"), id: "pickerCity",
          text: $search.city, next: true)
        InspectorInputField(
          t: t, title: t("place_by_name"), placeholder: t("place_input_hint"), id: "pickerQuery",
          text: $search.term)
      }.padding(.top, 14)
      InspectorPlaceResults(screen: screen, search: search, choose: { choose($0) })
    } else if draft.source == 1 {
      if let error = stars.error { Text(error).foregroundColor(UI.color(.pvBad)).padding(.top, 14) }
      if stars.entries.isEmpty && !stars.busy { Text(t("stars_empty")).padding(.top, 14) }
      LazyVStack(spacing: 0) {
        ForEach(stars.entries.filter { $0.kind == 0 }) { item in
          Button {
            if var point = item.points.first {
              point.name = item.title
              choose(point)
            }
          } label: {
            UI.row(item.title, hint: item.detail, icon: "pin")
          }
          UI.rule
        }
      }.buttonStyle(InspectorRowStyle()).toolPanel().padding(.top, 14)
      if stars.more {
        Button(t("places_more")) { stars.load(append: true, pointsOnly: true) }.padding(.top, 14)
      }
    } else {
      InspectorChoiceField(
        t: t, title: t("coordinate_source_system"), id: "pickerSystem",
        names: systems.map(\.displayName), ids: systems.map { "pickerSystem." + $0.rawValue },
        index: systems.firstIndex(of: draft.system)!
      ) { draft.system = systems[$0] }.padding(.top, 14)
      InspectorInputField(
        t: t, title: t("coord_input"), placeholder: t("input_coordinate"), id: "pickerCoordinate",
        text: $draft.coordinate, kind: .coordinate
      ).padding(.top, 14)
      Button {
        if let point = try? InspectorCoordinateText.parse(draft.coordinate, system: draft.system) {
          choose(InspectorPlace(point))
        }
      } label: {
        UI.primary(t("confirm"))
      }
      .disabled((try? InspectorCoordinateText.parse(draft.coordinate, system: draft.system)) == nil).padding(
        .top, 14
      ).accessibilityIdentifier("puntivia.pickerConfirm")
    }
    Color.clear.frame(height: 1).onAppear {
      search.suggestionsEnabled = draft.source == 0
      if draft.source == 1 { stars.load(pointsOnly: true) }
    }
    .onDisappear { search.close() }
  }
}

@MainActor final class InspectorPointPair: ObservableObject {
  @Published var first: InspectorPlace?
  @Published var second: InspectorPlace?
  @Published var metres: Double?
  @Published var error: String?
  func edited() {
    metres = nil
    error = nil
  }
  func swap() {
    (first, second) = (second, first)
    edited()
  }
  func measure(_ owner: PuntiviaInspectorController) {
    do {
      guard let first = try owner.resolvedPlace("distanceFirst", fallback: first),
            let second = try owner.resolvedPlace("distanceSecond", fallback: second) else { return }
      let a = try first.mapPoint(owner.runtime)
      let b = try second.mapPoint(owner.runtime)
      let u = try MapUtilities(runtime: owner.runtime)
      defer { u.close() }
      metres = try u.distanceMeters(a, b)
      error = nil
    } catch {
      self.error = error.localizedDescription
      metres = nil
    }
  }
}

@MainActor struct InspectorDistancePage: View {
  let screen: InspectorToolsScreen
  @ObservedObject var pair: InspectorPointPair
  var body: some View {
    VStack(spacing: 0) {
      InspectorPlaceRow(screen: screen, title: screen.t("point_a"), id: "distanceFirst", place: pair.first) { pair.first = $0; pair.edited() }
      InspectorPlaceSwap(screen: screen, id: "distanceSwap") {
        screen.owner.swapPlaceDrafts("distanceFirst", "distanceSecond"); pair.swap()
      }
      InspectorPlaceRow(screen: screen, title: screen.t("point_b"), id: "distanceSecond", place: pair.second) { pair.second = $0; pair.edited() }
    }
    if let metres = pair.metres {
      InspectorToolComponents.section(screen.t("straight_distance"))
      Text(screen.t.distance(metres)).font(InspectorToolComponents.font(30, .semibold))
        .monospacedDigit().accessibilityIdentifier("puntivia.distanceResult").accessibilityValue(
          String(metres))
      Text(screen.t("distance_explanation")).font(InspectorToolComponents.font(12)).foregroundColor(
        InspectorToolComponents.color(.pvSub)
      ).padding(.top, 8)
    }
    if let error = pair.error {
      Text(error).font(InspectorToolComponents.font(13)).foregroundColor(
        InspectorToolComponents.color(.pvBad)
      ).padding(.top, 14)
    }
  }
}

@MainActor struct InspectorDistanceAction: View {
  let screen: InspectorToolsScreen
  @ObservedObject var pair: InspectorPointPair
  var body: some View {
    InspectorNavigationActions(
      t: screen.t,
      primary: .init(
        id: "measureDistance", title: screen.t("measure_distance"),
        enabled: pair.first != nil && pair.second != nil
      ) { pair.measure(screen.owner) })
  }
}

extension PuntiviaInspectorController {
  func showStar(_ item: InspectorStar, focus: Bool = true) {
    do {
      let state = mapTools(for: .mapLab)
      let shape = try drawings.importStar(item, runtime: runtime)
      let surface = try mapScreen.toolSurface(for: state)
      try shape.draw(on: surface)
      if focus {
        if item.kind == 0, let point = shape.points.first {
          mapScreen.showWorkspacePoint(
            point, name: item.title, identifier: item.points.first?.uid, address: item.detail, star: item)
        } else {
          mapScreen.showWorkspace { try $0.fit(shape.points, padding: 60) }
        }
      }
    } catch { stateNotification(error) }
  }
  private func stateNotification(_ error: Error) {
    if let screen = selectedViewController as? UINavigationController,
      let tools = screen.topViewController as? InspectorToolsScreen
    {
      tools.notification.show(error.localizedDescription, kind: .error)
    } else { mapScreen.showNotification(error.localizedDescription, kind: .error) }
  }
}
