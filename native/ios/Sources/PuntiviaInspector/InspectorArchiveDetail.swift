import SwiftUI
import SQLite3

@MainActor struct InspectorArchiveSheet: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let draft: InspectorSavedHistory.Draft
    let close: () -> Void
    let didSave: (InspectorRecordingArchive.SavedResult) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pin = false
    @State private var folded = false
    @State private var name = ""
    @State private var busy = false
    @State private var failure: String?
    private var t: InspectorText { screen.t }

    var body: some View {
        InspectorSheet(t:t,title:t("archive_save"),close:close,confirm:save) {
            VStack(alignment:.leading,spacing:14) {
                let item = draft.summary
                InspectorArchiveEntry(t:t,summary:item,start:draft.record.receivedAtMs)
                    .scaleEffect(folded ? 0.82 : 1,anchor:.leading)
                UI.separator(inset:0)
                Text(t(item.request ? "archive_whole" : "archive_one")).font(UI.font(14,.medium))
                if item.ongoing { Text(t("archive_fixed")).foregroundColor(UI.color(.pvEtch)) }
                if item.incomplete, let total = item.total {
                    Text(String(format:t("archive_available"),item.count,total)).font(UI.font(17,.semibold)).monospacedDigit()
                    Text(String(format:t("archive_lost"),total-item.count)).foregroundColor(UI.color(.pvBad))
                } else if item.request && item.total == nil { Text(t("archive_unknown")) }
                InspectorInputField(t:t,title:t("archive_name"),placeholder:t("archive_name"),id:"archiveName",
                                    text:$name,showsLabel:false)
                InspectorToggleRow(title:t("archive_pin"),id:"archivePinOnSave",isOn:$pin)
                Text(t(screen.owner.recording.persistent ? "archive_persistence":"library_storage_memory"))
                    .foregroundColor(UI.color(.pvSub))
                if busy { ProgressView().frame(maxWidth:.infinity) }
                if let failure { Text(failure).foregroundColor(UI.color(.pvBad)).textSelection(.enabled) }
            }.padding(.vertical,8).font(UI.font(13))
                .opacity(folded ? 0.35 : 1)
        }.disabled(busy).interactiveDismissDisabled(busy)
    }

    private func save() {
        guard !busy, screen.owner.runtime.hasConsent else { return }
        busy = true
        failure = nil
        let title = name, pinToHome = pin
        screen.owner.history.collect(draft) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent else { return }
            switch result {
            case .failure(let error):
                busy = false
                failure = error is InspectorHistoryDatabase.ReceiptsChanged ? t("archive_changed") : InspectorHistory.describe(error)
            case .success(let batch):
                screen.owner.recording.access({ try $0.save(batch,name:title,pin:pinToHome) }) { [weak screen] saved in
                    guard let screen, screen.owner.runtime.hasConsent else { return }
                    busy = false
                    switch saved {
                    case .failure(let error):
                        let issue = error as NSError
                        failure = issue.domain == "SQLite" && issue.code == SQLITE_FULL ? t("archive_full") : issue.localizedDescription
                    case .success(let result):
                        screen.owner.recording.libraryChanged()
                        didSave(result)
                        if !reduceMotion { withAnimation(.easeOut(duration:0.20)) { folded = true } }
                        close()
                    }
                }
            }
        }
    }
}

