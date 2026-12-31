import SwiftUI
import SQLite3

@MainActor struct InspectorArchiveSheet: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let draft: InspectorSavedHistory.Draft
    let close: () -> Void
    @State private var name = ""
    @State private var busy = false
    @State private var failure: String?
    private var t: InspectorText { screen.t }

    var body: some View {
        InspectorSheet(t:t,title:t("archive_save"),close:close,confirm:save) {
            VStack(alignment:.leading,spacing:14) {
                let item = draft.summary
                InspectorArchiveEntry(t:t,summary:item,start:draft.record.receivedAtMs)
                UI.separator(inset:0)
                Text(t(item.request ? "archive_whole" : "archive_one")).font(UI.font(14,.medium))
                if item.ongoing { Text(t("archive_fixed")).foregroundColor(UI.color(.pvEtch)) }
                if item.incomplete, let total = item.total {
                    Text(String(format:t("archive_partial"),total)).foregroundColor(UI.color(.pvBad))
                } else if item.request && item.total == nil { Text(t("archive_unknown")) }
                InspectorInputField(t:t,title:t("archive_name"),placeholder:t("archive_name"),id:"archiveName",
                                    text:$name,showsLabel:false)
                Text(t(screen.owner.recording.persistent ? "archive_persistence":"library_storage_memory"))
                    .foregroundColor(UI.color(.pvSub))
                if busy { ProgressView().frame(maxWidth:.infinity) }
                if let failure { Text(failure).foregroundColor(UI.color(.pvBad)).textSelection(.enabled) }
            }.padding(.vertical,8).font(UI.font(13))
        }.disabled(busy).interactiveDismissDisabled(busy)
    }

    private func save() {
        guard !busy, screen.owner.runtime.hasConsent else { return }
        busy = true
        failure = nil
        let title = name
        screen.owner.history.collect(draft) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent else { return }
            switch result {
            case .failure(let error):
                busy = false
                failure = error is InspectorHistoryDatabase.ReceiptsChanged ? t("archive_changed") : InspectorHistory.describe(error)
            case .success(let batch):
                screen.owner.recording.access({ try $0.save(batch,name:title) }) { [weak screen] saved in
                    guard let screen, screen.owner.runtime.hasConsent else { return }
                    busy = false
                    switch saved {
                    case .failure(let error):
                        let issue = error as NSError
                        failure = issue.domain == "SQLite" && issue.code == SQLITE_FULL ? t("archive_full") : issue.localizedDescription
                    case .success(let result):
                        close()
                        screen.notification.show(t(result.created ? "archive_after":"archive_duplicate"),kind:result.created ? .success:.info)
                    }
                }
            }
        }
    }
}

@MainActor struct InspectorArchiveActions: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let saved: InspectorSavedHistory
    private var t: InspectorText { screen.t }
    private var text: InspectorHistoryText { .init(t:t) }
    @State private var inspecting = false

    var body: some View {
        if let item = saved.item.saved {
            InspectorArchiveEntry(t:t,summary:item,start:saved.item.started,name:saved.item.name)
            Text(t("archive_time")+" · "+text.date(saved.item.updated,precise:true))
                .font(UI.font(12)).foregroundColor(UI.color(.pvSub)).monospacedDigit().padding(.vertical,8)
                .accessibilityIdentifier("puntivia.savedHistory")
            if item.incomplete, let total = item.total {
                Text(String(format:t("archive_partial"),total)).font(UI.font(13)).foregroundColor(UI.color(.pvBad))
            }
            if let data = saved.track {
                let scope = InspectorReviewScope(saved:saved,t:t)
                HStack(spacing:8) {
                    if !item.single, let playback = data.playback, let distance = data.distanceMeters {
                        Button {
                            if screen.owner.runtime.hasConsent {
                                InspectorTrackPlayer.open(screen,track:data,scope:scope,playback:playback,distance:distance)
                            }
                        } label: { UI.primary(t("track_review")) }
                            .buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackReview")
                    }
                    Button { inspecting = screen.owner.runtime.hasConsent } label: {
                        Text(t("archive_see")).font(UI.font(15,.semibold)).frame(maxWidth:.infinity,minHeight:48)
                            .modifier(InspectorButtonSurface(elevation:.navigation))
                    }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.savedReports")
                }.padding(.top,8).sheet(isPresented:$inspecting) {
                    InspectorReportSheet(track:data,origin:scope,pair:nil,readings:[],
                        journal:.saved(screen.owner.recording,saved.item.id),t:t,close:{ inspecting = false },reveal:nil)
                }
            }
            if !item.request { UI.separator(inset:0).padding(.top,10) }
        }
    }
}

@MainActor struct InspectorArchiveEvents: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let saved: InspectorSavedHistory

    var body: some View {
        UI.section(t("archive_events"))
        if !saved.shared.isEmpty {
            Text(t("archive_shared")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.bottom,8)
        }
        if saved.events.isEmpty {
            Text(t("archive_events_empty")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
        } else {
            DisclosureGroup {
                LazyVStack(alignment:.leading,spacing:12) {
                    ForEach(saved.events) { event in
                        let code = event.fields["nativeCode"].map { " · "+$0 } ?? ""
                        VStack(alignment:.leading,spacing:3) {
                            Text(t.serviceEvent(event.outcome)+code)
                                .foregroundColor(UI.color(InspectorServiceRun.failed(event) ? .pvBad : .pvInk))
                            Text(InspectorHistoryText(t:t).date(event.receivedAtMs,precise:true))
                                .monospacedDigit().foregroundColor(UI.color(.pvSub))
                        }
                    }
                }.padding(.top,12)
            } label: { Text(t("run_section")+"  ·  "+String(saved.events.count)) }
                .font(UI.font(14,.medium)).padding(14).toolPanel()
        }
    }
}

@MainActor struct InspectorArchiveRemoval: View {
    unowned let screen: InspectorToolsScreen
    let id: UUID
    @State private var confirmation = false
    @State private var removing = false
    private var t: InspectorText { screen.t }

    var body: some View {
        Button { confirmation = true } label: {
            InspectorToolComponents.action(t("archive_remove"),destructive:true)
        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.archiveRemove")
            .padding(.top,18).disabled(removing)
            .alert(t("archive_remove_title"),isPresented:$confirmation) {
                Button(t("cancel"),role:.cancel) {}
                Button(t("archive_remove"),role:.destructive,action:remove)
            } message: { Text(t("archive_remove_hint")) }
    }

    private func remove() {
        guard !removing, screen.owner.runtime.hasConsent else { return }
        removing = true
        screen.owner.recording.access({ try $0.deleteSaved(id) }) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent, screen.navigationController?.topViewController === screen else { return }
            removing = false
            switch result {
            case .failure(let issue): screen.notification.show(issue.localizedDescription,kind:.error)
            case .success: screen.navigationController?.popViewController(animated:true)
            }
        }
    }
}
