import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorToolsPage: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject private var updates: ToolUpdates
  @State private var openAttempts: Set<Int> = []
  @State private var choseInitialAttempt = false
  @State private var watching: Bool?
  private var owner: PuntiviaInspectorController { screen.owner }
  private var t: InspectorText { screen.t }
  private var crs: String { owner.runtime.coordinateSystem.displayName }
  private var first: String {
    t.firstFixTime(screen.observed).replacingOccurrences(of: " s", with: "")
  }
  init(screen: InspectorToolsScreen) {
    self.screen = screen
    updates = screen.updates
  }

  var body: some View {
    VStack(spacing: 0) {
      if screen.page == .history {
        InspectorHistoryPage(screen: screen, history: owner.history.all)
      } else if screen.page == .historyEvents {
        ScrollViewReader { proxy in
          InspectorReadingView(screen:screen) {
            InspectorHistoryEvents(screen:screen,scroll:proxy)
          } action: { EmptyView() }
        }
      } else if screen.page == .historyRecord, let record = screen.historyRecord {
        ScrollViewReader { proxy in
          InspectorReadingView(screen:screen) {
            InspectorHistoryDetail(screen:screen,record:record,scroll:proxy)
          } action: { EmptyView() }
        }
      } else if screen.page == .recordingLibrary {
        InspectorRecordingLibrary(screen:screen,recording:owner.recording)
      } else if screen.page == .historyDiagnostics {
        InspectorHistoryPage(screen: screen, history: owner.history.requests)
      } else if screen.page == .backgroundDetail, let id = screen.backgroundID {
        InspectorBackgroundDetail(screen: screen, id: id)
      } else if screen.page == .backgroundRecords, let query = screen.taskHistory {
        InspectorHistoryPage(screen: screen, history: query)
      } else if screen.page == .settings {
        InspectorConfigurationPage(screen: screen, editor: owner.configurationEditor)
      } else if screen.page == .mapSettings {
        InspectorMapSettingsPage(screen: screen)
      } else {
        InspectorReadingView(screen: screen) {
          switch screen.page {
          case .placePicker: if let draft = screen.pickerDraft { InspectorPlacePicker(screen: screen, draft: draft, search: draft.search, stars: owner.stars) }
          case .stars: InspectorStarsPage(screen: screen, stars: owner.stars)
          case .twoPointDistance: InspectorDistancePage(screen: screen, pair: screen.distancePair)
          case .mapSearch: InspectorPlaceSearchPage(screen: screen, search: screen.placeSearch)
          case .home: InspectorTaskMenu(t: t, open: screen.open, recording: owner.recording,
            background: (watching ?? owner.backgroundTask.active) ? owner.backgroundTask : nil, tasks: {
              InspectorTaskChooser.open(from: screen, owner: owner,
                record: { [weak screen] in if let screen { InspectorRecordingScreen.open(screen) } },
                services: { [weak screen] in screen?.open(.services) })
            },
            record: { InspectorRecordingScreen.open(screen) }, showsNavigation: screen.showsToolNavigation)
            .onReceive(owner.backgroundTask.$runs.map { $0.first?.state }.removeDuplicates()) { _ in
              DispatchQueue.main.async { watching = owner.backgroundTask.active }
            }
          case .geocoding, .reverseGeocoding, .coordinateConversion: InspectorCoordinateToolsPage(screen: screen)
          case .application: application
          case .access: InspectorAccessPage(screen: screen, state: screen.locationTools)
          case .nearby: nearby
          case .mapSettings: InspectorMapSettingsPage(screen: screen)
          case .preferences: InspectorPreferencesPage(screen: screen)
          case .samples: InspectorCapabilitySamples(screen: screen)
          case .sampleCluster, .sampleHeat, .sampleTrace: InspectorRenderSample(screen: screen, state: screen.mapTools)
          case .sampleProjection: InspectorProjectionSample(screen: screen)
          case .sampleFavorites: InspectorFavoriteSample(screen: screen)
          case .sampleQuery: InspectorGuideSearchPage(screen: screen, preset: screen.queryPreset)
          case .sampleHotspot: InspectorHotspotSamplePage(screen: screen, state: screen.hotspotSample)
          case .sampleStartup: InspectorStartupSample(screen: screen)
          case .regionGeometry: if let shape = screen.geometry { InspectorRegionGeometry(screen: screen, shape: shape) }
          case .requests: requests
        case .health: health
          case .offline: InspectorOfflinePage(screen: screen, state: owner.offlineMaps)
          case .mapLab, .routes, .navConditions:
            InspectorMapLabPage(screen: screen, state: screen.mapTools)
          case .fences, .fenceDetail, .fenceArchive, .fenceRecord:
            InspectorGeofencePage(screen: screen, state: owner.fences, journal: owner.fences.journal)
          case .services: InspectorBackgroundPage(screen: screen, state: owner.backgroundTask)
          case .components: InspectorRuntimePage(screen: screen, state: screen.runtimeInfo)
          case .attached:
            InspectorLocationPage(screen: screen, state: screen.locationTools)
          default: InspectorConfigurationPage(screen: screen, editor: owner.configurationEditor)
          }
        } action: {
          if screen.page == .components { InspectorRuntimeActions(screen: screen, state: screen.runtimeInfo) }
          if screen.page == .preferences { InspectorPreferencesActions(screen: screen) }
          if screen.page == .services { InspectorBackgroundActions(screen: screen, state: owner.backgroundTask) }
          if screen.page == .fences { InspectorGeofenceActions(screen: screen, state: owner.fences) }
          if screen.page == .routes { InspectorMapTaskActions(screen: screen, state: screen.mapTools) }
          if screen.page == .mapSearch { InspectorPlaceSearchAction(screen: screen, search: screen.placeSearch) }
          if screen.page == .twoPointDistance { InspectorDistanceAction(screen: screen, pair: screen.distancePair) }
        }
      }
    }.modifier(InspectorTheme(palette: owner.display.palette))
      .ignoresSafeArea(.container, edges: .bottom)
      .environment(\.locale, t.locale)
      .frame(maxWidth: .infinity).background(InspectorMaterial(kind: .canvas).ignoresSafeArea())
      .foregroundColor(InspectorToolComponents.color(.pvInk))
      .buttonStyle(InspectorPressStyle())
      .dynamicTypeSize(...(DynamicTypeSize(InspectorStyle.nativeTextSizeLimit) ?? .large))
  }
  private func control<V: View>(
    _ id: String, _ value: String? = nil, action: @escaping () -> Void,
    @ViewBuilder content: () -> V
  ) -> some View {
    Button(action: action, label: content).buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + id)
      .accessibilityValue(value ?? "")
  }
  private func note(_ text: String) -> some View {
    Text(text).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvMuted)).padding(.top, 9)
  }
  private func destination(_ page: InspectorToolsScreen.Page, _ label: String? = nil, id: String? = nil, hint: String? = nil) -> some View {
    control(id ?? page.rawValue, action: { screen.open(page) }) {
      InspectorToolComponents.row(t(label ?? page.rawValue), hint: hint.map(t.callAsFunction), icon: "chevron")
    }
  }
  @ViewBuilder private var application: some View {
    InspectorToolComponents.section(t("application_preferences"))
    control(InspectorToolsScreen.Page.preferences.rawValue, action: { screen.open(.preferences) }) {
      HStack(spacing: 12) {
        Text(t(InspectorToolsScreen.Page.preferences.rawValue))
          .font(Font(InspectorStyle.display(20, chinese: t.usesChineseLabels)))
        Spacer(minLength: 0)
        InspectorToolComponents.icon("chevron", 12).foregroundColor(InspectorToolComponents.color(.pvSub))
          .frame(width: 16, height: 24)
      }.padding(.vertical, 13).frame(minHeight: 52).contentShape(Rectangle())
    }.toolPanel()
    InspectorToolComponents.section(t("host_environment"))
    VStack(spacing: 0) {
      destination(.access); InspectorToolComponents.rule
      destination(.components, hint: "runtime_components_hint")
    }.toolPanel()
    InspectorToolComponents.section(t("reference_help"))
    destination(.samples, hint: "samples_hint").toolPanel()
  }
  @ViewBuilder private var nearby: some View {
    if let point = screen.lookupPoint {
      InspectorToolComponents.row(t("reverse_source"), hint: t.point(point)).toolPanel()
        .accessibilityIdentifier("puntivia.nearbySource")
      if let result = screen.lookupResult {
        InspectorAddressHeading(address: result)
        InspectorToolComponents.section(t("nearby_places"), aside: String(result.nearby.count))
        VStack(spacing: 0) {
          if result.nearby.isEmpty { InspectorToolComponents.row(t("no_places")) }
          ForEach(result.nearby.indices, id: \.self) { index in
            let place = result.nearby[index]
            if index > 0 { InspectorToolComponents.rule }
            InspectorToolComponents.row(place.name, hint: place.address)
          }
        }.toolPanel().accessibilityIdentifier("puntivia.nearbyResults")
        let identifiers = result.nearby.compactMap { place -> String? in
          guard let id = place.id, !id.isEmpty else { return nil }
          return place.name + "\nPOI UID · " + id
        }.joined(separator: "\n\n")
        if !identifiers.isEmpty {
          DisclosureGroup(t("history_technical")) {
            Text(identifiers).font(InspectorToolComponents.font(12))
              .frame(maxWidth: .infinity, alignment: .leading).textSelection(.enabled)
          }.font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub))
            .padding(.top, 12).accessibilityIdentifier("puntivia.nearbyTechnical")
        }
      } else if let e = screen.lookupError {
        InspectorToolComponents.receipt(e).padding(.top, 12)
        Button(action: screen.lookupNearby) { InspectorToolComponents.action(t("retry"), icon: "refresh") }.padding(.top, 10)
      } else {
        note(t("address_loading"))
      }
    }
  }
  @ViewBuilder private var requests: some View {
    HStack {
      Text(screen.problem.map(t.problem) ?? t(screen.status)).font(InspectorToolComponents.font(15, .semibold))
        .foregroundColor(InspectorToolComponents.color(screen.problem == nil ? .pvInk : .pvBad))
      Spacer()
      if let id = screen.lastTestID { Text("#" + String(id)).monospacedDigit() }
    }.frame(minHeight: 28).inspectorReadingFace()
      .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.information")
      .accessibilityValue(
      (screen.problem.map(t.problem) ?? t(screen.status)) + "\n" + t.sample(screen.sample))
    InspectorToolComponents.section(t("run_tests"))
    VStack(spacing: 0) {
      control("locate", action: { screen.run(once: true) }) {
        InspectorToolComponents.command(
          t(screen.single == nil ? "once" : "cancel_once"),
          icon: screen.single == nil ? "locate" : "stop", hint: t("once_hint"))
      }
      InspectorToolComponents.rule
      control("watch", action: { screen.run(once: false) }) {
        InspectorToolComponents.command(
          t(screen.continuous == nil ? "watch" : "stop"),
          icon: screen.continuous == nil ? "pulse" : "stop", hint: t("watch_hint"))
      }
    }.toolPanel()
    if owner.policy == nil {
      InspectorToolComponents.section(t("new_fix_deadline"))
      InspectorChoiceField(t: t, title: t("new_fix_deadline"), id: "deadlineChoice",
        names: ["15 s", "90 s"], ids: ["deadline", "deadline90"], index: screen.timeout == 15000 ? 0 : 1
      ) { screen.setDeadline($0 == 0 ? 15000 : 90000) }
    }
    InspectorToolComponents.section(t("history_records"))
    VStack(spacing: 0) {
      control("snapshot", action: { screen.open(.snapshot) }) {
        InspectorToolComponents.row(
          t("latest_receipt"), hint: screen.lastTestID.map { "#" + String($0) }, icon: "chevron")
      }
      InspectorToolComponents.rule
      control("settings", action: { screen.open(.settings) }) {
        InspectorToolComponents.row(t("settings_title"), icon: "chevron")
      }
    }.toolPanel().padding(.top, 12)
    if let sample = screen.sample {
      InspectorToolComponents.section(t("sample_heading"))
      VStack(spacing: 0) {
        InspectorToolComponents.row(t("accuracy"), value: t.accuracy(sample))
        InspectorToolComponents.rule
        InspectorToolComponents.row(t("crs_label"), value: sample.coordinate.coordinateSystem.displayName)
      }.toolPanel()
    }
  }
  private var health: some View { history }
  @ViewBuilder private var history: some View {
    let events = screen.observed
    let failure = events.first(where: \.failure)
    if !events.isEmpty {
      VStack(spacing: 0) {
        InspectorToolComponents.separator(inset: 0)
        HStack(spacing: 12) {
          reading(
            t("first_failure_code"), failure?.nativeCode.map(String.init) ?? "—",
            failed: failure != nil)
          Rectangle().fill(InspectorToolComponents.color(.pvLine)).frame(width: 1, height: 49)
          reading(t("latest_first"), first, unit: first == "—" ? "" : "s")
        }.padding(.vertical, 16)
        InspectorToolComponents.separator(inset: 0)
      }.padding(.top, 16)
    }
    InspectorToolComponents.section(
      t(events.isEmpty ? "history" : "attempt_timeline"), aside: events.isEmpty ? nil : crs
    )
    .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.diagnostics")
    .accessibilityValue(t.timeline(events))
    if events.isEmpty { InspectorToolComponents.row(t("none"), hint: t("no_history_hint")).toolPanel() }
    let groups = Dictionary(grouping: events, by: \.attempt)
    let ordered = groups.keys.sorted {
      (groups[$0]?.last?.recordedAt ?? .distantPast)
        > (groups[$1]?.last?.recordedAt ?? .distantPast)
    }
    ForEach(ordered, id: \.self) { id in
      if let group = groups[id], let entry = group.first {
        let failed = group.first(where: \.failure)
        let open = openAttempts.contains(id)
        VStack(alignment: .leading, spacing: 0) {
          Button {
            if open { openAttempts.remove(id) } else { openAttempts.insert(id) }
          } label: {
            HStack {
              Text(t(id == 0 ? "map_attempt" : "location_attempt")).font(InspectorToolComponents.font(14, .semibold))
              if let code = failed?.nativeCode {
                Text(String(code)).foregroundColor(InspectorToolComponents.color(.pvBad)).font(InspectorToolComponents.font(13))
              }
              Spacer()
              Text("#\(id)  " + t.clock(entry.recordedAt) + (open ? "  −" : "  +")).font(
                Font(InspectorStyle.monospaced(10)))
            }.frame(minHeight: 48).contentShape(Rectangle())
          }
          if open {
            ForEach(group.indices, id: \.self) { i in
              let event = group[i]
              HStack(alignment: .top, spacing: 9) {
                VStack(alignment: .leading) {
                  Text(t.eventName(event.stage)).font(InspectorToolComponents.font(13, .medium))
                    .foregroundColor(InspectorToolComponents.color(event.failure ? .pvBad : .pvInk))
                  Text(event.stage + (event.nativeCode.map { " · \($0)" } ?? "")).font(
                    Font(InspectorStyle.monospaced(11))
                  ).foregroundColor(InspectorToolComponents.color(.pvSub))
                }
                Spacer()
                Text(String(format: "+%.2f s", Double(event.elapsedMs) / 1000)).font(
                  Font(InspectorStyle.monospaced(11)))
              }.padding(.vertical, 6).padding(.leading, 22)
                .inspectorTimeline(first: i == group.startIndex, last: i == group.indices.last,
                                   ink: InspectorToolComponents.color(event.failure ? .pvBad : .pvSub))
            }
          } else {
            Text((group.last?.stage ?? "") + (group.last?.nativeCode.map { " · \($0)" } ?? ""))
              .font(InspectorToolComponents.font(11)).foregroundColor(InspectorToolComponents.color(.pvSub))
          }
        }.padding(.bottom, 12).toolPanel().padding(.bottom, 8)
          .onAppear {
            if !choseInitialAttempt, id == ordered.first {
              choseInitialAttempt = true
              openAttempts.insert(id)
            }
          }
      }
    }
  }
  private func reading(_ label: String, _ value: String, unit: String = "", failed: Bool = false)
    -> some View
  {
    VStack(alignment: .leading, spacing: 3) {
      Text(label).font(InspectorToolComponents.font(11, .semibold)).foregroundColor(InspectorToolComponents.color(.pvSub))
      HStack(alignment: .firstTextBaseline, spacing: 2) {
        Text(value).font(InspectorToolComponents.numericSerif(36)).foregroundColor(InspectorToolComponents.color(failed ? .pvBad : .pvInk))
        Text(unit).font(InspectorToolComponents.serif(17, italic: true))
      }
    }.frame(maxWidth: .infinity, alignment: .leading)
  }
}
