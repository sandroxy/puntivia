import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorLocationPage: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject var state: InspectorLocationServices
  private var t: InspectorText { screen.t }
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
      InspectorToolComponents.section(t("location_details"))
      VStack(spacing: 0) {
        InspectorToolComponents.row(t("device_floor"), value: fix.details.floor ?? t("field_absent"))
        InspectorToolComponents.rule
        InspectorToolComponents.row(t("capability_building"), hint: fix.details.buildingName ?? fix.details.buildingID ?? t("field_absent"))
        InspectorToolComponents.rule
        InspectorToolComponents.row(t("location_mock_risk"), value: extra.providerFields["mockProbability"] ?? t("field_absent"), hint: "mockProbability")
      }.toolPanel()
      Text(t("location_risk_hint")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.top, 8)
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
      fields("vendor_fields", extra.providerFields.filter { $0.key != "mockProbability" })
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
    if let error = state.componentError {
      InspectorToolComponents.receipt(error).padding(.top, 12)
    }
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
