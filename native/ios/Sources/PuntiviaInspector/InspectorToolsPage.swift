import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorToolsPage: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject private var updates: ToolUpdates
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
    case .home: return t("tools_title")
    case .settings: return t("settings_title")
    case .field:
      let field = owner.configurationEditor.field.metadata
      return t.usesChineseLabels ? field.chinese : field.english
    default: return t(screen.page.rawValue)
    }
  }
  private var backLabel: String {
    if screen.backToMap { return t("map") }
    switch screen.page {
    case .home: return t("return_host")
    case .field: return t("edit_setting")
    case .catalog: return t("settings_title")
    case .snapshot: return t("profile_back")
    default: return t("tools")
    }
  }
  var body: some View {
    ScrollView {
      VStack(alignment: .leading, spacing: 0) {
        HStack {
          if screen.page == .home, owner.policy != nil {
            HStack(spacing: 6) {
              Image("pv_brandmark", bundle: .module).renderingMode(.template).resizable()
                .scaledToFit().foregroundColor(InspectorToolComponents.color(.pvAccent)).frame(width: 22, height: 22)
              Text("Puntivia").font(InspectorToolComponents.serif(26, italic: true)).tracking(-1)
            }.accessibilityLabel("Puntivia")
          } else {
            Button {
              if screen.page == .home { owner.leaveInspector() } else { screen.back() }
            } label: {
              HStack(spacing: 4) {
                InspectorToolComponents.icon("back", 17)
                Text(backLabel).font(InspectorToolComponents.font(13))
              }
              .foregroundColor(InspectorToolComponents.color(.pvSub)).frame(minHeight: 44)
            }.accessibilityIdentifier("puntivia.back")
          }
          Spacer()
          Text(
            t(owner.policy == nil ? "host_session" : owner.coldTools ? "cold_session" : "session")
          ).font(InspectorToolComponents.font(10.5, .medium))
            .padding(.horizontal, 8).padding(.vertical, 6).toolPanel(.pvCanvas, radius: 16)
        }.frame(minHeight: 39)
        Text(title)
          .font(InspectorToolComponents.font(t.usesChineseLabels ? 32 : 29, .bold)).tracking(-1.4)
          .padding(.top, 18).padding(.bottom, [.settings, .field].contains(screen.page) ? 4 : 18).accessibilityAddTraits(.isHeader)
        switch screen.page {
        case .home: home
        case .requests: requests
        case .systems: systems
        case .health: health
        case .mapLab, .mapSearch, .routes, .offline: InspectorMapLabPage(screen: screen, state: screen.mapTools)
        case .attached, .queries, .fences, .services: InspectorLocationPage(screen: screen, state: screen.locationTools)
        default: InspectorConfigurationPage(screen: screen, editor: owner.configurationEditor)
        }
      }.padding(.horizontal, 21).padding(.top, 7).padding(.bottom, 98)
    }.frame(maxWidth: .infinity).background(InspectorToolComponents.color(.pvCanvas)).foregroundColor(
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
      InspectorToolComponents.hero(t("requests"), seconds: first, caption: t("latest_first"))
    }
    InspectorToolComponents.section(t("observations"))
    VStack(spacing: 0) {
      control("settings", action: { screen.open(.settings) }) {
        InspectorToolComponents.row(t("settings_title"), hint: "iOS · BMKLocationKit 2.1.4", icon: "chevron")
      }
      InspectorToolComponents.rule
      control("callbacks", action: { screen.open(.callbacks) }) {
        InspectorToolComponents.row(t("callbacks"), icon: "chevron")
      }
    }.toolPanel()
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
    InspectorToolComponents.section(t("location_capabilities"))
    VStack(spacing: 0) {
      ForEach([InspectorToolsScreen.Page.attached, .queries, .fences, .services], id: \.self) { page in
        if page != .attached { InspectorToolComponents.rule }
        control(page.rawValue, action: { screen.open(page) }) {
          InspectorToolComponents.row(t(page.rawValue), icon: "chevron")
        }
      }
    }.toolPanel()
    InspectorToolComponents.section(t("maps_section"))
    VStack(spacing: 0) {
      ForEach([InspectorToolsScreen.Page.mapLab, .mapSearch, .routes, .offline], id: \.self) { page in
        if page != .mapLab { InspectorToolComponents.rule }
        control(page.rawValue, action: { screen.open(page) }) {
          InspectorToolComponents.row(t(page.rawValue), icon: "chevron")
        }
      }
    }.toolPanel()
    if owner.policy == nil || owner.coldTools {
      note(t(owner.policy == nil ? "about" : "cold_note"))
    }
  }
  @ViewBuilder private var requests: some View {
    InspectorToolComponents.hero(
      t("current_test"),
      seconds: screen.firstFixSeconds.map { String(format: "%.2f", locale: t.locale, $0) } ?? "—",
      caption: screen.problem.map(t.problem) ?? t(screen.status), crs: crs
    )
    .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.information")
    .accessibilityValue(
      (screen.problem.map(t.problem) ?? t(screen.status)) + "\n" + t.sample(screen.sample))
    InspectorToolComponents.section(t("deadline"))
    InspectorToolComponents.segments(
      ["15 s", "90 s"], index: screen.timeout == 15000 ? 0 : 1, ids: ["deadline", "deadline90"]
    ) { screen.setDeadline($0 == 0 ? 15000 : 90000) }
    VStack(spacing: 0) {
      control("snapshot", action: { screen.open(.snapshot) }) { InspectorToolComponents.row(t("snapshot"), icon: "chevron") }
      InspectorToolComponents.rule
      control("settings", action: { screen.open(.settings) }) { InspectorToolComponents.row(t("settings_title"), icon: "chevron") }
    }.toolPanel().padding(.top, 12)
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
          Text(t("session")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvMuted))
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
    control("openMap", action: screen.showMap) { InspectorToolComponents.action(t("map_open_select"), icon: "map") }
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
          get: policy.coldLaunchScheduled,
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
