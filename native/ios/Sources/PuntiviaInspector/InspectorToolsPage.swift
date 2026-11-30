import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorToolsPage: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject private var updates: ToolUpdates
  @State private var openPlace: Int?
  @State private var openAttempts: Set<Int> = []
  @State private var choseInitialAttempt = false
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
        InspectorHistoryPage(screen: screen, history: owner.history)
      } else if [.settings, .field, .catalog].contains(screen.page) {
        InspectorConfigurationPage(screen: screen, editor: owner.configurationEditor)
      } else if [.viewport, .timing].contains(screen.page) {
        InspectorPolicyPage(screen: screen)
      } else {
        InspectorReadingView(screen: screen) {
          switch screen.page {
          case .home: home
          case .historyDiagnostics: historyHome
          case .historyRecord: if let record = screen.historyRecord { InspectorHistoryDetail(screen: screen, record: record) }
          case .application: application
          case .access: access
          case .nearby: nearby
          case .viewport, .timing: InspectorPolicyPage(screen: screen)
          case .preferences: InspectorPreferencesPage(screen: screen)
          case .locationLab: locationHub
          case .mapDirectory: InspectorMapDirectoryPage(screen: screen)
          case .guide: if let guide = screen.guide { InspectorGuidePage(screen: screen, item: guide) }
          case .requests: requests
          case .systems: systems
        case .health: health
          case .mapLab, .mapSearch, .routes, .offline, .draw, .routeDetail, .navConditions:
            InspectorMapLabPage(screen: screen, state: screen.mapTools)
          case .attached, .queries, .fences, .fenceCreate, .fenceDetail, .indoor, .weak, .components, .services:
            InspectorLocationPage(screen: screen, state: screen.locationTools)
          default: InspectorConfigurationPage(screen: screen, editor: owner.configurationEditor)
          }
        } action: {
          if screen.page == .draw { InspectorDrawingSave(screen: screen, state: screen.mapTools) }
          if screen.page == .fenceCreate {
            InspectorFenceSubmit(screen: screen, state: screen.locationTools)
          }
        }
      }
    }.environment(\.inspectorAccent, Color(uiColor: owner.display.accent)).ignoresSafeArea(.container, edges: .bottom).accentColor(Color(uiColor: owner.display.accent)).environment(
      \.locale, t.locale
    ).frame(maxWidth: .infinity).background(InspectorToolComponents.color(.pvCanvas)).foregroundColor(
      InspectorToolComponents.color(.pvInk)
    ).buttonStyle(.plain)
  }
  private func control<V: View>(
    _ id: String, _ value: String? = nil, action: @escaping () -> Void,
    @ViewBuilder content: () -> V
  ) -> some View {
    Button(action: action, label: content).accessibilityIdentifier("puntivia." + id)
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
  @ViewBuilder private var home: some View {
    InspectorToolComponents.section(t("parameter_configuration"))
    VStack(spacing: 0) {
      destination(.settings, "settings_title"); InspectorToolComponents.rule
      destination(.viewport, id: "mapSettings"); InspectorToolComponents.rule
      destination(.systems); InspectorToolComponents.rule
      destination(.timing, id: "timing")
    }.toolPanel()
    InspectorToolComponents.section(t("map_tasks"))
    VStack(spacing: 0) {
      destination(.mapSearch, hint: "hint_places"); InspectorToolComponents.rule
      destination(.routes, "routes_planning", hint: "hint_routes"); InspectorToolComponents.rule
      destination(.mapLab); InspectorToolComponents.rule
      destination(.fences)
    }.toolPanel()
    InspectorToolComponents.section(t("resources"))
    destination(.offline).toolPanel()
    InspectorToolComponents.section(t("specialized_checks"))
    VStack(spacing: 0) {
      destination(.requests); InspectorToolComponents.rule
      destination(.queries); InspectorToolComponents.rule
      destination(.services); InspectorToolComponents.rule
      destination(.indoor); InspectorToolComponents.rule
      destination(.weak)
    }.toolPanel()
    if owner.policy == nil || owner.coldTools { note(t(owner.policy == nil ? "about" : "cold_note")) }
  }
  @ViewBuilder private var historyHome: some View {
    note(t("recent_history_scope")).padding(.bottom, 12)
    VStack(spacing: 0) {
      destination(.snapshot, hint: "request_history_hint"); InspectorToolComponents.rule
      destination(.callbacks, hint: "callback_history_hint"); InspectorToolComponents.rule
      destination(.attached); InspectorToolComponents.rule
      destination(.health, "attempt_timeline")
    }.toolPanel()
  }
  @ViewBuilder private var application: some View {
    InspectorToolComponents.section(t("application_preferences"))
    destination(.preferences).toolPanel()
    InspectorToolComponents.section(t("host_environment"))
    VStack(spacing: 0) {
      destination(.access); InspectorToolComponents.rule
      destination(.components)
    }.toolPanel()
    InspectorToolComponents.section(t("reference_help"))
    destination(.mapDirectory, "map_catalog", id: "mapDirectory").toolPanel()
  }
  @ViewBuilder private var nearby: some View {
    if let point = screen.lookupPoint {
      InspectorToolComponents.row(t("reverse_source"), hint: t.point(point)).toolPanel()
      if let result = screen.lookupResult {
        InspectorToolComponents.section(t("address"))
        InspectorToolComponents.row(result.formatted).toolPanel()
        InspectorToolComponents.section(t("nearby_places"), aside: String(result.nearby.count))
        VStack(spacing: 0) {
          if result.nearby.isEmpty { InspectorToolComponents.row(t("no_places")) }
          ForEach(result.nearby.indices, id: \.self) { index in
            let place = result.nearby[index]
            if index > 0 { InspectorToolComponents.rule }
            Button {
              openPlace = openPlace == index ? nil : index
            } label: {
              InspectorToolComponents.row(
                place.name,
                hint: openPlace == index ? [place.id, place.address].compactMap { $0 }.joined(separator: " · ") : nil,
                icon: "down")
            }
          }
        }.toolPanel()
      } else if let e = screen.lookupError {
        note(e); Button(t("retry"), action: screen.lookupNearby).frame(minHeight: 44)
      } else {
        note(t("address_loading"))
      }
    }
  }
  private func locationRow(_ page: InspectorToolsScreen.Page, _ label: String? = nil) -> some View {
    let hints: [InspectorToolsScreen.Page: String] = [
      .callbacks: "hint_callback_ios", .attached: "hint_attached", .queries: "hint_query", .fences: "hint_fence",
      .services: "hint_service", .indoor: "hint_indoor", .components: "hint_component",
    ]
    return control(page.rawValue, action: { screen.open(page) }) {
      InspectorToolComponents.row(t(label ?? page.rawValue), hint: hints[page].map { t($0) }, icon: "chevron")
    }
  }
  @ViewBuilder private var locationHub: some View {
    InspectorToolComponents.section(t("recent_observation"))
    let point = owner.runtime.lastCallback
    HStack(alignment: .center) {
      VStack(alignment: .leading, spacing: 5) {
        Text(t("recent_observation")).font(InspectorToolComponents.font(12))
        Text(point.map { t.eventName($0.outcome) } ?? t("wait_for_sample")).font(
          InspectorToolComponents.font(21, .semibold))
        Text(point.map { t.preciseClock($0.receivedAt) } ?? t("no_observation")).font(InspectorToolComponents.font(12))
      }
      Spacer()
      if let accuracy = point?.accuracyMeters {
        Text(String(format: "%.0f m", accuracy)).font(InspectorToolComponents.serif(27))
      }
    }.padding(16).foregroundColor(InspectorToolComponents.color(.pvDockText)).toolPanel(.pvDock)

    InspectorToolComponents.section(t("location_checks"))
    VStack(spacing: 0) {
      locationRow(.callbacks, "provider_result"); InspectorToolComponents.rule; locationRow(.attached)
      InspectorToolComponents.rule; locationRow(.queries)
    }.toolPanel()
    InspectorToolComponents.section(t("service_checks"))
    VStack(spacing: 0) {
      locationRow(.fences); InspectorToolComponents.rule; locationRow(.services); InspectorToolComponents.rule
      locationRow(.indoor); InspectorToolComponents.rule; locationRow(.weak); InspectorToolComponents.rule;
      locationRow(.components)
    }.toolPanel()
    InspectorToolComponents.section(t("config_observations"))
    locationRow(.settings, "settings_title").toolPanel()
  }
  @ViewBuilder private var requests: some View {
    HStack {
      Text(screen.problem.map(t.problem) ?? t(screen.status)).font(InspectorToolComponents.font(15, .semibold))
      Spacer()
      if let id = screen.lastTestID { Text("#" + String(id)).monospacedDigit() }
    }.padding(.horizontal, 14).frame(minHeight: 46).toolPanel(.pvWash, radius: 12)
      .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.information")
      .accessibilityValue(
      (screen.problem.map(t.problem) ?? t(screen.status)) + "\n" + t.sample(screen.sample))
    InspectorToolComponents.section(t("run_tests"))
    VStack(spacing: 0) {
      control("locate", action: { screen.run(once: true) }) {
        InspectorToolComponents.row(
          t(screen.single == nil ? "once" : "cancel_once"), hint: t("once_hint"),
          icon: screen.single == nil ? "locate" : "stop")
      }
      InspectorToolComponents.rule
      control("watch", action: { screen.run(once: false) }) {
        InspectorToolComponents.row(
          t(screen.continuous == nil ? "watch" : "stop"), hint: t("watch_hint"),
          icon: screen.continuous == nil ? "pulse" : "stop")
      }
    }.toolPanel()
    InspectorToolComponents.section(t("new_fix_deadline"))
    InspectorChoiceField(t: t, title: t("new_fix_deadline"), id: "deadlineChoice",
      names: ["15 s", "90 s"], ids: ["deadline", "deadline90"], index: screen.timeout == 15000 ? 0 : 1
    ) { screen.setDeadline($0 == 0 ? 15000 : 90000) }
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
  @ViewBuilder private var systems: some View {
    VStack(alignment: .leading, spacing: 6) {
      HStack {
        VStack(alignment: .leading, spacing: 3) {
          Text(t("crs_label")).font(InspectorToolComponents.font(12)).foregroundColor(
            InspectorToolComponents.color(.pvMuted))
          Text(crs).font(InspectorToolComponents.serif(37)).tracking(-1.3).accessibilityIdentifier("puntivia.processCoordinate")
        }
        Spacer()
        InspectorToolComponents.art("illus_systems").frame(width: 47, height: 47)
      }
      InspectorToolComponents.ruler
      Text(t("crs_hint")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvMuted))
    }.padding(17).toolPanel()
    if let policy = owner.policy {
      InspectorToolComponents.section(t("next_launch"))
      InspectorChoiceField(t: t, title: t("crs_label"), id: "coordinateChoice",
        names: ["GCJ-02", "BD-09LL"], ids: ["system", "systemBD"],
        index: policy.preferredSystem() == .gcj02 ? 0 : 1, hint: t(policy.preferredSystem() == owner.runtime.coordinateSystem ? "next_hint" : "restart_pending")
      ) {
        policy.selectSystem($0 == 0 ? .gcj02 : .bd09ll)
        screen.refreshValues()
      }
    }
    InspectorToolComponents.section(t("map_check"))
    VStack(spacing: 0) {
      control("reference", action: { owner.showReference() }) {
        InspectorToolComponents.row(
          t("reference"),
          hint: (owner.runtime.coordinateSystem == .bd09ll
            ? "39.91510, 116.40390" : "39.90882, 116.39747") + " · " + crs, icon: "chevron")
      }
      if owner.runtime.allowsOverseas {
        InspectorToolComponents.rule
        control("tokyo", action: { owner.showReference(overseas: true) }) {
          InspectorToolComponents.row(t("tokyo"), hint: "35.68124, 139.76712 · WGS-84", icon: "chevron")
        }
      }
    }.toolPanel()
    InspectorToolComponents.section(t("map_options"))
    VStack(spacing: 0) {
      control(
        "basemap",
        action: {
          owner.mapScreen.toggleSatellite()
          screen.refreshValues()
        }
      ) {
        InspectorToolComponents.row(
          t(owner.mapScreen.showsSatellite ? "base_standard" : "base_satellite"), icon: "layer")
      }
      InspectorToolComponents.rule
      control(
        "area",
        action: {
          owner.mapScreen.toggleArea(from: screen) { screen.refreshValues() }
        }
      ) {
        InspectorToolComponents.row(
          t(owner.mapScreen.showsReferenceArea ? "area_clear" : "area_action"), icon: "target")
      }
      InspectorToolComponents.rule
      control("radius", action: screen.editRadius) {
        InspectorToolComponents.row(t("target_range"), value: owner.mapScreen.radiusLabel)
      }
      InspectorToolComponents.rule
      InspectorToolComponents.row(t("overseas"), value: t(owner.runtime.allowsOverseas ? "on" : "service_off"))
      if let read = owner.policy?.preferredOverseas, let set = owner.policy?.selectOverseas {
        InspectorToolComponents.rule
        control(
          "nextOverseas",
          action: {
            set(!read())
            screen.refreshValues()
          }
        ) { InspectorToolComponents.row(t("next_overseas"), value: t(read() ? "on" : "service_off")) }
      }
    }.toolPanel()
    InspectorToolComponents.section(t("address_search"))
    control("lookup", screen.lookupText, action: screen.lookupReference) {
      InspectorToolComponents.row(t("reference_address"), hint: screen.lookupText, icon: "target")
    }.toolPanel()
  }
  private var health: some View { history }
  private func accessRow(_ id: String, _ value: String) -> some View {
    InspectorToolComponents.row(t(id), value: value).accessibilityElement(children: .combine).accessibilityIdentifier(
      "puntivia." + id
    ).accessibilityValue(value)
  }
  @ViewBuilder private var access: some View {
    InspectorToolComponents.section(t("current_access"))
    VStack(spacing: 0) {
      accessRow("consent", t(owner.runtime.hasConsent ? "granted" : "pending"))
      InspectorToolComponents.rule
      accessRow("access", owner.authorizationText)
      InspectorToolComponents.rule
      accessRow("service", t(owner.services.map { $0 ? "on" : "service_off" } ?? "unknown"))
      InspectorToolComponents.rule
      accessRow("ak", t(owner.runtime.accessKey == nil ? "missing" : "configured"))
    }.toolPanel()
    if let policy = owner.policy {
      HStack(spacing: 8) {
        control("settings", action: owner.settings) { InspectorToolComponents.action(t("settings")) }
        control("grant", action: screen.privacy) {
          InspectorToolComponents.action(t(owner.runtime.hasConsent ? "withdraw" : "grant"))
        }
      }.padding(.top, 12)
      InspectorToolComponents.section(t("cold_test"))
      Toggle(
        isOn: .init(
          get: { policy.coldLaunchScheduled() },
          set: {
            policy.scheduleColdLaunch($0)
            screen.refreshValues()
          })
      ) {
        VStack(alignment: .leading, spacing: 3) {
          Text(t("cold")).font(InspectorToolComponents.font(14, .semibold))
          Text(t("cold_hint")).font(InspectorToolComponents.font(11)).foregroundColor(InspectorToolComponents.color(.pvMuted))
        }
      }.padding(13).tint(InspectorToolComponents.color(.pvSuccess)).toolPanel().accessibilityIdentifier(
        "puntivia.cold")
    } else {
      note(t("permission_hint"))
      control("settings", action: owner.settings) { InspectorToolComponents.action(t("settings")) }.padding(.top, 12)
    }
  }
  @ViewBuilder private var history: some View {
    let events = screen.observed
    let failure = events.first(where: \.failure)
    if !events.isEmpty {
      VStack(spacing: 0) {
        InspectorToolComponents.rule
        HStack(spacing: 12) {
          reading(
            t("first_failure_code"), failure?.nativeCode.map(String.init) ?? "—",
            failed: failure != nil)
          Rectangle().fill(InspectorToolComponents.color(.pvLine)).frame(width: 1, height: 49)
          reading(t("latest_first"), first, unit: first == "—" ? "" : "s")
        }.padding(.vertical, 16)
        InspectorToolComponents.rule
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
                .system(size: 10, design: .monospaced))
            }.frame(minHeight: 44).contentShape(Rectangle())
          }
          if open {
            ForEach(group.indices, id: \.self) { i in
              let event = group[i]
              HStack(alignment: .top, spacing: 9) {
                let final = i == group.indices.last
                ZStack(alignment: .top) {
                  if !final { Rectangle().fill(InspectorToolComponents.color(.pvLine)).frame(width: 1) }
                  Circle().fill(InspectorToolComponents.color(event.failure ? .pvBad : final ? .pvSuccess : .pvSurface))
                    .overlay(Circle().stroke(InspectorToolComponents.color(event.failure ? .pvBad : final ? .pvSuccess : .pvMuted), lineWidth: 1))
                    .frame(width: 6, height: 6).padding(.top, 5)
                }.frame(width: 9).accessibilityHidden(true)
                VStack(alignment: .leading) {
                  Text(t.eventName(event.stage)).font(InspectorToolComponents.font(12, .medium))
                  Text(event.stage + (event.nativeCode.map { " · \($0)" } ?? "")).font(
                    .system(size: 10, design: .monospaced)
                  ).foregroundColor(InspectorToolComponents.color(.pvMuted))
                }
                Spacer()
                Text(String(format: "+%.2f s", Double(event.elapsedMs) / 1000)).font(
                  .system(size: 10, design: .monospaced))
              }.padding(.bottom, 7)
            }
          } else {
            Text((group.last?.stage ?? "") + (group.last?.nativeCode.map { " · \($0)" } ?? ""))
              .font(InspectorToolComponents.font(11)).foregroundColor(InspectorToolComponents.color(.pvMuted))
          }
        }.padding(.horizontal, 13).padding(.bottom, 12).toolPanel(radius: 13).padding(.bottom, 8)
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
        Text(value).font(InspectorToolComponents.serif(36)).foregroundColor(InspectorToolComponents.color(failed ? .pvBad : .pvInk))
        Text(unit).font(InspectorToolComponents.serif(17, italic: true))
      }
    }.frame(maxWidth: .infinity, alignment: .leading)
  }
}
