import SwiftUI

private struct InspectorAccentKey: EnvironmentKey { static let defaultValue = Color(uiColor: .pvAccent) }
extension EnvironmentValues {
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

/// Choices share one sheet regardless of option count. Dismissal alone never writes a value.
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
    var enabled: [Bool] = []
    let choose: (Int) -> Void
    @Environment(\.inspectorAccent) private var accent
    @State private var presented = false
    @State private var pending: Int?
    var body: some View {
        Button { pending = nil; presented = true } label: {
            UI.row(title, value: names.indices.contains(index) ? names[index] : t("unset_value"), hint: hint, icon: "down")
        }.buttonStyle(.plain).toolPanel().accessibilityIdentifier("puntivia." + id)
            .accessibilityValue(names.indices.contains(index) ? names[index] : t("unset_value"))
            .sheet(isPresented: $presented, onDismiss: {
                if let pending { self.pending = nil; choose(pending) }
            }) {
                InspectorSheet(t: t, title: title, close: { presented = false }) {
                    VStack(spacing: 0) {
                        ForEach(names.indices, id: \.self) { item in
                            Button { pending = item; presented = false } label: {
                                HStack(spacing: 12) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(names[item]).font(UI.font(15, item == index ? .semibold : .regular))
                                        if hints.indices.contains(item), !hints[item].isEmpty {
                                            Text(hints[item]).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                                        }
                                    }
                                    Spacer(minLength: 8)
                                    Image(systemName: item == index ? "checkmark.circle.fill" : "circle")
                                        .foregroundColor(item == index ? accent : UI.color(.pvMuted))
                                }.padding(14).frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                                    .contentShape(Rectangle())
                            }.buttonStyle(.plain).disabled(enabled.indices.contains(item) && !enabled[item])
                                .accessibilityIdentifier("puntivia." + ids[item])
                                .accessibilityAddTraits(item == index ? .isSelected : [])
                            if item != names.count - 1 { UI.rule }
                        }
                    }.toolPanel()
                }
            }
    }
}

/// Sheet titles and dismissal stay reachable while long lists scroll underneath.
@MainActor struct InspectorSheet<Content: View>: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let title: String
    let close: () -> Void
    @ViewBuilder let content: () -> Content
    @Environment(\.inspectorAccent) private var accent
    @State private var sizes: [String: CGFloat] = [:]
    private var height: CGFloat { max(180, min((sizes["header"] ?? 64) + (sizes["content"] ?? 160) + 12, UIScreen.main.bounds.height * 0.8)) }
    var body: some View {
        if #available(iOS 16.0, *) {
            panel.presentationDetents([.height(height), .large]).presentationDragIndicator(.visible)
        } else { panel }
    }
    private var panel: some View {
        VStack(spacing: 12) {
            HStack(spacing: 12) {
                Text(title).font(UI.font(21, .semibold)).accessibilityAddTraits(.isHeader)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button(action: close) {
                    Image(systemName: "xmark").font(.system(size: 15, weight: .semibold))
                        .frame(width: 44, height: 44).background(UI.color(.pvWash), in: Circle())
                }.buttonStyle(.plain).accessibilityLabel(t("close")).accessibilityIdentifier("puntivia.sheetClose")
            }.padding(.horizontal, 20).padding(.top, 20)
                .background(GeometryReader { geometry in Color.clear.preference(key: InspectorSheetSize.self, value: ["header": geometry.size.height]) })
            ScrollView {
                content().padding(.horizontal, 20).padding(.bottom, 24)
                    .background(GeometryReader { geometry in Color.clear.preference(key: InspectorSheetSize.self, value: ["content": geometry.size.height]) })
            }
        }.frame(maxWidth: .infinity, maxHeight: .infinity).background(UI.color(.pvCanvas))
            .foregroundColor(UI.color(.pvInk)).accentColor(accent).tint(accent)
            .onPreferenceChange(InspectorSheetSize.self) { sizes = $0 }
    }
}
