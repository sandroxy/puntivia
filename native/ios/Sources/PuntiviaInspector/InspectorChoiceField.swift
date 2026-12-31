import SwiftUI

private struct InspectorSheetContentKey: EnvironmentKey { static let defaultValue = false }
extension EnvironmentValues {
    var inspectorSheetContent: Bool {
        get { self[InspectorSheetContentKey.self] }
        set { self[InspectorSheetContentKey.self] = newValue }
    }
}
struct InspectorSheetSize: PreferenceKey {
    static let defaultValue: [String: CGFloat] = [:]
    static func naturalHeight(_ sizes: Value) -> CGFloat {
        (sizes["header"] ?? 64) + (sizes["content"] ?? 160) + 8
    }
    static func reduce(value: inout [String: CGFloat], nextValue: () -> [String: CGFloat]) {
        value.merge(nextValue(), uniquingKeysWith: { _, next in next })
    }
}

/// Inline choices and the root dock share the same lens, gesture arbitration and cancellation rules.
@MainActor private struct InspectorTaskStrip: UIViewRepresentable {
    let title: String
    let names: [String]
    let ids: [String]
    let selected: Int
    let palette: InspectorPalette
    let choose: (Int) -> Void
    @Environment(\.colorScheme) private var scheme

    func makeUIView(context: Context) -> InspectorDock { InspectorDock() }

    func updateUIView(_ strip: InspectorDock, context: Context) {
        strip.overrideUserInterfaceStyle = scheme == .dark ? .dark : .light
        strip.commit = choose
        strip.configure(names: names, identifiers: ids.map { "puntivia.quick." + $0 },
                        selected: selected, palette: palette, title: title)
    }

    static func dismantleUIView(_ strip: InspectorDock, coordinator: ()) {
        strip.control.close()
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
    var valueButton = false
    @Environment(\.inspectorPalette) private var palette
    @Environment(\.sizeCategory) private var category
    let choose: (Int) -> Void
    @State private var presented = false
    @State private var pending: Int?
    private func open() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        pending = nil
        presented = true
    }

    private func selectTask(_ item: Int) {
        guard item != index else { return }
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        choose(item)
    }

