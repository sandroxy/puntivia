import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorHistoryDetail: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let record: InspectorHistoryRecord
    let scroll: ScrollViewProxy
    @State private var saving = false
    @State private var receipt: InspectorRecordingArchive.SavedResult?
    @State private var savedRevision = 0
    @State private var mapProblem: LocationProblem?
    @State private var relations: [InspectorRequestEvidence]?
    @State private var reading = false
    @State private var captures = [String:InspectorCaptureLinks.Match]()
    @State private var lookupError: String?
    @State private var revision: Int?
    @State private var lookup: UUID?
    @State private var readError: String?
    private var accepted: Bool { record.category == "accepted" }
    private var t: InspectorText { screen.t }
    private var text: InspectorHistoryText { .init(t: t) }
    private var fields: [String: String] { record.fields }
    private var point: String? {
        guard let lon = fields["longitude"], let lat = fields["latitude"], fields["coordinateSystem"] != nil else {
            return nil
        }
        return lon + "," + lat
    }
    var body: some View {
        if !screen.owner.runtime.hasConsent {
            UI.row(t("history_consent"))
        } else {
            if let saved = screen.savedHistory {
                InspectorArchiveActions(screen:screen,saved:saved) {
                    savedRevision += 1
                }.id(saved.item.id)
            } else {
                HStack(spacing:8) {
                    VStack(alignment:.leading,spacing:6) {
                        Text(text.status(record))
                            .font(record.isRequest ? UI.font(23,.semibold) : Font(InspectorStyle.display(30,chinese:t.usesChineseLabels)))
                            .accessibilityIdentifier("puntivia.historyDetail")
                        Text(text.date(record.receivedAtMs,precise:true)).font(UI.font(13))
                            .monospacedDigit().foregroundColor(UI.color(.pvSub))
                    }.frame(maxWidth:.infinity,alignment:.leading)
                    Button { saving = true } label: {
                        HStack(spacing:5) {
                            Image(systemName:"archivebox").font(.system(size:16,weight:.medium))
                            Text(t("library_short")).font(UI.font(14,.semibold))
                        }.padding(.horizontal,12).frame(minHeight:48)
                            .modifier(InspectorButtonSurface(elevation:.navigation))
                    }.buttonStyle(InspectorPressStyle()).disabled(record.isRequest && relations?.first == nil)
                        .accessibilityLabel(t(record.isRequest ? "archive_save_request":"archive_save_receipt"))
                        .accessibilityIdentifier("puntivia.archiveSave")
                }.padding(.bottom,14).onAppear(perform:loadEvidence)
                    .onReceive(screen.owner.recording.$revision) { version in loadCaptures(version) }
                    .onDisappear { if !saving { receipt = nil } }
                    .sheet(isPresented:$saving) {
                        InspectorArchiveSheet(screen:screen,draft:.init(record,evidence:relations?.first,
                            interrupted:text.interrupted(record)),close:{ saving = false }) { result in
                                receipt = result
                                savedRevision += 1
                            }
                    }
            }
            InspectorArchiveLinks(screen:screen,record:record,confirmation:receipt,revision:savedRevision)
            if record.isRequest { request } else { observation }
            if let lookupError {
                note(t("capture_read_error")+" · "+lookupError,error:true)
                Button(t("retry")) { revision = nil; loadCaptures() }.frame(minHeight:44)
            }

            configuration
            rawFields(
                t("history_raw_snapshot"),
                record.fields.merging(["outcome": record.outcome, "recordID": record.id]) { _, new in new })
            if let saved = screen.savedHistory {
                InspectorArchiveRemoval(screen:screen,id:saved.item.id)
            } else if !screen.owner.history.extras(record.id).isEmpty {
                rawFields(
                    t("history_transient_extras"), screen.owner.history.extras(record.id),
                    hint: t("history_extras_hint"))
            }
        }
    }
    private func loadCaptures(_ version: Int? = nil) {
        let model = screen.owner.recording
        let expected = version ?? model.revision
        guard screen.owner.runtime.hasConsent, revision != expected else { return }
        let keys: Set<String> = record.isRequest ? [record.id] :
            Set((fields["requestIDs"] ?? "").split(separator:"\n").map(String.init))
        guard !keys.isEmpty else { return }
        let token = UUID(), receipt = record.isRequest ? nil : record.id
        lookup = token
        revision = expected
        lookupError = nil
        model.access({ try $0.associations(keys,receipt:receipt) }) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent, lookup == token else { return }
            switch result {
            case .success(let value): captures = value
            case .failure(let error):
                captures = [:]
                lookupError = error.localizedDescription
            }
        }
    }
    private func loadEvidence() {
        guard !reading, relations == nil, screen.owner.runtime.hasConsent else { return }
        readError = nil
        reading = true
        screen.owner.history.evidence(record,link:screen.historyLink) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent else { return }
            reading = false
            switch result {
            case .success(let value): relations = value
            case .failure(let error): readError = InspectorHistory.describe(error)
            }
        }
    }
    @ViewBuilder private var evidence: some View {
        if let relations {
            if record.isRequest, let detail = relations.first {
                InspectorRequestContext(t:t,evidence:detail,animate:true) { matching in
                    screen.openRequestHistory(detail,matching:matching)
                }
            } else if !record.isRequest {
                InspectorReceiptParents(t:t,record:record,parents:relations,captures:captures,
                    tasks:screen.owner.backgroundTask.runs,
                    canReturn:{ screen.historyParent($0) != nil }) { parent in
                    screen.openHistory(parent.request,link:parent.link)
                }
            }
        } else if let readError {
            note(t("history_storage_failed")+" · "+readError,error:true)
            Button(t("history_refresh"),action:loadEvidence).frame(minHeight:44)
        } else {
            note(t("history_loading"))
        }
    }
    @ViewBuilder private var observation: some View {
        if record.category != "accepted" {
            UI.row(t("history_reason"), hint: text.reason(record)).toolPanel().padding(.bottom, 12)
        }
        if fields["snapshotVersion"] == nil { note(t("history_legacy_hint")) }
        if !accepted { times }
        if screen.savedHistory == nil && record.category == "error" { evidence }
        position
        if screen.savedHistory == nil && record.category != "error" { evidence }
        UI.section(t("history_observations"))
        facts(observationFacts)
        if fields["provider.mockProbability"] != nil { note(t("location_risk_hint")) }
        if accepted { times }
    }
    @ViewBuilder private var position: some View {
        UI.section(t("history_position"))
        VStack(spacing: 0) {
            if let address = fields["address"], !address.isEmpty {
                UI.row(address)
                UI.rule
            }
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 6) {
                    // Keep each coordinate intact when the copy target leaves room for only one per line.
                    Text(point?.replacingOccurrences(of: ",", with: ", ") ?? t("history_no_coordinate"))
                        .font(point == nil ? UI.font(14) : Font(InspectorStyle.monospaced(18, .medium)))
                        .textSelection(.enabled)
                        .accessibilityIdentifier("puntivia.historyPosition")
                    if let system = fields["coordinateSystem"] {
                        Text(InspectorCoordinateText.systemName(system)).font(UI.font(12)).foregroundColor(
                            UI.color(.pvSub)).accessibilityIdentifier("puntivia.historyPositionSystem")
                    }
                }.frame(maxWidth: .infinity, alignment: .leading)
                if let point {
                    Button {
                        UIPasteboard.general.string = point
                        screen.notification.show(t("copied"), kind: .success)
                    } label: {
                        Image(systemName: "doc.on.doc").font(.system(size: 17)).frame(width: 48, height: 48)
                    }
                    .accessibilityLabel(t("history_copy")).accessibilityIdentifier("puntivia.historyCopy")
                }
            }.padding(.vertical, 12)
            if (try? record.coordinate()) != nil {
                UI.rule
                Button {
                    do {
                        try screen.owner.mapScreen.showHistory(record)
                        mapProblem = nil
                    } catch let error as LocationProblem { mapProblem = error } catch {
                        mapProblem = LocationProblem("historyDisplayFailed", stage: "history")
                    }
                } label: {
                    UI.command(t("show_on_map"), icon: "map")
                }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyShowMap")
            }
        }.modifier(InspectorPositionSurface(hasPoint: point != nil))
        if let mapProblem { note(t("history_map_unavailable") + " · " + t.problem(mapProblem), error: true) }
    }
    @ViewBuilder private var times: some View {
        UI.section(t("history_times"))
        facts(
            [
                ("history_sampled", time(fields["sampledAtMs"])),
                ("history_received", text.date(record.receivedAtMs, precise: true)),
            ] + delta)
        if !delta.isEmpty { note(t("history_delta_hint")) }
    }
    private var observationFacts: [(String, String)] {
        var result = [
            ("history_accuracy", text.accuracy(record) ?? t("field_absent")), ("source", text.source(fields["source"])),
            ("history_permission", permission),
        ]
        for (key, label, unit, decimals) in [
            ("altitudeMeters", "altitude", " m", 1), ("speedMetersPerSecond", "speed", " m/s", 1),
            ("courseDegrees", "course", "°", 0), ("satellites", "satellites", "", 0),
        ] where fields[key] != nil {
            result.append((label, text.number(record, key, unit: unit, decimals: decimals)))
        }
        if let environment = fields["environment"], environment != "unknown" {
            result.append(
                (
                    "environment",
                    t(
                        environment == "indoor"
                            ? "indoor" : environment == "outdoor" ? "history_outdoor" : "undetermined")
                ))
        }
        if let building = fields["buildingName"] ?? fields["buildingID"] {
            result.append(("capability_building", building))
        }
        if let floor = fields["floor"] { result.append(("floor", floor)) }
        if let indoor = fields["indoorState"] { result.append(("history_indoor_state", t(indoor))) }
        if let risk = fields["provider.mockProbability"] { result.append(("location_mock_risk", risk)) }
        return result
    }
    private var permission: String {
        switch fields["permission"]?.lowercased() {
        case "precise": return t("precise")
        case "approximate", "reduced": return t("approx")
        case "denied": return t("denied")
        default: return t("field_absent")
        }
    }
    private var delta: [(String, String)] {
        guard let sampled = fields["sampledAtMs"].flatMap(Int64.init) else { return [] }
        return [
            ("history_delta", String(format: "%.3f s", locale: t.locale, Double(record.receivedAtMs - sampled) / 1000))
        ]
    }
    @ViewBuilder private var request: some View {
        let snapshot = screen.savedHistory?.item.saved
        if snapshot?.interrupted ?? text.interrupted(record) { note(t("history_interrupted_hint")) }
        if snapshot == nil { evidence }
        if fields["profile"] == "watch", let current = relations?.first {
            InspectorTrackReview(screen:screen,evidence:current,scope:.init(requestStart:record.receivedAtMs,t:t)) { result in
                receipt = result
                savedRevision += 1
            }.id(record.id)
            InspectorCaptureContext(screen:screen,request:record.id,match:captures[record.id])
        }
        let state: String? = snapshot.map { $0.ongoing ? t("archive_open_at_save") : text.status(record) }
        UI.section(t("history_request_state"),aside:state)
        facts([
            ("configuration_scope", t(fields["profile"] == "single" ? "profile_once" : "profile_watch")),
            ("history_request_start", time(fields["startedAtMs"])),
            (
                "history_first_fix",
                fields["deliveredCount"] == "0" ? t("history_no_accepted") : time(fields["firstAcceptedAtMs"])
            ),
            ("history_request_end", snapshot?.ongoing == true ? t("archive_open_at_save") : fields["endedAtMs"] == nil && !text.interrupted(record)
                && ["waiting","active"].contains(record.outcome) ? t("request_ongoing") : time(fields["endedAtMs"])),
            ("history_callbacks_count", fields["callbackCount"] ?? t("history_not_recorded")),
            ("history_delivered_count", fields["deliveredCount"] ?? t("history_not_recorded")),
        ])
        if let code = fields["errorCode"] {
            note(t.eventName(code) + (fields["nativeCode"].map { " · " + $0 } ?? ""), error: true)
        }
        if let saved = screen.savedHistory {
            UI.section(t("archive_events"))
            if !saved.shared.isEmpty { note(t("archive_shared")) }
            if saved.events.isEmpty { note(t("archive_events_empty")) }
            else {
                InspectorRequestRuns(screen:screen,runs:InspectorServiceRun.group(record,peers:[],events:saved.events),
                                     scope:screen.historyLink,scroll:scroll)
            }
        } else if let evidence = relations?.first {
            UI.section(t("run_section"))
            InspectorRequestRuns(screen:screen,runs:evidence.runs,scope:evidence.link,scroll:scroll)
        }
    }

    @ViewBuilder private var configuration: some View {
        UI.section(t("history_actual"))
        note(t("history_config_hint"))
        if let system = fields["configurationSystem"] {
            UI.row(t("crs_label"), value: InspectorCoordinateText.systemName(system)).toolPanel().padding(.bottom, 10)
        }
        let keys = Set(record.actual.keys).union(record.arguments.keys).sorted()
        if keys.isEmpty {
            UI.row(t("history_not_recorded")).toolPanel()
        } else {
            // A group-level identifier propagates to the expanded rows and masks their individual keys.
            DisclosureGroup {
                ForEach(keys, id: \.self) { key in
                    let option = BaiduLocationSettings.Option(rawValue: key)
                    let names = InspectorParameterText(t: t)
                    let actual = record.actual[key]
                    let submitted = record.arguments[key]
                    let title = option.map(names.label) ?? key
                    let value = option.map { names.value($0, actual) } ?? actual ?? t("history_not_readback")
                    let hint =
                        submitted != nil && submitted != actual
                        ? t("history_submitted_value") + " · "
                            + (option.map { names.value($0, submitted) } ?? submitted!) : nil
                    UI.row(title, value: value, hint: hint)
                        .accessibilityElement(children: .ignore).accessibilityLabel(title).accessibilityValue(value)
                        .accessibilityIdentifier("puntivia.historyConfiguration." + key)
                    if key != keys.last { UI.rule }
                }
            } label: {
                Text(t("history_actual") + " (\(keys.count))")
                    .accessibilityIdentifier("puntivia.historyConfigurationDisclosure")
            }.font(UI.font(14, .medium)).padding(14).toolPanel()
        }
    }
    private func rawFields(_ title: String, _ values: [String: String], hint: String? = nil) -> some View {
        DisclosureGroup {
            if let hint { note(hint) }
            ForEach(values.keys.sorted(), id: \.self) { key in
                VStack(alignment: .leading, spacing: 5) {
                    Text(key).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                    Text(values[key] ?? "").font(UI.font(13)).textSelection(.enabled)
                        .accessibilityIdentifier("puntivia.historyRaw." + key)
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 10)
                if key != values.keys.sorted().last { UI.separator(inset: 0) }
            }
        } label: {
            Text(title).accessibilityIdentifier("puntivia.historyRawDisclosure." + title)
        }.font(UI.font(14, .medium)).padding(14).toolPanel().padding(.top, 12)
    }
    private func time(_ value: String?) -> String {
        value.flatMap(Int64.init).map { text.date($0, precise: true) } ?? t("history_not_recorded")
    }
    private func note(_ message: String, error: Bool = false) -> some View {
        Text(message).font(UI.font(12)).foregroundColor(UI.color(error ? .pvBad : .pvSub)).fixedSize(
            horizontal: false, vertical: true
        ).padding(.vertical, 8)
    }
    private func facts(_ items: [(String, String)]) -> some View {
        VStack(spacing: 0) {
            ForEach(Array(items.enumerated()), id: \.offset) { index, item in
                UI.fact(t(item.0), value: item.1)
                if index + 1 < items.count { UI.rule }
            }
        }.toolPanel()
    }
}

private struct InspectorPositionSurface: ViewModifier {
    let hasPoint: Bool
    @ViewBuilder func body(content: Content) -> some View {
        if hasPoint { content.inspectorReadingFace() } else { content.toolPanel() }
    }
}
