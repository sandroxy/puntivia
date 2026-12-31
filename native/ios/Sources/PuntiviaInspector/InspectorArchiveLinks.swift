import SwiftUI

extension InspectorToolsScreen {
    /// A sibling snapshot takes the place of the current archive, keeping a single route back.
    func openSavedHistory(_ data: InspectorSavedHistory) {
        guard let nav = navigationController, nav.topViewController === self, owner.runtime.hasConsent else { return }
        let visible = nav.viewIfLoaded?.window != nil
        let next = InspectorToolsScreen(owner:owner,page:.historyRecord)
        next.historyRecord = data.record
        next.savedHistory = data
        next.selectionTitle = t(data.record.isRequest ? "archive_projection" : "archive_receipt")
        if savedHistory != nil {
            nav.setViewControllers(Array(nav.viewControllers.dropLast())+[next],animated:visible)
        } else {
            nav.pushViewController(next,animated:visible)
        }
    }
}

/// A receipt for the actual write, then a lasting route to this source's saved copies.
@MainActor struct InspectorArchiveLinks: View {
    typealias Archive = InspectorRecordingArchive
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let record: InspectorHistoryRecord
    let confirmation: Archive.SavedResult?
    let revision: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var items = [Archive.Item]()
    @State private var rows = [InspectorSnapshotTimeline]()
    @State private var selected: UUID?
    @State private var acknowledged = 0
    private func status(for item: Archive.Item) -> String? {
        guard let confirmation, confirmation.id == item.id else { return nil }
        return t(confirmation.created ? "archive_after":"archive_existing")
    }
    @State private var token = UUID()
    @State private var index = 0
    @State private var busy = false
    @State private var error: String?
    private var current: UUID? { screen.savedHistory?.item.id }
    private var t: InspectorText { screen.t }
    private var size: Int { 4 }
    private var many: Bool { items.count > 1 }

    var body: some View {
        VStack(spacing:0) {
            if let item = items.first(where:{ $0.id == selected }) ?? items.first, many || current == nil {
                Button {
                    if !many { open(item) }
                    else if rows.isEmpty { compare(index) }
                    else { animate { rows = [] } }
                } label: {
                    if current == nil {
                        InspectorArchiveReceipt(t:t,item:item,total:items.count,status:status(for:item),expanded:!rows.isEmpty)
                    } else {
                        InspectorSnapshotDisclosure(t:t,total:items.count,expanded:!rows.isEmpty)
                    }
                }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.archiveLink")
                    .id(acknowledged).transition(.opacity.combined(with:.scale(scale:0.91,anchor:.topLeading)))
                    .padding(.top,current == nil ? 0 : 12).padding(.bottom,10)
                if !rows.isEmpty {
                    InspectorSnapshotList(t:t,rows:rows,current:current,open:open)
                    if items.count > size {
                        InspectorPagination(t:t,page:index,pages:(items.count+size-1)/size,loading:busy,
                                            id:"snapshots",jump:compare).padding(.bottom,10)
                    }
                }
            }
            if busy { ProgressView().padding(.vertical,4) }
            if let error {
                Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad))
                Button { reload(nil) } label: { UI.action(t("retry")) }
            }
        }.onAppear { reload(acknowledged == revision ? nil : confirmation) }
            .onChange(of:revision) { _ in reload(confirmation) }
            .onDisappear { token = UUID(); busy = false }
    }

    private func animate(_ block: () -> Void) {
        withAnimation(reduceMotion ? nil : .easeOut(duration:0.26),block)
    }

    private func reload(_ written: Archive.SavedResult?) {
        guard screen.owner.runtime.hasConsent else { return }
        let key = UUID(), source = record
        token = key
        busy = false
        error = nil
        screen.owner.recording.access({ try $0.related(source) }) { [weak screen] result in
            guard let screen, token == key, screen.owner.runtime.hasConsent else { return }
            switch result {
            case .failure(let issue): error = issue.localizedDescription
            case .success(let files):
                let wasOpen = !rows.isEmpty && written == nil
                let target = written?.id ?? current ?? selected
                let position = files.firstIndex { $0.id == target } ?? 0
                let update = {
                    items = files
                    selected = files.isEmpty ? nil:files[position].id
                    rows = []
                    index = wasOpen ? min(index,max(0,(files.count-1)/size)) : position/size
                    if written != nil { acknowledged = revision }
                }
                if written != nil {
                    animate(update)
                } else { update() }
                if wasOpen && many { compare(index) }
            }
        }
    }

    private func compare(_ page: Int) {
        guard !busy, screen.owner.runtime.hasConsent else { return }
        let files = Array(items.dropFirst(size*page).prefix(size)), key = UUID()
        busy = true
        token = key
        error = nil
        screen.owner.recording.access({ try $0.timelines(files) }) { [weak screen] result in
            guard let screen, token == key, screen.owner.runtime.hasConsent else { return }
            busy = false
            switch result {
            case .failure(let issue): error = issue.localizedDescription
            case .success(let value): animate { index = page; rows = value }
            }
        }
    }

    private func open(_ item: Archive.Item) {
        guard !busy, screen.owner.runtime.hasConsent, current != item.id else { return }
        let key = UUID()
        busy = true
        token = key
        error = nil
        screen.owner.recording.access({ try $0.saved(item) }) { [weak screen] result in
            guard let screen, token == key, screen.owner.runtime.hasConsent else { return }
            busy = false
            switch result {
            case .success(let saved): screen.openSavedHistory(saved)
            case .failure(let issue): error = issue.localizedDescription
            }
        }
    }
}

