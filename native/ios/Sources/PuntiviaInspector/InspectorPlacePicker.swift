import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor struct InspectorPlacePicker: View {
  typealias UI = InspectorToolComponents
  let screen: InspectorToolsScreen
  @ObservedObject var search: InspectorPlaceSearch
  @ObservedObject var stars: InspectorStars
  @State private var source = 0
  @State private var coordinate = ""
  @State private var system: CoordinateSystem = .gcj02
  private let systems: [CoordinateSystem] = [.wgs84, .gcj02, .bd09ll]
  private var t: InspectorText { screen.t }
  private func choose(_ place: InspectorPlace) {
    screen.placeSelection?(place)
    screen.back()
  }
  var body: some View {
    InspectorChoiceField(
      t: t, title: t("place_source"), id: "placeSource",
      names: [t("place_by_name"), t("stars"), t("place_by_coordinate")],
      ids: ["placeSource.search", "placeSource.stars", "placeSource.coordinate"], index: source
    ) {
      source = $0
      search.suggestionsEnabled = source == 0
      search.close()
      if source == 1 { stars.load(pointsOnly: true) }
    }
    if source == 0 {
      VStack(spacing: 14) {
        InspectorInputField(
          t: t, title: t("search_region"), placeholder: t("place_city_hint"), id: "pickerCity",
          text: $search.city, next: true)
        InspectorInputField(
          t: t, title: t("place_by_name"), placeholder: t("place_input_hint"), id: "pickerQuery",
          text: $search.term)
      }.padding(.top, 14)
      VStack(spacing: 0) {
        if let place = screen.owner.mapScreen.currentPlace {
          Button {
            choose(place)
          } label: {
            UI.row(t("place_pick_current"), hint: place.detail, icon: "locate")
          }.accessibilityIdentifier("puntivia.pickerCurrent")
        }
        if let place = screen.owner.mapScreen.resolvedSelectedPlace {
          UI.rule
          Button {
            choose(place)
          } label: {
            UI.row(t("place_pick_selected"), hint: place.title, icon: "pin")
          }.accessibilityIdentifier("puntivia.pickerSelected")
        }
      }.buttonStyle(InspectorRowStyle()).toolPanel().padding(.top, 14)
      InspectorPlaceResults(screen: screen, search: search, choose: choose)
    } else if source == 1 {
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
        index: systems.firstIndex(of: system)!
      ) { system = systems[$0] }.padding(.top, 14)
      InspectorInputField(
        t: t, title: t("coord_input"), placeholder: t("input_coordinate"), id: "pickerCoordinate",
        text: $coordinate, kind: .coordinate
      ).padding(.top, 14)
      Button {
        if let point = try? InspectorCoordinateText.parse(coordinate, system: system) {
          choose(InspectorPlace(point))
        }
      } label: {
        UI.primary(t("confirm"))
      }
      .disabled((try? InspectorCoordinateText.parse(coordinate, system: system)) == nil).padding(
        .top, 14
      ).accessibilityIdentifier("puntivia.pickerConfirm")
    }
    Color.clear.frame(height: 1).onAppear {
      system = screen.owner.runtime.coordinateSystem
      search.scope = 1
      search.suggestionsEnabled = true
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
      guard let first, let second else { return }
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
    InspectorPlaceRow(
      screen: screen, title: screen.t("point_a"), id: "distanceFirst", place: pair.first
    ) {
      pair.first = $0
      pair.edited()
    }
    Button {
      pair.swap()
    } label: {
      Label(screen.t("swap_endpoints"), systemImage: "arrow.up.arrow.down").font(
        InspectorToolComponents.font(14, .semibold)
      ).frame(maxWidth: .infinity, minHeight: 44)
    }.accessibilityIdentifier("puntivia.distanceSwap")
    InspectorPlaceRow(
      screen: screen, title: screen.t("point_b"), id: "distanceSecond", place: pair.second
    ) {
      pair.second = $0
      pair.edited()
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

@MainActor struct InspectorStarsPage: View {
  let screen: InspectorToolsScreen
  @ObservedObject var stars: InspectorStars
  @State private var query = ""
  var body: some View {
    InspectorInputField(
      t: screen.t, title: screen.t("stars"), placeholder: screen.t("star_search_hint"),
      id: "starsSearch", text: $query, kind: .search)
    if let error = stars.error {
      Text(error).foregroundColor(InspectorToolComponents.color(.pvBad)).padding(.top, 14)
    }
    if stars.entries.isEmpty && !stars.busy {
      Text(screen.t("stars_empty")).font(InspectorToolComponents.font(13)).padding(.top, 16)
    }
    LazyVStack(spacing: 0) {
      ForEach(Array(stars.entries.enumerated()), id: \.element.id) { index, item in
        if index > 0 { InspectorToolComponents.rule }
        Button {
          screen.openStar(item)
        } label: {
          InspectorToolComponents.row(
            item.title,
            hint: item.kind == 0
              ? item.detail
              : screen.t(item.kind == 1 ? "line_shape" : "polygon_shape") + " · "
                + String(format: screen.t("geometry_point_count"), item.points.count),
            icon: "chevron")
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.star\(index)")
      }
    }.toolPanel().padding(.top, 14)
    if stars.more {
      Button(screen.t("places_more")) { stars.load(query, append: true) }.padding(.top, 14)
    }
    Color.clear.frame(height: 1).onAppear { stars.load(query) }.onChange(of: query) {
      stars.load($0)
    }
  }
}

@MainActor struct InspectorStarDetail: View {
  let screen: InspectorToolsScreen
  private let original: InspectorStar
  @ObservedObject private var stars: InspectorStars
  private var item: InspectorStar { stars.entries.first { $0.id == original.id } ?? original }
  init(screen: InspectorToolsScreen, item: InspectorStar) {
    self.screen = screen
    original = item
    stars = screen.owner.stars
  }
  @State private var confirming = false
  var body: some View {
    InspectorToolComponents.row(item.title, hint: item.detail).toolPanel()
    VStack(spacing: 12) {
      Button {
        screen.owner.showStar(item)
      } label: {
        InspectorToolComponents.primary(screen.t("star_show"))
      }.accessibilityIdentifier("puntivia.starShow")
      Button {
        let state = screen.owner.mapTools(for: .mapLab)
        state.perform {
          let shape = try screen.owner.drawings.importStar(item, runtime: screen.owner.runtime)
          screen.openWorkspace(.draw, shape: shape)
        }
      } label: {
        InspectorToolComponents.action(screen.t("star_edit"))
      }.accessibilityIdentifier("puntivia.starEdit")
      Button {
        confirming = true
      } label: {
        InspectorToolComponents.action(screen.t("unstar"), destructive: true)
      }.accessibilityIdentifier("puntivia.starRemove")
    }.padding(.top, 16)
      .alert(screen.t("unstar"), isPresented: $confirming) {
        Button(screen.t("unstar"), role: .destructive) {
          screen.owner.stars.remove(item) { okay in
            if okay {
              screen.owner.drawings.detachStar(item.id)
              screen.owner.mapScreen.detachStar(item.id)
              screen.back()
            } else {
              screen.notification.show(
                screen.owner.stars.error ?? screen.t("star_error"), kind: .error)
            }
          }
        }.accessibilityIdentifier("puntivia.confirmStarRemove")
        Button(screen.t("cancel"), role: .cancel) {}
      } message: {
        Text(screen.t("star_delete_confirm"))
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
