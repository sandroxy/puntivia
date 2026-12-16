import SwiftUI

private struct InspectorAccentKey: EnvironmentKey { static let defaultValue = Color(uiColor: .pvAccent) }
private struct InspectorSheetContentKey: EnvironmentKey { static let defaultValue = false }
extension EnvironmentValues {
    var inspectorSheetContent: Bool {
        get { self[InspectorSheetContentKey.self] }
        set { self[InspectorSheetContentKey.self] = newValue }
    }
    var inspectorAccent: Color {
        get { self[InspectorAccentKey.self] }
        set { self[InspectorAccentKey.self] = newValue }
    }
}
private struct InspectorSheetSize: PreferenceKey {
    static let defaultValue: [String: CGFloat] = [:]
    static func reduce(value: inout [String: CGFloat], nextValue: () -> [String: CGFloat]) {
        value.merge(nextValue(), uniquingKeysWith: { _, next in next })
    }
}

/// Enumerated choices share one sheet. Dismissal alone never writes a value.
@MainActor struct InspectorChoiceField: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let title: String
    let id: String
    let names: [String]
    let ids: [String]
    let index: Int
    var hint: String? = nil
    var hints: [String] = []
    var swatches: [Color] = []
    var enabled: [Bool] = []
    var embedded = false
    var taskSwitch = false
    @Environment(\.inspectorPalette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityReduceTransparency) private var solid
    @Namespace private var selection
    let choose: (Int) -> Void
    @State private var presented = false
    @State private var pending: Int?
    private func open() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        pending = nil
        presented = true
    }

    @ViewBuilder private var track: some View {
        let shape = RoundedRectangle(cornerRadius: 28, style: .continuous)
        if solid {
            shape.fill(Color(uiColor: .pvGlassSolid))
        } else if #available(iOS 26, *) {
            Color.clear.glassEffect(.regular, in: shape)
        } else {
            InspectorMaterial(kind: .glass, radius: 28)
        }
    }

    @ViewBuilder private var indicator: some View {
        if #available(iOS 26, *), !solid {
            Color.clear.glassEffect(.clear.tint(Color(uiColor: palette.accent).opacity(0.18)).interactive(), in: Capsule())
        } else {
            Capsule().fill(Color(uiColor: palette.selected))
        }
    }

    private func taskRow(_ indices: Range<Int>) -> some View {
        HStack(spacing: 0) {
            ForEach(indices, id: \.self) { item in
                let active = index == item
                Button {
                    if active { open() }
                    else {
                        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        choose(item)
                    }
                } label: {
                    Text(names[item]).font(UI.font(13, active ? .semibold : .regular))
                        .foregroundColor(Color(uiColor: active ? palette.selectedInk : palette.dockText))
                        .multilineTextAlignment(.center).padding(.horizontal, 3).padding(.vertical, 6)
                        .frame(maxWidth: .infinity, minHeight: 48, maxHeight: .infinity)
                        .background {
                            if active { indicator.matchedGeometryEffect(id: "task", in: selection) }
                        }
                        .contentShape(Rectangle())
                }.buttonStyle(InspectorPressStyle()).accessibilityLabel(title)
                    .accessibilityValue(names[item]).accessibilityAddTraits(active ? .isSelected : [])
                    .accessibilityIdentifier("puntivia." + (active ? id : "quick." + ids[item]))
            }
        }.fixedSize(horizontal: false, vertical: true)
    }

    private var stackedTasks: some View {
        VStack(spacing: 0) {
            taskRow(0..<2)
            taskRow(2..<names.count)
        }
    }

    private var tasks: some View {
        Group {
            if names.count <= 2 {
                taskRow(names.indices)
            } else if #available(iOS 16, *) {
                ViewThatFits(in: .horizontal) {
                    taskRow(names.indices)
                    stackedTasks
                }
            } else if t.usesChineseLabels {
                taskRow(names.indices)
            } else {
                stackedTasks
            }
        }.padding(4).background(track)
            .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: index)
    }

    var body: some View {
        Group {
            if taskSwitch, names.indices.contains(index) {
                tasks
            } else {
                Button(action: open) {
                    HStack(spacing: 10) {
                        if swatches.indices.contains(index) {
                            Circle().fill(swatches[index]).frame(width: 16, height: 16)
                                .overlay(Circle().strokeBorder(Color(uiColor: .pvLine))).accessibilityHidden(true)
                        }
                        UI.row(title, value: names.indices.contains(index) ? names[index] : t("unset_value"), hint: hint, icon: "down")
                    }
                }.buttonStyle(InspectorRowStyle()).toolPanel(radius: embedded ? 0 : 16, border: !embedded)
                    .accessibilityIdentifier("puntivia." + id)
                    .accessibilityValue(names.indices.contains(index) ? names[index] : t("unset_value"))
            }
        }
            .sheet(isPresented: $presented, onDismiss: {
                if let pending { self.pending = nil; choose(pending) }
            }) {
                InspectorSheet(t: t, title: title, close: { presented = false }) {
                    InspectorChoiceOptions(names: names, ids: ids, index: index, hints: hints, swatches: swatches, enabled: enabled) {
                        pending = $0; presented = false
                    }
                }
            }
    }
}

