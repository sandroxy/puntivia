import SwiftUI

@MainActor struct InspectorRuntimePage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorRuntimeInfo
    private var t: InspectorText { screen.t }
    var body: some View {
        if let snapshot = state.snapshot {
            Text(t("runtime_read_at") + " · " + state.readTime(t))
                .font(UI.font(12)).monospacedDigit().foregroundColor(UI.color(.pvSub))
                .accessibilityIdentifier("puntivia.runtime.readAt").accessibilityValue(state.readTime(t))
            ForEach(snapshot.groups) { group in
                UI.section(t(group.title))
                VStack(spacing: 0) {
                    ForEach(group.rows) { item in
                        if item.id != group.rows.first?.id { UI.rule }
                        UI.row(t(item.title), value: item.stacked ? "" : item.value.text(t),
                               hint: item.stacked ? item.value.text(t) : nil)
                            .accessibilityElement(children: .combine)
                            .accessibilityIdentifier("puntivia." + item.id)
                            .accessibilityValue(item.value.text(t))
                    }
                }.toolPanel()
                if group.title == "runtime_integration" {
                    Text(t("runtime_key_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 8)
                }
            }
            ForEach(snapshot.errors, id: \.self) { UI.receipt($0).padding(.top, 12) }
        }
        Color.clear.frame(height: 0).onAppear { state.ensureSnapshot() }
            .onChange(of: screen.owner.runtime.hasConsent) { _ in state.refresh() }
    }
}

@MainActor struct InspectorRuntimeActions: View {
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorRuntimeInfo
    var body: some View {
        InspectorNavigationActions(t: screen.t, secondary: [
            .init(id: "runtime.copy", title: screen.t("runtime_copy"), icon: "doc.on.doc", enabled: state.snapshot != nil, perform: {
                guard let text = state.copyText(screen.t) else { return }
                UIPasteboard.general.string = text
                screen.notification.show(screen.t("copied"), kind: .success)
            }),
            .init(id: "runtime.refresh", title: screen.t("runtime_refresh"), icon: "arrow.clockwise", perform: {
                state.refresh()
                screen.notification.show(screen.t(state.snapshot?.errors.isEmpty == true ? "runtime_refreshed" : "runtime_partial_failure"),
                                         kind: state.snapshot?.errors.isEmpty == true ? .success : .error)
            })
        ])
    }
}
