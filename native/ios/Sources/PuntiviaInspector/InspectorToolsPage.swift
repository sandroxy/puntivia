import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorToolsPage: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject private var updates: ToolUpdates
  @State private var openPlace: Int?
  @State private var showAccess = false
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

  private var title: String {
    switch screen.page {
    case .guide: return screen.guide?.title(t) ?? t("map_feature")
    case .home: return t("tools_title")
    case .settings: return t("settings_title")
    case .field:
      let field = owner.configurationEditor.field.metadata
      return t.usesChineseLabels ? field.chinese : field.english
    default: return t(screen.page.rawValue)
    }
  }
  private var parent: String {
    if screen.backToMap { return t("map") }
    let stack = screen.navigationController?.viewControllers ?? []
    guard let index = stack.firstIndex(of: screen), index > 0, let prior = stack[index - 1] as? InspectorToolsScreen
    else { return t("return_host") }
    return t(prior.page == .home ? "tools_title" : prior.page == .settings ? "settings_title" : prior.page.rawValue)
  }
  private var bar: some View {
    HStack(spacing: 8) {
      if screen.page == .home, owner.policy != nil {
        Image("pv_brandmark", bundle: .module).renderingMode(.template).resizable().scaledToFit()
          .foregroundColor(.accentColor).frame(width: 26, height: 26).frame(width: 37)
      } else {
        Button {
          if screen.page == .home { owner.leaveInspector() } else { screen.back() }
        } label: {
          InspectorToolComponents.icon("back", 20).frame(width: 44, height: 44)
            .background(InspectorToolComponents.color(.pvWash), in: RoundedRectangle(cornerRadius: 14))
        }.accessibilityIdentifier("puntivia.back").accessibilityLabel(parent)
      }
      VStack(alignment: .leading, spacing: 2) {
        if screen.page != .home {
          Text(parent).font(InspectorToolComponents.font(11.5)).foregroundColor(InspectorToolComponents.color(.pvSub))
        } else if owner.policy == nil || owner.coldTools {
          Text(t(owner.policy == nil ? "host_session" : "cold_session")).font(InspectorToolComponents.font(11.5))
        }
        Text(title).font(InspectorToolComponents.font(screen.page == .home ? 26 : 22, .semibold)).tracking(-0.7)
          .accessibilityAddTraits(.isHeader)
      }.frame(maxWidth: .infinity, alignment: .leading)
      if screen.page == .home {
        Button {
          screen.open(.preferences)
        } label: {
          HStack(spacing: 5) {
            Image(systemName: "globe").font(.system(size: 17));
            Text(t("preferences")).font(InspectorToolComponents.font(12.5, .semibold))
          }
          .foregroundColor(.accentColor).frame(minHeight: 44)
        }.accessibilityIdentifier("puntivia.preferences")
      } else if (screen.navigationController?.viewControllers.count ?? 0) > 2 {
        Button(t("tools_home")) { screen.navigationController?.popToRootViewController(animated: true) }
          .font(InspectorToolComponents.font(12, .semibold)).frame(minHeight: 44).accessibilityIdentifier(
            "puntivia.toolsHome")
      }
    }.padding(.horizontal, 16).padding(.bottom, 6).frame(minHeight: 59)
  }
  var body: some View {
    VStack(spacing: 0) {
      bar
      InspectorToolComponents.rule
      if [.settings, .field, .catalog].contains(screen.page) {
        InspectorConfigurationPage(screen: screen, editor: owner.configurationEditor)
      } else {
        InspectorReadingView(screen: screen) {
          switch screen.page {
          case .home: home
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
    }.ignoresSafeArea(.container, edges: .bottom).accentColor(Color(uiColor: owner.display.accent)).environment(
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
  @ViewBuilder private var home: some View {
    control("requests", action: { screen.open(.requests) }) {
      InspectorToolComponents.hero(
        t("requests"), seconds: first,
        caption: owner.requestScreen.continuous != nil || owner.requestScreen.single != nil
          ? "#" + String(owner.requestScreen.lastTestID ?? 0) + " · " + t(owner.requestScreen.status)
          : t("latest_first"))
    }
    InspectorToolComponents.section(t("config_observations"))
    VStack(spacing: 0) {
      control("settings", action: { screen.open(.settings) }) {
        InspectorToolComponents.row(t("settings_title"), hint: "iOS · BMKLocationKit 2.1.4", icon: "chevron")
      }
      InspectorToolComponents.rule
      control("callbacks", action: { screen.open(.callbacks) }) {
        InspectorToolComponents.row(t("callbacks"), icon: "chevron")
      }
      InspectorToolComponents.rule
      control("mapSettings", action: { screen.open(.viewport) }) {
        InspectorToolComponents.row(t("map_settings"), icon: "chevron")
      }
      InspectorToolComponents.rule
      control("timing", action: { screen.open(.timing) }) {
        InspectorToolComponents.row(t("timing_recovery"), icon: "chevron")
      }
    }.toolPanel()
    InspectorToolComponents.section(t("capabilities"))
    VStack(spacing: 0) {
      control("locationLab", action: { screen.open(.locationLab) }) {
        InspectorToolComponents.row(t("workbench_location"), hint: t("location_work_hint"), icon: "chevron")
      }
      InspectorToolComponents.rule
      control("mapDirectory", action: { screen.open(.mapDirectory) }) {
        InspectorToolComponents.row(t("workbench_map"), hint: t("map_work_hint"), icon: "chevron")
      }
    }.toolPanel()
    InspectorToolComponents.section(t("environment_diagnostics"))
    control("systems", action: { screen.open(.systems) }) {
      InspectorToolComponents.shortcut(t("systems"), t("systems_sub"), crs, art: "systems")
    }.padding(.top, 12)
    control("health", action: { screen.open(.health) }) {
      let last = screen.observed.last { $0.failure && $0.nativeCode == 505 }
      InspectorToolComponents.shortcut(
        t("health"), t("health_sub"),
        last != nil
          ? t("last505") + " · " + t("attempts")
          : t(screen.observed.isEmpty ? "none" : "see_history"), art: "diagnostic")
    }.padding(.top, 9)
    if owner.policy == nil || owner.coldTools {
      note(t(owner.policy == nil ? "about" : "cold_note"))
    }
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
    InspectorToolComponents.segments(
      ["15 s", "90 s"], index: screen.timeout == 15000 ? 0 : 1, ids: ["deadline", "deadline90"]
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
          Text(crs).font(InspectorToolComponents.serif(37)).tracking(-1.3)
        }
        Spacer()
        InspectorToolComponents.art("illus_systems").frame(width: 47, height: 47)
      }
      InspectorToolComponents.ruler
      Text(t("crs_hint")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvMuted))
    }.padding(17).toolPanel()
    if let policy = owner.policy {
      InspectorToolComponents.section(t("next_launch"))
      InspectorToolComponents.segments(
        ["GCJ-02", "BD-09LL"], index: policy.preferredSystem() == .gcj02 ? 0 : 1,
        ids: ["system", "systemBD"]
      ) {
        policy.selectSystem($0 == 0 ? .gcj02 : .bd09ll)
        screen.refreshValues()
      }
      note(t("next_hint"))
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
    control("openMap", action: { owner.projectMap(from: "systems") }) {
      InspectorToolComponents.action(t("map_open_select"), icon: "map")
    }
    .padding(.top, 12)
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
  @ViewBuilder private var health: some View {
    InspectorToolComponents.segments(
      [t("attempts"), t("access_tab")], index: showAccess ? 1 : 0,
      ids: ["attemptsTab", "accessTab"]
    ) { showAccess = $0 == 1 }
    if showAccess { access } else { history }
  }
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