    private var tasks: some View {
        let font = InspectorStyle.text(13, .semibold)
        let widest = names.map { ($0 as NSString).size(withAttributes: [.font: font]).width }.max() ?? 0
        let minimum = ceil(widest + 14) * CGFloat(names.count) + 8
        let strip = InspectorTaskStrip(title: title, names: names, ids: ids, selected: index,
                                       palette: palette, choose: selectTask)
            .frame(minWidth: minimum, maxWidth: .infinity).frame(height: max(56, ceil(font.lineHeight) + 24))
        return Group {
            if #available(iOS 16, *) {
                ViewThatFits(in: .horizontal) { strip; wrappedChoices }
            } else if category.isAccessibilityCategory || !t.usesChineseLabels {
                wrappedChoices
            } else {
                strip
            }
        }
    }

    private var wrappedChoices: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4),
                                 count: category.isAccessibilityCategory ? 1 : 2), spacing: 4) {
            ForEach(names.indices, id: \.self) { item in
                let active = item == index
                Button { selectTask(item) } label: {
                    Text(names[item]).font(UI.font(13, active ? .semibold : .regular))
                        .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                        .foregroundColor(UI.color(active ? palette.selectedInk : palette.dockText))
                        .padding(.horizontal, 4).padding(.vertical, 6)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(Capsule().fill(active ? UI.color(palette.selected) : .clear))
                        .contentShape(Capsule())
                }.buttonStyle(InspectorPressStyle()).accessibilityLabel(title)
                    .accessibilityValue(names[item]).accessibilityAddTraits(active ? .isSelected : [])
                    .accessibilityIdentifier("puntivia.quick." + ids[item])
            }
        }.padding(4).background(RoundedRectangle(cornerRadius: 24).fill(UI.color(palette.dock)))
    }

    var body: some View {
        Group {
            if taskSwitch, names.indices.contains(index) {
                tasks
            } else if valueButton, names.indices.contains(index) {
                VStack(alignment: .leading, spacing: 9) {
                    Text(title).font(UI.font(13, .medium)).foregroundColor(UI.color(.pvSub))
                        .fixedSize(horizontal: false, vertical: true)
                    Button(action: open) {
                        HStack(spacing: 8) {
                            Text(names[index]).font(Font(InspectorStyle.monospaced(20, .semibold))).tracking(-0.7)
                                .lineLimit(1).minimumScaleFactor(0.68)
                            UI.icon("down", 22)
                        }
                        .padding(.horizontal, 13).padding(.vertical, 6).frame(minHeight: 48)
                        .modifier(InspectorButtonSurface(radius: 12, elevation: .onFace))
                    }
                    .accessibilityIdentifier("puntivia." + id)
                    .accessibilityLabel(title).accessibilityValue(names[index])
                }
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
    var readings: [String] = []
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
                        if readings.indices.contains(item) {
                            Text(readings[item]).font(UI.font(14,.medium)).monospacedDigit()
                                .foregroundColor(UI.color(.pvInk)).multilineTextAlignment(.trailing)
                        }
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
    var readingBack: (() -> Void)? = nil
    var tallReading = false
    var doneTitle: String? = nil
    @ViewBuilder let content: () -> Content
    @Environment(\.inspectorAccent) private var accent
    @Environment(\.inspectorSheetScheme) private var sheetScheme
    @State private var sizes: [String: CGFloat] = [:]
    private var naturalHeight: CGFloat { InspectorSheetSize.naturalHeight(sizes) }
    private var compactLimit: CGFloat { UIScreen.main.bounds.height * (tallReading ? 0.78 : 0.6) }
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
                if let readingBack {
                    Button(action:readingBack) {
                        Image(systemName:"chevron.left").font(.system(size:17,weight:.medium))
                            .frame(width:48,height:48).contentShape(Circle())
                    }.buttonStyle(InspectorPressStyle()).padding(.leading,-10).padding(.trailing,-8)
                        .accessibilityLabel(t("back")).accessibilityIdentifier("puntivia.sheetBack")
                }
                if confirm != nil { sheetAction(t("cancel"), id: "sheetCancel", primary: false, action: close) }
                Text(title).font(Font(InspectorStyle.display(confirm == nil ? 23 : 19, chinese: t.usesChineseLabels))).accessibilityAddTraits(.isHeader)
                    .frame(maxWidth: .infinity, alignment: confirm == nil ? .leading : .center)
                    .accessibilityIdentifier("puntivia.sheetHeader")
                    .accessibilityAction(.escape, close)
                if let confirm { sheetAction(t("confirm"), id: "sheetConfirm", primary: true, action: confirm) }
                else if let doneTitle { sheetAction(doneTitle, id: "sheetDone", primary: false, action: close) }
            }.frame(minHeight: 48).padding(.horizontal, 20).padding(.top, 20)
                .background(GeometryReader { geometry in Color.clear.preference(key: InspectorSheetSize.self, value: ["header": geometry.size.height]) })
            ScrollView {
                VStack(alignment: .leading, spacing: 0, content: content).environment(\.inspectorSheetContent, true)
                    .padding(.horizontal, 20).padding(.top, 4).padding(.bottom, 20)
                    .background(GeometryReader { geometry in Color.clear.preference(key: InspectorSheetSize.self, value: ["content": geometry.size.height]) })
            }.coordinateSpace(name:"inspectorSheetViewport")
                .id(readingSection).accessibilityIdentifier("puntivia.sheetReading")
        }.frame(maxWidth: .infinity, maxHeight: .infinity).background(UI.color(.pvSurface))
            .overlay(alignment: .top) {
                if let notification {
                    InspectorNotificationView(notification: notification).padding(.top, sizes["header"] ?? 64)
                }
            }
            .foregroundColor(UI.color(.pvInk)).accentColor(accent).tint(accent)
            .preferredColorScheme(sheetScheme)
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
