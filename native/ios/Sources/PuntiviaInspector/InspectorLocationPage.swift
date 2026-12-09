import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorLocationPage: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject var state: InspectorLocationServices
  private var t: InspectorText { screen.t }
  private func action(_ key: String, id: String? = nil, _ operation: @escaping () throws -> Void)
    -> some View
  {
    Button {
      state.perform(operation)
    } label: {
      InspectorToolComponents.command(t(key))
    }
    .buttonStyle(InspectorRowStyle())
    .accessibilityIdentifier("puntivia." + (id ?? key))
  }
  private func fields(_ key: String, _ data: [String: String]) -> some View {
    VStack(alignment: .leading, spacing: 0) {
      InspectorToolComponents.section(t(key))
      VStack(spacing: 0) {
        if data.isEmpty { InspectorToolComponents.row(t("field_absent")) }
        ForEach(data.keys.sorted(), id: \.self) { name in
          InspectorToolComponents.row(name, hint: data[name])
        }
      }.toolPanel()
    }
  }
  var body: some View {
    VStack(alignment: .leading, spacing: 0) {
      switch screen.page {
      case .attached: attached
      case .diagnostics: diagnostics
      case .components: components
      default: EmptyView()
      }
    }
  }
  @ViewBuilder private var attached: some View {
    InspectorToolComponents.section(t("latest_map_sample"))
    if let fix = state.fix {
      let extra = fix.details.supplement
      InspectorToolComponents.row(
        t.point(fix.coordinate),
        hint: t.clock(Date(timeIntervalSince1970: Double(fix.receivedAtMs) / 1000))
      )
      .toolPanel().accessibilityIdentifier("puntivia.attachedSample")
      Text(t("sample_attached_hint")).font(InspectorToolComponents.font(12)).padding(.top, 8)
      fields("attached_address", extra.address)
      if let description = fix.details.locationDescription {
        Text(description).font(InspectorToolComponents.font(12))
      }
      fields("attached_region", extra.region)
      InspectorToolComponents.section(t("attached_places"))
      VStack(spacing: 0) {
        if extra.places.isEmpty { InspectorToolComponents.row(t("field_absent")) }
        ForEach(extra.places.indices, id: \.self) { index in
          let place = extra.places[index]
          InspectorToolComponents.row(
            place.name ?? t("field_absent"),
            hint: [place.id, place.tags, place.address].compactMap { $0 }.joined(separator: " · "))
        }
      }.toolPanel()
      fields("vendor_fields", extra.providerFields)
      fields("vendor_extras", extra.extras)
    } else {
      InspectorToolComponents.row(t("no_fix")).toolPanel()
    }
  }
  @ViewBuilder private var components: some View {
    VStack(spacing: 0) {
      InspectorToolComponents.row(t("component_build"), value: "BMKLocationKit 2.1.4")
      InspectorToolComponents.rule
      InspectorToolComponents.row(t("version_read"), value: state.version ?? t("field_absent"))
    }.toolPanel().onAppear { state.readVersion() }
    if let error = state.diagnosticError {
      InspectorToolComponents.receipt(error).padding(.top, 12)
    }
  }
  @ViewBuilder private var diagnostics: some View {
    InspectorToolComponents.section(t("diagnostic_state"))
    InspectorToolComponents.row(
        t(state.watch == nil ? "diagnostic_paused" : "diagnostic_observing"),
        hint: state.diagnosticError)
      .padding(.trailing, 44)
      .overlay(alignment: .trailing) {
      InspectorObjectRow<EmptyView>.action("refresh", title: t("sample_refresh"), id: "diagnostic.retry") {
        state.releaseForeground()
        state.startDiagnostics(retry: true)
      }
    }.toolPanel().accessibilityIdentifier("puntivia.diagnosticState")
    if !screen.owner.ready {
      Button(action: screen.owner.accessAction) { InspectorToolComponents.action(t("access_tab")) }
        .padding(.top, 12)
    }
    InspectorToolComponents.section(t("diagnostic_sample"))
    VStack(spacing: 0) {
      if let fix = state.fix {
        InspectorToolComponents.row(t("coord_input"), hint: t.point(fix.coordinate))
        InspectorToolComponents.rule
        InspectorToolComponents.row(t("accuracy"), value: t.accuracy(fix))
        InspectorToolComponents.rule
        InspectorToolComponents.row(
          t("source"), value: t("location_source_" + fix.details.source.rawValue))
        InspectorToolComponents.rule
        InspectorToolComponents.row(
          t("sampled"),
          value: fix.sampledAtMs.map { t.clock(Date(timeIntervalSince1970: Double($0) / 1000)) }
            ?? t("field_absent"))
        InspectorToolComponents.rule
        InspectorToolComponents.row(
          t("received"),
          value: t.clock(Date(timeIntervalSince1970: Double(fix.receivedAtMs) / 1000)))
      } else {
        InspectorToolComponents.row(t("no_fix"))
      }
    }.toolPanel().accessibilityIdentifier("puntivia.diagnosticSample")
    InspectorToolComponents.section(t("diagnostic_network"))
    VStack(spacing: 0) {
      InspectorToolComponents.row(t("diagnostic_raw_state"), value: state.networkValue ?? t("field_absent"))
      InspectorToolComponents.rule
      InspectorToolComponents.row(t("received"), value: state.networkAt.map(t.clock) ?? t("field_absent"))
    }.toolPanel()
    InspectorToolComponents.section(t("diagnostic_indoor"))
    VStack(spacing: 0) {
      InspectorToolComponents.row(
        t("indoor_mode"),
        value: t(
          screen.owner.runtime.indoorRequested
            ? "indoorRequested" : screen.owner.runtime.indoorAvailability))
      InspectorToolComponents.rule
      InspectorToolComponents.row(
        t("device_floor"), value: state.fix?.details.floor ?? t("field_absent"))
      InspectorToolComponents.rule
      InspectorToolComponents.row(
        t("capability_building"),
        hint: state.fix?.details.buildingName ?? state.fix?.details.buildingID ?? t("field_absent"))
    }.toolPanel()
    InspectorToolComponents.section(t("diagnostic_risk"))
    InspectorToolComponents.row(
      t("diagnostic_mock"),
      value: state.fix?.details.supplement.providerFields["mockProbability"] ?? t("field_absent"),
      hint: "mockProbability"
    ).toolPanel()
    Text(t("diagnostic_risk_hint")).font(InspectorToolComponents.font(12))
      .foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.top, 8)
  }

}
@MainActor struct InspectorTemporaryPrecision: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject var state: InspectorLocationServices
  var body: some View {
    VStack(alignment: .leading, spacing: 8) {
      Button {
        state.precision()
      } label: {
        InspectorToolComponents.command(screen.t("precision_temporary"), icon: "target")
      }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.precision_temporary")
        .toolPanel()
      if let result = state.events.first {
        Text(result).font(InspectorToolComponents.font(12)).foregroundColor(
          InspectorToolComponents.color(.pvSub))
      }
    }
  }
}
