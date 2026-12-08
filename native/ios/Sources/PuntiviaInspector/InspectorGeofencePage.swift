import SwiftUI

@MainActor struct InspectorGeofencePage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorGeofences
    @ObservedObject var journal: InspectorFenceJournal
    @State private var event: InspectorFenceEvent?
    @State private var eventLimit = 30
    private var t: InspectorText { screen.t }
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if screen.page == .fences { home }
            else if screen.page == .fenceRecord, let record = screen.fenceRecord {
                if let error = journal.error { UI.row(t("fence_record_error"), hint: error).toolPanel() }
                else if let selected = journal.selected, selected.id == record.id { detail(selected) }
                else { UI.row(t(journal.loading ? "history_loading" : "fence_record_expired")).toolPanel() }
            }
            else {
                if let id = screen.fenceID, let region = state.regions.first(where: { $0.id == id }) { regionInfo(region) }
                records
            }
        }.onAppear {
            state.reload()
            journal.select(region: screen.fenceID, record: screen.fenceRecord?.id)
        }.sheet(item: $event) { value in
            InspectorSheet(t: t, title: t("fence_event_detail"), close: { event = nil }) {
                UI.row(eventTitle(value), hint: clock(value.received)); UI.separator(inset: 0)
                if let problem = value.problem { UI.row(t("fence_error"), hint: problem); UI.separator(inset: 0) }
                if let time = value.providerTime { UI.row(t("fence_provider_time"), hint: clock(Int64(time * 1000))); UI.separator(inset: 0) }
                UI.row(t("fence_trigger_location"), hint: t("fence_no_trigger"))
                evidence(value.evidence)
                if let reason = value.evidence["reason"] { UI.separator(inset: 0); UI.row(t("fence_reason"), hint: endReason(reason)) }
                if let status = value.nativeStatus { UI.separator(inset: 0); UI.row(t("fence_native_status"), value: String(status)) }
                if let id = value.nativeID { UI.separator(inset: 0); UI.row(t("fence_native_id"), hint: id) }
                UI.separator(inset: 0); UI.row(t("fence_session"), hint: value.session)
            }
        }
    }
    private var home: some View {
        VStack(alignment: .leading, spacing: 0) {
            UI.row(t(state.statusTitle), value: String(format: t("fence_selected"), state.selected.count), hint: t("fence_lifetime")).toolPanel().accessibilityIdentifier("puntivia.fenceState")
            if let error = state.error ?? journal.error { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvDestructive)).padding(.top, 10) }
            Button { screen.open(.fenceRecords) } label: { UI.row(t("fence_records"), icon: "chevron") }
                .buttonStyle(InspectorRowStyle()).toolPanel().padding(.top, 14).accessibilityIdentifier("puntivia.fenceRecords")
            UI.section(t("fence_regions"), aside: String(state.regions.count))
            if state.regions.isEmpty {
                UI.row(t("fence_empty"), hint: t("fence_empty_hint")).toolPanel()
            } else {
                VStack(spacing: 0) {
                    ForEach(state.regions) { region in
                        HStack(spacing: 0) {
                            Button {
                                if state.selected.contains(region.id) { state.selected.remove(region.id) } else { state.selected.insert(region.id) }
                            } label: {
                                Image(systemName: state.selected.contains(region.id) ? "checkmark.circle.fill" : "circle")
                                    .font(UI.font(22)).foregroundColor(.accentColor)
                                    .frame(width: 44).frame(maxHeight: .infinity).contentShape(Rectangle())
                            }.buttonStyle(InspectorRowStyle()).disabled(state.running)
                            .accessibilityIdentifier("puntivia.fenceSelection." + region.id)
                            .accessibilityLabel(String(format: t("fence_select_region"), region.name))
                            .accessibilityValue(state.selected.contains(region.id) ? "selected" : "unselected")
                            Button { screen.openFence(.fenceDetail, id: region.id) } label: {
                                UI.row(region.name, value: state.states[region.id].map(t.callAsFunction) ?? "", hint: summary(region), icon: "chevron")
                            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.fenceRegion." + region.id)
                        }.fixedSize(horizontal: false, vertical: true)
                        if region.id != state.regions.last?.id { UI.rule }
                    }
                }.toolPanel()
            }
            if !state.regions.isEmpty { Text(t(state.running ? "fence_selection_locked" : "fence_select_hint")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.top, 10) }
            Text(t("fence_background_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 14)
            if !state.locationEvidence.isEmpty {
                VStack(spacing: 0) { evidence(state.locationEvidence) }.toolPanel().padding(.top, 14)
            }
        }
    }
    @ViewBuilder private func evidence(_ fields: [String: String]) -> some View {
        if fields["observationReceivedAt"] != nil {
            UI.row(t("fence_location_observation"), hint: t("fence_observation_independent"))
            if fields["observationCoordinate"] != nil { UI.rule; UI.row(t("coordinate_source_system"), value: t("fence_unspecified_crs")) }
        }
        ForEach([("observationCoordinate", "edit_coordinates"), ("observationAccuracyMeters", "fence_sample_accuracy"),
                 ("observationSampledAt", "fence_sample_time"), ("observationReceivedAt", "fence_observation_received"),
                 ("observationError", "fence_error"), ("nativeCoordinateSystem", "fence_native_crs"),
                 ("nativeGeometry", "fence_geometry_readback"), ("nativeRadiusMeters", "circle_radius")], id: \.0) { key, title in
            if let raw = fields[key] {
                UI.rule
                UI.row(t(title), hint: evidenceValue(raw, key: key)).accessibilityIdentifier("puntivia.fenceEvidence." + key)
            }
        }
    }
    private func evidenceValue(_ raw: String, key: String) -> String {
        if key == "nativeCoordinateSystem" { return InspectorCoordinateText.systemName(raw) }
        if ["observationSampledAt", "observationReceivedAt"].contains(key), let time = Double(raw), time.isFinite { return clock(Int64(time * 1000)) }
        if ["observationAccuracyMeters", "nativeRadiusMeters"].contains(key), let value = Double(raw), value.isFinite {
            return String(format: "%.1f", locale: t.locale, value)
        }
        if ["observationCoordinate", "nativeGeometry"].contains(key) {
            return raw.components(separatedBy: "\n").map { line in
                let pair = line.split(separator: ",").compactMap { Double($0) }
                guard pair.count == 2, pair.allSatisfy(\.isFinite) else { return line }
                return String(format: "%.8f,%.8f", locale: Locale(identifier: "en_US_POSIX"), pair[0], pair[1])
            }.joined(separator: "\n")
        }
        return raw
    }
    private func summary(_ region: InspectorFenceRegion) -> String {
        var lines = [t(region.source) + " · " + t(region.kind == 3 ? "circle_shape" : "polygon_shape") + (region.radiusMeters.map { " · " + String(format: "%g m", $0) } ?? "")]
        if let event = state.latest[region.id] { lines.append(clock(event.received) + " " + eventTitle(event)) }
        else { lines.append(t("fence_no_events")) }
        let count = state.burst(region.id)
        if count >= 4 { lines.append(String(format: t("fence_burst"), count)) }
        return lines.joined(separator: "\n")
    }
    private var records: some View {
        VStack(alignment: .leading, spacing: 0) {
            if screen.page != .fenceRecords { UI.section(t("fence_records")) }
            if let error = journal.error { UI.row(t("fence_record_error"), hint: error).toolPanel() }
            else if journal.rows.isEmpty { UI.row(t(journal.loading ? "history_loading" : "fence_history_empty")).toolPanel() }
            else {
                VStack(spacing: 0) {
                    ForEach(journal.rows) { record in
                        Button { screen.openFenceRecord(record) } label: {
                            UI.row(recordName(record) + " · " + title(record), hint: times(record), icon: "chevron")
                        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.fenceRecord." + record.id)
                        if record.id != journal.rows.last?.id { UI.rule }
                    }
                }.toolPanel()
            }
            HStack {
                if journal.canPrevious { Button(t("history_previous")) { journal.move(-1) }.padding(.vertical, 12) }
                Spacer()
                if journal.more { Button(t("history_next")) { journal.move(1) }.padding(.vertical, 12) }
            }
            Text(t("fence_storage_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 10)
        }
    }
    private func regionInfo(_ region: InspectorFenceRegion, historical: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            UI.section(t(historical ? "fence_range_at_time" : "fence_range"))
            VStack(spacing: 0) {
                UI.row(region.name, value: t(region.kind == 3 ? "circle_shape" : "polygon_shape"))
                if let radius = region.radiusMeters { UI.rule; UI.row(t("circle_radius"), value: String(format: "%g", radius)) }
                UI.rule; UI.row(t("fence_rules"), hint: t("fence_rule"))
                if let point = region.points.first { UI.rule; UI.row(t("coordinate_source_system"), value: InspectorCoordinateText.systemName(point.system)); UI.rule; UI.row(t("edit_coordinates"), hint: region.points.map { String(format: "%.7f,%.7f", $0.longitude, $0.latitude) }.joined(separator: "\n")) }
            }.toolPanel().accessibilityIdentifier("puntivia.fenceRange")
        }
    }
    private func detail(_ record: InspectorFenceRecord) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            UI.row(recordName(record) + " · " + title(record), hint: times(record)).toolPanel()
            if record.duration != nil || record.observationDuration != nil { Text(t("fence_time_basis")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 10) }
            if let id = record.region, let region = journal.snapshots[record.session + ":" + id] { regionInfo(region, historical: true) }
            UI.section(t("fence_events"))
            VStack(spacing: 0) {
                ForEach(Array(journal.details.prefix(eventLimit))) { value in
                    Button { event = value } label: { UI.row(clock(value.received) + " " + eventTitle(value), hint: value.problem, icon: "chevron") }
                        .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.fenceEvent." + value.id)
                    if value.id != journal.details.prefix(eventLimit).last?.id { UI.rule }
                }
            }.toolPanel()
            if journal.details.count > eventLimit { Button(t("places_more")) { eventLimit += 30 }.padding(.top, 12) }
        }
    }
    private func recordName(_ record: InspectorFenceRecord) -> String {
        record.region.flatMap { journal.snapshots[record.session + ":" + $0]?.name } ?? t("fence_monitor")
    }
    private func title(_ record: InspectorFenceRecord) -> String {
        if record.status == "left" { return record.duration.map { String(format: t("fence_duration"), duration($0)) } ?? t("fence_left") }
        return t(["outside":"fence_observed_outside", "inside":"fence_inside", "interrupted":"fence_interrupted", "stopped":"fence_completed", "start":"fence_start", "stop":"fence_completed", "registered":"fence_registered", "failed":"fence_error"][record.status] ?? "fence_unknown")
    }
    private func times(_ record: InspectorFenceRecord) -> String {
        let start = clock(record.started)
        if ["inside", "left", "stopped", "interrupted"].contains(record.status), record.region != nil {
            let beginning = String(format: t(record.arrivalKnown ? "fence_enter_time" : "fence_observed_time"), start)
            var lines = [beginning]
            if let ended = record.ended {
                if record.observationEnded == nil { lines = [] }
                lines.append(String(format: t("fence_exit_time"), clock(ended)))
            } else if record.status == "stopped" {
                lines.append(String(format: t("fence_stop_time"), clock(record.updated)))
            } else if record.status == "interrupted" {
                lines.append(String(format: t("fence_interruption_time"), clock(record.updated), endReason(record.endReason)))
            } else { lines.append(t("fence_waiting_exit")) }
            if record.duration == nil, let observed = record.observationDuration {
                lines.append(String(format: t("fence_observation_duration"), duration(observed)))
            }
            return lines.joined(separator: "\n")
        }
        return start
    }
    private func endReason(_ reason: String?) -> String {
        t(["manualStop":"fence_manual_stop", "hostClosed":"fence_host_closed", "consentWithdrawn":"fence_consent_withdrawn",
           "providerFailure":"fence_error", "processEnded":"fence_process_ended"][reason ?? ""] ?? "fence_interrupted")
    }

    private func clock(_ ms: Int64) -> String {
        let formatter = DateFormatter(); formatter.locale = t.locale; formatter.dateFormat = "MM-dd HH:mm:ss"
        return formatter.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }
    private func duration(_ ms: Int64) -> String {
        if ms < 0 { return t("fence_duration_unknown") }; if ms < 1000 { return t("fence_less_second") }
        let seconds = Int(ms / 1000)
        return seconds < 60 ? String(format: t("fence_seconds"), seconds) : String(format: t("fence_minutes"), seconds / 60, seconds % 60)
    }
    private func eventTitle(_ event: InspectorFenceEvent) -> String {
        if let id = event.region, let region = journal.snapshots[event.session + ":" + id] ?? state.regions.first(where: { $0.id == id }),
           let key = ["enter":"fence_enter_region", "exit":"fence_exit_region", "initialInside":"fence_initial_inside_region", "initialOutside":"fence_initial_outside_region", "stay":"fence_stay_region"][event.kind] {
            return String(format: t(key), region.name)
        }
        return t(["enter":"fence_enter", "exit":"fence_exit", "initialInside":"fence_first_inside", "initialOutside":"fence_initial_outside", "stay":"fence_stay", "registered":"fence_registered", "failed":"fence_error", "interrupted":"fence_interrupted", "start":"fence_start_event", "stop":"fence_stop_event"][event.kind] ?? "fence_unknown_event")
    }

}

@MainActor struct InspectorGeofenceActions: View {
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorGeofences
    var body: some View {
        InspectorNavigationActions(t: screen.t,
            primary: InspectorPageAction(id: "fenceToggle", title: screen.t(state.running ? "fence_stop" : "fence_start"), enabled: state.running || !state.selected.isEmpty, perform: { if state.running { state.stop() } else { state.start() } }),
            secondary: [])
    }
}
