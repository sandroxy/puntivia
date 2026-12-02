import SwiftUI

/// A page owns its navigation and submission actions; switching tabs never submits a draft.
@MainActor struct InspectorNavigationBar<Actions: View>: View {
    unowned let screen: InspectorToolsScreen
    @ViewBuilder let actions: () -> Actions
    private var t: InspectorText { screen.t }
    private var root: Bool { screen.navigationController?.viewControllers.first === screen }
    private var title: String {
        if screen.page == .settings { return t(screen.owner.configurationEditor.single ? "recenter_settings" : "live_settings") }
        if screen.page == .field {
            let field = screen.owner.configurationEditor.field.metadata
            return t.usesChineseLabels ? field.chinese : field.english
        }
        if screen.page == .guide { return screen.guide?.title(t) ?? t("map_feature") }
        return t(screen.page == .settings ? "settings_title" : screen.page.rawValue)
    }
    private var parent: String {
        let stack = screen.navigationController?.viewControllers ?? []
        guard let index = stack.firstIndex(of: screen), index > 0,
              let prior = stack[index - 1] as? InspectorToolsScreen else { return t("return_host") }
        return t(prior.page == .settings ? "settings_title" : prior.page.rawValue)
    }
    var body: some View {
        HStack(spacing: 8) {
            if root, screen.owner.policy != nil {
                Image("pv_brandmark", bundle: .module).renderingMode(.template).resizable().scaledToFit()
                    .foregroundColor(.accentColor).frame(width: 26, height: 26).frame(width: 37)
            } else {
                Button {
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    if root { screen.owner.leaveInspector() } else { screen.back() }
                } label: {
                    InspectorToolComponents.icon("back", 20).frame(width: 44, height: 44)
                        .background(InspectorToolComponents.color(.pvWash), in: RoundedRectangle(cornerRadius: 14))
                }.accessibilityIdentifier("puntivia.back").accessibilityLabel(parent)
            }
            VStack(alignment: .leading, spacing: 2) {
                if !root {
                    Text(parent).font(InspectorToolComponents.font(11.5))
                        .foregroundColor(InspectorToolComponents.color(.pvSub)).lineLimit(1)
                }
                Text(title).font(InspectorToolComponents.font(root ? 26 : 22, .semibold))
                    .tracking(-0.7).lineLimit(2).accessibilityAddTraits(.isHeader).accessibilityIdentifier("puntivia.pageTitle")
            }.frame(maxWidth: .infinity, alignment: .leading)
            actions().fixedSize(horizontal: true, vertical: false)
        }.padding(.horizontal, 16).padding(.vertical, 6).frame(minHeight: 59)
    }
}

@MainActor struct InspectorPageAction: Identifiable {
    let id: String
    let title: String
    var icon: String?
    var enabled = true
    let perform: () -> Void
    func invoke() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        perform()
    }
}

/// Submission remains visible. Secondary actions keep their identity and order in the sheet.
@MainActor struct InspectorNavigationActions: View {
    let t: InspectorText
    var primary: InspectorPageAction?
    var secondary: [InspectorPageAction] = []
    @State private var showsMenu = false
    private var folds: Bool { secondary.count > (primary == nil ? 2 : 1) }
    var body: some View {
        HStack(spacing: 6) {
            if folds {
                Button {
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    showsMenu = true
                } label: {
                    Image(systemName: "ellipsis").font(.system(size: 18, weight: .semibold))
                        .frame(width: 44, height: 44)
                        .background(InspectorToolComponents.color(.pvWash), in: Capsule())
                }.accessibilityLabel(t("more_actions")).accessibilityIdentifier("puntivia.moreActions")
            } else {
                ForEach(secondary) { item in action(item, primary: false) }
            }
            if let primary { action(primary, primary: true) }
        }.sheet(isPresented: $showsMenu) {
            InspectorSheet(t: t, title: t("more_actions"), close: { showsMenu = false }) {
                VStack(spacing: 0) {
                    ForEach(secondary) { item in
                        Button {
                            showsMenu = false; item.invoke()
                        } label: { InspectorToolComponents.row(item.title) }
                            .buttonStyle(.plain).disabled(!item.enabled).accessibilityIdentifier("puntivia." + item.id)
                        if item.id != secondary.last?.id { InspectorToolComponents.rule }
                    }
                }.toolPanel()
            }
        }
    }
    private func action(_ item: InspectorPageAction, primary: Bool) -> some View {
        Button(action: item.invoke) {
            Group {
                if let icon = item.icon { Image(systemName: icon).font(.system(size: 18, weight: .medium)).frame(width: 44) }
                else { Text(item.title).font(InspectorToolComponents.font(14, .semibold)).padding(.horizontal, 14) }
            }.frame(minHeight: 44)
                .foregroundColor(InspectorToolComponents.color(item.enabled ? (primary ? .pvCanvas : .pvInk) : .pvMuted))
                .background(InspectorToolComponents.color(primary && item.enabled ? .pvInk : .pvWash), in: Capsule())
        }.disabled(!item.enabled).accessibilityLabel(item.title).accessibilityIdentifier("puntivia." + item.id)
    }
}
