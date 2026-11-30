import SwiftUI

/// A page owns its navigation and submission actions; switching tabs never submits a draft.
@MainActor struct InspectorNavigationBar<Actions: View>: View {
    unowned let screen: InspectorToolsScreen
    @ViewBuilder let actions: () -> Actions
    private var t: InspectorText { screen.t }
    private var root: Bool { screen.navigationController?.viewControllers.first === screen }
    private var title: String {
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
    var enabled = true
    let perform: () -> Void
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
                Button { showsMenu = true } label: {
                    Image(systemName: "ellipsis").font(.system(size: 18, weight: .semibold))
                        .frame(width: 44, height: 44)
                        .background(InspectorToolComponents.color(.pvWash), in: Capsule())
                }.accessibilityLabel(t("more_actions")).accessibilityIdentifier("puntivia.moreActions")
            } else {
                ForEach(secondary) { item in action(item, primary: false) }
            }
            if let primary { action(primary, primary: true) }
        }.sheet(isPresented: $showsMenu) {
            if #available(iOS 16.0, *) {
                menu.presentationDetents([.height(CGFloat(110 + secondary.count * 56)), .large])
                    .presentationDragIndicator(.visible)
            } else { menu }
        }
    }
    private var menu: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(t("more_actions")).font(InspectorToolComponents.font(21, .semibold))
                Spacer()
                Button(t("close")) { showsMenu = false }.frame(minWidth: 44, minHeight: 44)
            }
            ScrollView {
                VStack(spacing: 0) {
                    ForEach(secondary) { item in
                        Button {
                            showsMenu = false
                            item.perform()
                        } label: {
                            InspectorToolComponents.row(item.title)
                        }.disabled(!item.enabled).accessibilityIdentifier("puntivia." + item.id)
                        if item.id != secondary.last?.id { InspectorToolComponents.rule }
                    }
                }.toolPanel()
            }
        }.padding(20).background(InspectorToolComponents.color(.pvCanvas))
            .foregroundColor(InspectorToolComponents.color(.pvInk))
    }
    private func action(_ item: InspectorPageAction, primary: Bool) -> some View {
        Button(action: item.perform) {
            Text(item.title).font(InspectorToolComponents.font(14, .semibold))
                .padding(.horizontal, 14).frame(minHeight: 44)
                .foregroundColor(InspectorToolComponents.color(item.enabled ? (primary ? .pvCanvas : .pvInk) : .pvMuted))
                .background(InspectorToolComponents.color(primary && item.enabled ? .pvInk : .pvWash), in: Capsule())
        }.disabled(!item.enabled).accessibilityIdentifier("puntivia." + item.id)
    }
}
