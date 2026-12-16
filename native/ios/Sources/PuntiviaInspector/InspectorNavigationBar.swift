import SwiftUI

/// A page owns its navigation and submission actions; switching tabs never submits a draft.
@MainActor struct InspectorNavigationBar<Actions: View>: View {
    unowned let screen: InspectorToolsScreen
    @ViewBuilder let actions: () -> Actions
    private var t: InspectorText { screen.t }
    private var root: Bool { screen.navigationController?.viewControllers.first === screen }
    @Environment(\.sizeCategory) private var sizeCategory
    @Environment(\.verticalSizeClass) private var verticalSize
    private var imprint: String? {
        guard root, screen.owner.policy != nil, verticalSize != .compact else { return nil }
        switch screen.page {
        case .history: return "PUNTIVIA / LOGBOOK"
        case .application: return "PUNTIVIA / PREFERENCES"
        default: return nil
        }
    }
    private var headingSize: CGFloat {
        guard imprint != nil else { return root ? 32 : 26 }
        return sizeCategory > .large || (screen.viewIfLoaded?.bounds.width ?? 0) < 360 ? 31 : 38
    }
    private var title: String {
        if let title = screen.selectionTitle { return title }
        if screen.page == .settings { return t("location_parameters") }
        if screen.page == .history { return t("logbook_title") }
        if screen.page == .application, root && screen.owner.policy != nil { return t("preferences_title") }
        return t(screen.page.rawValue)
    }
    private var parent: String {
        let stack = screen.navigationController?.viewControllers ?? []
        if let index = stack.firstIndex(of: screen), index > 0, stack[index - 1] is InspectorMapScreen { return t("map") }
        guard let index = stack.firstIndex(of: screen), index > 0,
              let prior = stack[index - 1] as? InspectorToolsScreen else { return t("return_host") }
        return prior.selectionTitle ?? t(prior.page == .settings ? "location_parameters" : prior.page.rawValue)
    }
    private var heading: some View {
        HStack(spacing: 8) {
            if root, screen.owner.policy != nil, imprint == nil {
                Image("pv_brandmark", bundle: .module).renderingMode(.template).resizable().scaledToFit()
                    .foregroundColor(.accentColor).frame(width: 26, height: 26).frame(width: 37)
            } else if imprint == nil {
                Button {
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    if root { screen.owner.leaveInspector() } else { screen.back() }
                } label: {
                    InspectorToolComponents.icon("back", 20).frame(width: 48, height: 48)
                        .modifier(InspectorButtonSurface(radius: 24, elevation: .navigation))
                }.accessibilityIdentifier("puntivia.back").accessibilityLabel(parent)
            }
            VStack(alignment: .leading, spacing: 2) {
                if let imprint {
                    Text(imprint).font(Font(InspectorStyle.monospaced(10, .medium))).tracking(1)
                        .foregroundColor(InspectorToolComponents.color(.pvSub))
                        .padding(.bottom, 6).accessibilityHidden(true)
                } else if !root {
                    Text(parent).font(InspectorToolComponents.font(11.5))
                        .foregroundColor(InspectorToolComponents.color(.pvSub)).lineLimit(1)
                }
                Text(title).font(screen.selectionTitle == nil
                    ? Font(InspectorStyle.display(headingSize, chinese: t.usesChineseLabels))
                    : InspectorToolComponents.font(21, .semibold))
                    .lineLimit(3).fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader).accessibilityIdentifier("puntivia.pageTitle")
            }.frame(maxWidth: .infinity, alignment: .leading)
                .padding(.leading, imprint == nil ? 0 : 5)
                .padding(.vertical, imprint == nil ? 0 : 9)
        }
    }
    var body: some View {
        Group {
            if #available(iOS 16, *) {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8) {
                        heading.frame(minWidth: 164)
                        actions().fixedSize(horizontal: true, vertical: false)
                    }
                    VStack(alignment: .trailing, spacing: 0) {
                        heading
                        actions()
                    }
                }
            } else {
                VStack(alignment: .trailing, spacing: 0) {
                    heading
                    actions()
                }
            }
        }.padding(.horizontal, 16).padding(.vertical, 6).frame(minHeight: 59)
    }
}

@MainActor struct InspectorPageAction: Identifiable {
    let id: String
    let title: String
    var icon: String?
    var enabled = true
    var destructive = false
    var loading = false
    var widthReference: String? = nil
    let perform: () -> Void
    func invoke() {
        guard enabled && !loading else { return }
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        perform()
    }
}

/// Submission remains visible. Secondary actions keep their identity and order in the sheet.
@MainActor struct InspectorNavigationActions: View {
    let t: InspectorText
    var menuTitle: String? = nil
    var primary: InspectorPageAction?
    var secondary: [InspectorPageAction] = []
    @Environment(\.inspectorPalette) private var palette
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
                        .frame(width: 48, height: 48)
                        .modifier(InspectorButtonSurface(radius: 24, elevation: .navigation))
                }.accessibilityLabel(t("more_actions")).accessibilityIdentifier("puntivia.moreActions")
            } else {
                ForEach(secondary) { item in action(item, primary: false) }
            }
            if let primary { action(primary, primary: true) }
        }.sheet(isPresented: $showsMenu) {
            InspectorSheet(t: t, title: menuTitle ?? t("more_actions"), close: { showsMenu = false }) {
                VStack(spacing: 0) {
                    ForEach(secondary) { item in
                        Button {
                            showsMenu = false; item.invoke()
                        } label: {
                            Text(item.title).font(InspectorToolComponents.font(15, .semibold))
                                .padding(.horizontal, 14).padding(.vertical, 12)
                                .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
                                .modifier(InspectorButtonSurface(destructive: item.destructive, elevation: .navigation))
                        }
                            .buttonStyle(InspectorPressStyle()).disabled(!item.enabled).accessibilityIdentifier("puntivia." + item.id)
                            .padding(.top, item.id == secondary.first?.id ? 0 : item.destructive ? 16 : 10)
                    }
                }
            }
        }
    }
    private func action(_ item: InspectorPageAction, primary: Bool) -> some View {
        Button(action: item.invoke) {
            ZStack {
              Group {
                if let icon = item.icon { Image(systemName: icon).font(.system(size: 18, weight: .medium)).frame(width: 48) }
                else {
                    ZStack {
                        if let reference = item.widthReference { Text(reference).hidden().accessibilityHidden(true) }
                        Text(item.title)
                    }.font(InspectorToolComponents.font(14, .semibold)).padding(.horizontal, 14)
                }
              }.opacity(item.loading ? 0 : 1)
              if item.loading { ProgressView().tint(Color(uiColor: primary ? palette.onAccent : palette.accent)) }
            }.frame(minHeight: 48)
                .modifier(InspectorButtonSurface(primary: primary, destructive: item.destructive, radius: item.icon == nil ? 10 : 24, elevation: .navigation))
        }.disabled(!item.enabled).allowsHitTesting(!item.loading).accessibilityLabel(item.title)
            .accessibilityValue(item.loading ? t("query_loading") : "").accessibilityIdentifier("puntivia." + item.id)
    }
}
