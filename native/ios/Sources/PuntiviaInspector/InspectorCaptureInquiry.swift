import SwiftUI

/// A local disclosure in the existing time inspection. Browsing subscriptions
/// must never move the selected foreground/background interval or start a player.
@MainActor struct InspectorCaptureInquiry: View {
    typealias UI = InspectorToolComponents
    weak var owner: PuntiviaInspectorController?
    let t: InspectorText
    let data: InspectorBackgroundSnapshot
    let archived: Bool
    let source: InspectorCaptureLinks.Match?
    @State private var expanded = false
    @State private var links: InspectorCaptureLinks?
    @State private var selected = 0
    @State private var original: InspectorHistoryRecord?
    @State private var message: String?
    @State private var failure: String?
    @State private var token: UUID?
    private var text: InspectorHistoryText { .init(t:t) }
    private var blue: Color { InspectorRequestDistribution.blue }

    private var collapsedHint: String? {
        guard !expanded else { return nil }
        if let links, links.parts.count > 1, links.parts.indices.contains(selected) {
            return links.label(selected,t)
        }
        guard let source, source.capture.parts.count > 1 else { return nil }
        return source.capture.label(source.index,t)
    }

    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            Button {
                expanded.toggle()
                if expanded { load() } else { token = nil }
            } label: {
                UI.row(t(expanded ? "capture_series" : "capture_lookup"),
                       hint:collapsedHint,
                       icon:expanded ? "up" : "down")
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.captureLook")
            if expanded {
                VStack(alignment:.leading,spacing:7) {
                    if let links, links.parts.indices.contains(selected) { section(links,selected) }
                    if let original { summary(original) }
                    if let failure {
                        Text(failure).font(UI.font(13)).foregroundColor(UI.color(.pvBad))
                        Button(t("retry")) { load() }.frame(minHeight:44)
                    } else if let message {
                        Text(message).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                            .accessibilityIdentifier("puntivia.captureNotice")
                    } else if token != nil {
                        Text(t("history_loading")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                    }
                }.padding(.horizontal,12).padding(.bottom,14)
            }
        }.frame(maxWidth:.infinity,alignment:.leading)
    }

    @ViewBuilder private func section(_ links: InspectorCaptureLinks,_ i: Int) -> some View {
        if links.parts.count > 1 {
            HStack(spacing:4) {
                direction(links,i-1,forward:false)
                Text(links.label(i,t)).font(UI.font(14,.semibold)).foregroundColor(blue)
                    .multilineTextAlignment(.center).frame(maxWidth:.infinity)
                    .accessibilityIdentifier("puntivia.captureIndex")
                direction(links,i+1,forward:true)
            }
            InspectorCaptureRibbon(capture:links,index:i).id(i)
        }
        Text(links.time(i,t)).font(UI.font(14,.medium)).monospacedDigit()
        let part = links.parts[i]
        Text(String(format:t("capture_kept"),part.count) + (part.interruption ? " · "+t("recording_phase_interruption") : ""))
            .font(UI.font(13)).foregroundColor(UI.color(.pvSub))
    }

    private func direction(_ links: InspectorCaptureLinks,_ next: Int,forward: Bool) -> some View {
        Button {
            guard links.parts.indices.contains(next) else { return }
            selected = next
            lookup(links.parts[next].request)
        } label: {
            Image(systemName:forward ? "chevron.right" : "chevron.left")
                .font(.system(size:14,weight:.semibold)).frame(width:44,height:44).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).disabled(!links.parts.indices.contains(next))
            .opacity(links.parts.indices.contains(next) ? 1 : 0.23)
            .accessibilityLabel(t(forward ? "capture_after" : "capture_before"))
            .accessibilityIdentifier(forward ? "puntivia.captureNext" : "puntivia.capturePrevious")
    }

    private func summary(_ r: InspectorHistoryRecord) -> some View {
        VStack(alignment:.leading,spacing:6) {
            Text(t("capture_details")+" · "+text.status(r)).font(UI.font(12,.semibold))
                .foregroundColor(UI.color(.pvEtch)).accessibilityIdentifier("puntivia.captureOriginal")
            Text(text.summary(r)).font(UI.font(15,.semibold))
            Text(text.date(r.receivedAtMs,precise:true)).font(UI.font(13)).monospacedDigit().foregroundColor(UI.color(.pvSub))
            amount("history_callbacks_count",r.fields["callbackCount"])
            amount("history_delivered_count",r.fields["deliveredCount"])
            if text.interrupted(r) { Text(t("history_interrupted_hint")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)) }
        }.padding(.top,7)
    }

    private func amount(_ label: String, _ value: String?) -> some View {
        HStack(alignment:.firstTextBaseline) {
            Text(t(label)).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
            Spacer()
            Text(value ?? t("history_not_recorded")).font(UI.font(15,.semibold)).monospacedDigit()
        }
    }

    private func load() {
        guard let owner, owner.runtime.hasConsent else { return }
        if !archived {
            lookup(owner.backgroundTask.runs.first(where: { $0.id == data.id })?.request)
            return
        }
        guard let id = UUID(uuidString:data.id) else { failure = t("capture_read_error"); return }
        let current = UUID()
        token = current
        original = nil
        failure = nil
        message = nil
        owner.recording.access({ try $0.captureLinks(id) }) { [weak owner] result in
            guard token == current, owner?.runtime.hasConsent == true else { return }
            switch result {
            case .success(let links):
                if self.links == nil, let source {
                    guard source.capture.item.id == links.item.id, source.capture.item.entries == links.item.entries else {
                        failure = t("capture_changed")
                        token = nil
                        return
                    }
                    selected = source.index
                }
                self.links = links
                guard links.parts.indices.contains(selected) else {
                    failure = t("capture_changed")
                    token = nil
                    return
                }
                lookup(links.parts[selected].request)
            case .failure(let error):
                links = nil
                token = nil
                failure = t("capture_read_error")+" · "+error.localizedDescription
            }
        }
    }

    private func lookup(_ key: String?) {
        original = nil
        token = nil
        message = nil
        failure = nil
        guard let owner, owner.runtime.hasConsent else { return }
        guard let key, !key.isEmpty else { message = t("capture_no_key"); return }
        let current = UUID()
        token = current
        owner.history.requestSummary(key) { [weak owner] result in
            guard token == current, owner?.runtime.hasConsent == true else { return }
            token = nil
            switch result {
            case .success(let row):
                if let row { original = row } else { message = t("capture_missing") }
            case .failure(let error):
                failure = t("history_storage_failed")+" · "+InspectorHistory.describe(error)
            }
        }
    }
}