@MainActor struct InspectorArchiveActions: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @State private var editing = false
    @State private var saved: InspectorSavedHistory

    let renamed: () -> Void

    init(screen: InspectorToolsScreen, saved: InspectorSavedHistory, renamed: @escaping () -> Void) {
        self.renamed = renamed
        self.screen = screen
        _saved = State(initialValue:saved)
    }
    private var t: InspectorText { screen.t }
    private var text: InspectorHistoryText { .init(t:t) }
    @State private var inspecting = false

    var body: some View {
        if let item = saved.item.saved {
            InspectorArchiveEntry(t:t,summary:item,start:saved.item.started,name:saved.item.name)
            HStack {
                Text(t("archive_time")+" · "+text.date(saved.item.updated,precise:true))
                    .font(UI.font(12)).foregroundColor(UI.color(.pvSub)).monospacedDigit()
                    .accessibilityIdentifier("puntivia.savedHistory")
                    .frame(maxWidth:.infinity,alignment:.leading)
                InspectorArchivePin(owner:screen.owner,t:t,id:saved.item.id,recording:false)
                Button { editing = true } label: {
                    Image(systemName:"pencil").font(.system(size:17,weight:.medium)).frame(width:44,height:44)
                        .modifier(InspectorButtonSurface(elevation:.navigation))
                }.buttonStyle(InspectorPressStyle()).accessibilityLabel(t("archive_edit"))
                    .accessibilityIdentifier("puntivia.archiveRename")
            }.padding(.top,4)
            .sheet(isPresented:$editing) {
                InspectorArchiveName(screen:screen,item:saved.item,close:{ editing = false }) { value in
                    var updated = saved
                    updated.item.name = value
                    screen.savedHistory = updated
                    saved = updated
                    renamed()
                }
            }
            if item.incomplete, let total = item.total {
                Text(String(format:t("archive_retained"),item.count,total)+" · " +
                     String(format:t("archive_lost"),total-item.count))
                    .font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.vertical,6)
            } else if item.request && item.total == nil {
                Text(t("archive_unknown")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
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
                if !item.single, let playback = data.playback, let distance = data.distanceMeters {
                    InspectorArchiveMarkLink(context:.init(screen.owner,.init(id:saved.item.id,recording:false)),track:data) { start in
                        guard screen.owner.runtime.hasConsent, screen.presentedViewController == nil else { return }
                        InspectorTrackPlayer.open(screen,track:data,scope:scope,playback:playback,distance:distance,start:start)
                    }
                }
            }
            if !item.request { UI.separator(inset:0).padding(.top,10) }
        }
    }
}

@MainActor private struct InspectorArchiveName: View {
    unowned let screen: InspectorToolsScreen
    let item: InspectorRecordingArchive.Item
    let close: () -> Void
    let changed: (String?) -> Void
    @State private var name = ""
    @State private var busy = false
    @State private var failure: String?
    private var t: InspectorText { screen.t }

    var body: some View {
        InspectorSheet(t:t,title:t("archive_edit"),close:close,confirm:save) {
            VStack(alignment:.leading,spacing:12) {
                InspectorInputField(t:t,title:t("archive_name"),placeholder:item.saved?.caption(t) ?? t("archive_name"),
                                    id:"archiveName",text:$name,showsLabel:false)
                if let failure { Text(failure).foregroundColor(Color(uiColor:.pvBad)) }
                if busy { ProgressView() }
            }.padding(.vertical,12)
        }.onAppear { name = item.name ?? "" }.disabled(busy).interactiveDismissDisabled(busy)
    }

    private func save() {
        guard !busy, screen.owner.runtime.hasConsent else { return }
        let value = name.trimmingCharacters(in:.whitespacesAndNewlines), key = item.id
        busy = true
        screen.owner.recording.access({ try $0.renameSaved(key,name:value) }) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent else { return }
            busy = false
            switch result {
            case .success:
                screen.owner.recording.libraryChanged()
                changed(value.isEmpty ? nil:value)
                close()
            case .failure(let issue): failure = issue.localizedDescription
            }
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
            } message: { Text(t("archive_remove_hint")+"\n"+t("archive_remove_pin")) }
    }

    private func remove() {
        guard !removing, screen.owner.runtime.hasConsent else { return }
        removing = true
        screen.owner.recording.access({ try $0.deleteSaved(id) }) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent, screen.navigationController?.topViewController === screen else { return }
            removing = false
            switch result {
            case .failure(let issue): screen.notification.show(issue.localizedDescription,kind:.error)
            case .success:
                screen.owner.recording.libraryChanged()
                screen.navigationController?.popViewController(animated:true)
            }
        }
    }
}
