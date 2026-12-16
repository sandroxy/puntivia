import SwiftUI
import UIKit

/// Field semantics choose the keyboard and validation, independently of the surrounding surface.
enum InspectorInputKind {
    case text, search, number, integer, coordinate, vertices, secret
    var keyboard: UIKeyboardType {
        switch self { case .number, .integer: return .numbersAndPunctuation; default: return .default }
    }
    func problem(_ text: String, t: InspectorText) -> String? {
        let value = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if value.isEmpty { return t("input_required") }
        switch self {
        case .number:
            return Double(value).map { $0.isFinite } == true ? nil : t("input_number")
        case .integer:
            return Int(value) == nil ? t("input_integer") : nil
        case .coordinate, .vertices:
            let lines = self == .vertices ? value.components(separatedBy: .newlines).filter { !$0.isEmpty } : [value]
            for line in lines {
                guard (try? InspectorCoordinateText.parse(line, system: .gcj02)) != nil else { return t("input_coordinate_error") }
            }
            return nil
        default: return nil
        }
    }
}

/// The native editor keeps selection, composing text and clear-button behavior intact.
@MainActor struct InspectorInputField: View {
    let t: InspectorText
    let title: String
    let placeholder: String
    let id: String
    @Binding var text: String
    var kind: InspectorInputKind = .text
    var unit = ""
    var helper = ""
    var error: String?
    var embedded = false
    var showsLabel = true
    var next = false
    var validation: ((String) -> String?)?
    var submitted: (() -> Void)?
    @Environment(\.inspectorAccent) private var accent
    @Environment(\.isEnabled) private var enabled
    @State private var focused = false
    @State private var revealed = false
    @State private var composing = false
    @State private var localError: String?
    @ScaledMetric(relativeTo: .body) private var scaledLineHeight: CGFloat = 24
    private var lineHeight: CGFloat { min(scaledLineHeight, 24 * InspectorStyle.maximumTextScale) }
    private var problem: String? { error ?? localError }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if showsLabel && kind != .search {
                Text(title).font(InspectorToolComponents.font(13, .medium)).foregroundColor(Color(uiColor: .pvSub))
            }
            HStack(spacing: 8) {
                if kind == .search {
                    Image(systemName: "magnifyingglass").font(.system(size: 17)).foregroundColor(Color(uiColor: .pvSub)).accessibilityHidden(true)
                }
                if kind == .vertices {
                    ZStack(alignment: .topLeading) {
                        if text.isEmpty {
                            Text(placeholder).font(InspectorToolComponents.font(15)).foregroundColor(Color(uiColor: .pvMuted))
                                .allowsHitTesting(false).accessibilityHidden(true)
                        }
                        InspectorMultilineEntry(text: $text, focused: $focused, composing: $composing, title: title, id: id,
                            accent: UIColor(accent), enabled: enabled, onSubmit: finish)
                    }.frame(height: max(96, lineHeight * 4))
                } else {
                    InspectorTextEntry(text: $text, focused: $focused, composing: $composing, title: title, placeholder: placeholder, id: id,
                        kind: kind, revealed: revealed, next: next, accent: UIColor(accent), enabled: enabled, onSubmit: finish)
                        .frame(height: max(48, lineHeight + 24))
                }
                if !unit.isEmpty { Text(unit).font(InspectorToolComponents.font(13)).foregroundColor(Color(uiColor: .pvSub)) }
                if kind == .secret {
                    InspectorInputVisibility(revealed: $revealed, accent: UIColor(accent),
                        title: t(revealed ? "input_hide" : "input_show"), id: id + ".visibility")
                        .frame(width: 48, height: 48)
                }
            }.padding(.horizontal, kind == .search || !embedded ? 12 : 0).padding(.vertical, kind == .vertices ? 12 : 0).frame(minHeight: 48)
                .background {
                    if kind == .search {
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .fill(Color(uiColor: enabled ? .pvSurface : .pvWash))
                    }
                }
                .overlay(alignment: .bottom) {
                    let color = problem != nil ? Color(uiColor: .pvBad) : focused ? accent : Color(uiColor: .pvControlLine)
                    if kind == .search {
                        RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(color, lineWidth: focused || problem != nil ? 1 : 0.5)
                    } else {
                        Rectangle().fill(color).frame(height: focused || problem != nil ? 2 : 0.7)
                    }
                }
            if let message = problem ?? (helper.isEmpty ? nil : helper) {
                Text(message).font(InspectorToolComponents.font(12)).foregroundColor(Color(uiColor: problem == nil ? .pvSub : .pvBad))
                    .fixedSize(horizontal: false, vertical: true).accessibilityIdentifier("puntivia." + id + ".help")
            }
        }.onChange(of: focused) { value in
            if !value && !text.isEmpty { localError = check(text) }
        }.onChange(of: text) { value in
            if !composing && localError != nil { localError = check(value) }
        }
    }
    private func check(_ value: String) -> String? {
        if let validation { return validation(value) }
        return kind == .search || kind == .text || kind == .secret ? nil : kind.problem(value, t: t)
    }
    private func finish() -> Bool {
        localError = check(text)
        guard localError == nil else { return false }
        submitted?(); return true
    }
}