/// The same choice rows support immediate menus and persistent parameter editors.
@MainActor struct InspectorChoiceOptions: View {
    typealias UI = InspectorToolComponents
    let names: [String]
    let ids: [String]
    let index: Int
    var hints: [String] = []
    var swatches: [Color] = []
    var enabled: [Bool] = []
    var navigationIndices: Set<Int> = []
    let choose: (Int) -> Void
    @Environment(\.inspectorAccent) private var accent
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        VStack(spacing: 0) {
            ForEach(names.indices, id: \.self) { item in
                Button { choose(item) } label: {
                    HStack(spacing: 12) {
                        if swatches.indices.contains(item) {
                            Circle().fill(swatches[item]).frame(width: 24, height: 24).accessibilityHidden(true)
                        }
                        VStack(alignment: .leading, spacing: 4) {
                            Text(names[item]).font(UI.font(15, item == index ? .semibold : .regular))
                                .foregroundColor(item == index && scheme != .dark ? accent : UI.color(.pvInk))
                            if hints.indices.contains(item), !hints[item].isEmpty {
                                Text(hints[item]).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                            }
                        }
                        Spacer(minLength: 8)
                        Image(systemName: navigationIndices.contains(item) ? "chevron.right" : "checkmark")
                            .font(.system(size: navigationIndices.contains(item) ? 12 : 16, weight: .semibold))
                            .foregroundColor(navigationIndices.contains(item) ? UI.color(.pvSub) : (scheme == .dark ? UI.color(.pvInk) : accent))
                            .frame(width: 24, height: 24)
                            .opacity(navigationIndices.contains(item) || item == index ? 1 : 0).accessibilityHidden(true)
                    }.padding(.vertical, 14).frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                        .contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).disabled(enabled.indices.contains(item) && !enabled[item])
                    .accessibilityIdentifier("puntivia." + ids[item])
                    .accessibilityAddTraits(item == index ? .isSelected : [])
                if item != names.count - 1 { UI.separator(inset: 0) }
            }
        }
    }
}

/// A fixed title and native drag dismissal remain available above scrolling choices.
@MainActor struct InspectorSheet<Content: View>: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let title: String
    let close: () -> Void
    var confirm: (() -> Void)? = nil
    var notification: InspectorNotification? = nil
    // A new section starts at its own first row, even if the parent list was scrolled.
    var readingSection: Int? = nil
    @ViewBuilder let content: () -> Content
    @Environment(\.inspectorAccent) private var accent
    @State private var sizes: [String: CGFloat] = [:]
    private var naturalHeight: CGFloat { (sizes["header"] ?? 64) + (sizes["content"] ?? 160) + 8 }
    private var compactLimit: CGFloat { UIScreen.main.bounds.height * 0.6 }
    private var height: CGFloat { max(180, min(naturalHeight, compactLimit)) }
    var body: some View {
        if #available(iOS 16.4, *) {
            panel.presentationDetents(naturalHeight > compactLimit + 1 ? [.height(height), .large] : [.height(height)])
                .presentationDragIndicator(.visible).presentationCornerRadius(28)
        } else if #available(iOS 16.0, *) {
            panel.presentationDetents(naturalHeight > compactLimit + 1 ? [.height(height), .large] : [.height(height)])
                .presentationDragIndicator(.visible)
        } else { panel }
    }
    private var panel: some View {
        VStack(spacing: 8) {
            HStack(spacing: 12) {
                if confirm != nil { sheetAction(t("cancel"), id: "sheetCancel", primary: false, action: close) }
                Text(title).font(Font(InspectorStyle.display(confirm == nil ? 23 : 19, chinese: t.usesChineseLabels))).accessibilityAddTraits(.isHeader)
                    .frame(maxWidth: .infinity, alignment: confirm == nil ? .leading : .center)
                    .accessibilityIdentifier("puntivia.sheetHeader")
                    .accessibilityAction(.escape, close)
                if let confirm { sheetAction(t("confirm"), id: "sheetConfirm", primary: true, action: confirm) }
            }.frame(minHeight: 48).padding(.horizontal, 20).padding(.top, 20)
                .background(GeometryReader { geometry in Color.clear.preference(key: InspectorSheetSize.self, value: ["header": geometry.size.height]) })
            ScrollView {
                VStack(alignment: .leading, spacing: 0, content: content).environment(\.inspectorSheetContent, true)
                    .padding(.horizontal, 20).padding(.top, 4).padding(.bottom, 20)
                    .background(GeometryReader { geometry in Color.clear.preference(key: InspectorSheetSize.self, value: ["content": geometry.size.height]) })
            }.id(readingSection).accessibilityIdentifier("puntivia.sheetReading")
        }.frame(maxWidth: .infinity, maxHeight: .infinity).background(UI.color(.pvSurface))
            .overlay(alignment: .top) {
                if let notification {
                    InspectorNotificationView(notification: notification).padding(.top, sizes["header"] ?? 64)
                }
            }
            .foregroundColor(UI.color(.pvInk)).accentColor(accent).tint(accent)
            .onPreferenceChange(InspectorSheetSize.self) { sizes = $0 }
            .onDisappear { notification?.clear() }
            .background(InspectorKeyboardDismissArea())
    }
    private func sheetAction(_ title: String, id: String, primary: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(UI.font(14, .semibold)).padding(.horizontal, 14).frame(minHeight: 48)
                .modifier(InspectorButtonSurface(primary: primary, radius: 10, elevation: .navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia." + id)
    }
}