/// The current copy already has a header in the saved view. Only show its sibling count here.
struct InspectorSnapshotDisclosure: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let total: Int
    let expanded: Bool

    var body: some View {
        HStack(spacing:10) {
            Text(String(format:t("archive_links"),total)).font(UI.font(14,.semibold))
                .frame(maxWidth:.infinity,alignment:.leading).multilineTextAlignment(.leading)
            Image(systemName:"chevron.right").font(.system(size:13,weight:.medium))
                .rotationEffect(.degrees(expanded ? -90:90))
                .foregroundColor(UI.color(.pvSub))
        }.padding(.horizontal,14).padding(.vertical,8).frame(minHeight:46)
            .modifier(InspectorButtonSurface(radius:12,elevation:.navigation))
    }
}

struct InspectorArchiveReceipt: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let item: InspectorRecordingArchive.Item
    let total: Int
    let status: String?
    let expanded: Bool

    var body: some View {
        if let summary = item.saved {
            HStack(spacing:10) {
                ArchiveMark(summary:summary,t:t).frame(width:80,height:72)
                    .scaleEffect(0.69).frame(width:56,height:50).accessibilityHidden(true)
                VStack(alignment:.leading,spacing:3) {
                    let title = total > 1 ? String(format:t("archive_links"),total) : t("archive_done")
                    let receipt = status.map { total > 1 ? $0+" · "+title : $0 } ?? title
                    Text(item.pinned ? receipt+" · "+t("archive_pinned") : receipt)
                        .foregroundColor(UI.color(.pvEtch)).font(UI.font(12,.semibold))
                    Text(item.name ?? summary.caption(t)).font(UI.font(15,.semibold))
                        .lineLimit(2).fixedSize(horizontal:false,vertical:true)
                    Text(InspectorHistoryText(t:t).date(item.updated,precise:true).prefix(19))
                        .font(UI.font(12)).foregroundColor(UI.color(.pvSub)).monospacedDigit()
                }.frame(maxWidth:.infinity,alignment:.leading)
                Image(systemName:"chevron.right").font(.system(size:13,weight:.medium))
                    .rotationEffect(.degrees(total > 1 ? (expanded ? -90:90) : 0))
                    .foregroundColor(UI.color(.pvSub))
            }.multilineTextAlignment(.leading).padding(12)
                .modifier(InspectorButtonSurface(radius:16,elevation:.navigation))
        }
    }
}