private struct InspectorTextEntry: UIViewRepresentable {
    @Binding var text: String
    @Binding var focused: Bool
    @Binding var composing: Bool
    let title: String, placeholder: String, id: String
    let kind: InspectorInputKind
    let revealed: Bool, next: Bool
    let accent: UIColor
    let enabled: Bool
    let onSubmit: () -> Bool
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> UITextField {
        let field = UITextField()
        field.borderStyle = .none; field.backgroundColor = .clear
        field.clearButtonMode = .whileEditing; field.autocorrectionType = .no; field.autocapitalizationType = .none
        field.setContentHuggingPriority(.defaultLow, for: .horizontal)
        field.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        field.delegate = context.coordinator
        field.addTarget(context.coordinator, action: #selector(Coordinator.changed(_:)), for: .editingChanged)
        return field
    }
    func updateUIView(_ field: UITextField, context: Context) {
        context.coordinator.parent = self
        field.font = InspectorStyle.text(15); field.textColor = .pvInk; field.tintColor = accent
        field.isEnabled = enabled; field.keyboardType = kind.keyboard
        field.returnKeyType = kind == .search ? .search : next ? .next : .done
        field.accessibilityLabel = title; field.accessibilityIdentifier = "puntivia." + id
        field.attributedPlaceholder = NSAttributedString(string: placeholder, attributes: [.foregroundColor: UIColor.pvMuted])
        let secure = kind == .secret && !revealed
        if field.isSecureTextEntry != secure {
            let selection = field.selectedTextRange
            field.isSecureTextEntry = secure
            if let selection { field.selectedTextRange = selection }
        }
        if field.markedTextRange == nil && field.text != text {
            field.text = text; context.coordinator.lastText = text
        }
    }
    final class Coordinator: NSObject, UITextFieldDelegate {
        var parent: InspectorTextEntry
        var lastText = ""
        init(_ parent: InspectorTextEntry) { self.parent = parent }
        @objc func changed(_ field: UITextField) {
            parent.composing = field.markedTextRange != nil
            lastText = field.text ?? ""; parent.text = lastText
        }
        func textFieldDidBeginEditing(_ field: UITextField) { parent.focused = true }
        func textFieldDidEndEditing(_ field: UITextField) {
            // Ending editing must not replay old text over a newer selection or a restored draft.
            if (field.text ?? "") != lastText { changed(field) }
            parent.composing = false; parent.focused = false
        }
        func textFieldShouldReturn(_ field: UITextField) -> Bool {
            changed(field)
            if parent.onSubmit() {
                if !parent.next || !InspectorKeyboardDismissGesture.focusNext(after: field) { field.resignFirstResponder() }
            }
            return false
        }
    }
}

private struct InspectorMultilineEntry: UIViewRepresentable {
    @Binding var text: String
    @Binding var focused: Bool
    @Binding var composing: Bool
    let title: String, id: String
    let accent: UIColor
    let enabled: Bool
    let onSubmit: () -> Bool
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> UITextView {
        let view = UITextView(); view.backgroundColor = .clear; view.textContainerInset = .zero
        view.textContainer.lineFragmentPadding = 0; view.delegate = context.coordinator
        view.autocorrectionType = .no; view.autocapitalizationType = .none
        let toolbar = UIToolbar(); toolbar.sizeToFit()
        toolbar.items = [.init(systemItem: .flexibleSpace), .init(barButtonSystemItem: .done, target: context.coordinator, action: #selector(Coordinator.done))]
        view.inputAccessoryView = toolbar; context.coordinator.view = view
        return view
    }
    func updateUIView(_ view: UITextView, context: Context) {
        context.coordinator.parent = self
        view.font = InspectorStyle.text(15); view.textColor = .pvInk; view.tintColor = accent
        view.inputAccessoryView?.tintColor = accent; view.isEditable = enabled
        view.accessibilityLabel = title; view.accessibilityIdentifier = "puntivia." + id
        if view.markedTextRange == nil && view.text != text {
            view.text = text; context.coordinator.lastText = text
        }
    }
    final class Coordinator: NSObject, UITextViewDelegate {
        var parent: InspectorMultilineEntry
        var lastText = ""
        weak var view: UITextView?
        init(_ parent: InspectorMultilineEntry) { self.parent = parent }
        func textViewDidChange(_ view: UITextView) {
            parent.composing = view.markedTextRange != nil; lastText = view.text; parent.text = lastText
        }
        func textViewDidBeginEditing(_ view: UITextView) { parent.focused = true }
        func textViewDidEndEditing(_ view: UITextView) {
            if view.text != lastText { textViewDidChange(view) }
            parent.composing = false; parent.focused = false
        }
        @objc func done() { if parent.onSubmit() { view?.resignFirstResponder() } }
    }
}

/// Editing accessories participate in the editor's focus boundary.
final class InspectorEditingAccessory: UIButton {}

private struct InspectorInputVisibility: UIViewRepresentable {
    @Binding var revealed: Bool
    let accent: UIColor
    let title: String, id: String
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> InspectorEditingAccessory {
        let button = InspectorEditingAccessory(type: .system)
        button.addTarget(context.coordinator, action: #selector(Coordinator.toggle), for: .touchUpInside)
        return button
    }
    func updateUIView(_ button: InspectorEditingAccessory, context: Context) {
        context.coordinator.parent = self
        button.setImage(UIImage(systemName: revealed ? "eye.slash" : "eye", withConfiguration: UIImage.SymbolConfiguration(pointSize: 17)), for: .normal)
        button.tintColor = accent; button.accessibilityLabel = title
        button.accessibilityIdentifier = "puntivia." + id
    }
    final class Coordinator: NSObject {
        var parent: InspectorInputVisibility
        init(_ parent: InspectorInputVisibility) { self.parent = parent }
        @objc func toggle() { parent.revealed.toggle() }
    }
}
