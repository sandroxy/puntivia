import UIKit

/// The map accepts whole meters in the same positive, signed 32-bit range on both platforms.
enum InspectorReferenceRadius: Equatable {
    case empty, minimum, wholeNumber, tooLarge, valid(Int)

    init(_ input: String) {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { self = .empty; return }
        let digits = text.dropFirst(text.hasPrefix("-") || text.hasPrefix("+") ? 1 : 0)
        guard !digits.isEmpty, digits.utf8.allSatisfy({ (48...57).contains($0) }) else {
            self = .wholeNumber
            return
        }
        guard !text.hasPrefix("-") else { self = .minimum; return }
        guard let value = Int32(digits) else { self = .tooLarge; return }
        self = value > 0 ? .valid(Int(value)) : .minimum
    }

    var message: String {
        switch self {
        case .empty, .valid: return "input_positive_integer"
        case .minimum: return "radius_minimum"
        case .wholeNumber: return "radius_whole_number"
        case .tooLarge: return "radius_too_large"
        }
    }

    @MainActor static func editor(_ current: Int?, text: InspectorText,
                                  cancel: @escaping () -> Void, commit: @escaping (Int) -> Void) -> UIAlertController {
        let alert = UIAlertController(title: text("target_range"), message: text("input_positive_integer"),
                                      preferredStyle: .alert)
        let confirm = UIAlertAction(title: text("radius_confirm"), style: .default) { [weak alert] _ in
            guard let raw = alert?.textFields?.first?.text, case let .valid(value) = Self(raw) else { return }
            commit(value)
        }
        confirm.isEnabled = current != nil
        alert.addTextField { field in
            field.keyboardType = .numberPad
            field.font = InspectorStyle.text(15)
            field.text = current.map(String.init)
            field.accessibilityIdentifier = "puntivia.radiusInput"
            field.accessibilityLabel = text("radius_metres")
            let clear = addAccessories(to: field, text: text)
            field.addAction(UIAction { [weak alert, weak field] _ in
                guard let field, let alert else { return }
                let raw = field.text ?? ""
                clear.alpha = raw.isEmpty ? 0 : 1
                let result = Self(raw)
                let message = text(result.message)
                if alert.message != message { alert.message = message }
                if case .valid = result { confirm.isEnabled = true } else { confirm.isEnabled = false }
            }, for: .editingChanged)
        }
        alert.addAction(UIAlertAction(title: text("cancel"), style: .cancel) { _ in cancel() })
        alert.addAction(confirm)
        alert.preferredAction = confirm
        return alert
    }

    /// The native clear button can replace the right view. Keep the unit visible while editing.
    @MainActor private static func addAccessories(to field: UITextField, text: InspectorText) -> UIButton {
        let unit = UILabel()
        unit.text = text("input_metres")
        unit.textColor = .secondaryLabel
        unit.font = InspectorStyle.text(13)
        unit.accessibilityIdentifier = "puntivia.radiusUnit"
        let clear = UIButton(type: .system)
        clear.setImage(UIImage(systemName: "xmark.circle.fill", withConfiguration: UIImage.SymbolConfiguration(pointSize: 14)), for: .normal)
        clear.tintColor = .secondaryLabel
        clear.accessibilityLabel = text("input_clear")
        clear.alpha = field.text?.isEmpty == false ? 1 : 0
        clear.addAction(UIAction { [weak field] _ in
            field?.text = ""
            field?.sendActions(for: .editingChanged)
            field?.becomeFirstResponder()
        }, for: .touchUpInside)
        let trailing = UIStackView(arrangedSubviews: [clear, unit])
        trailing.alignment = .center
        trailing.isLayoutMarginsRelativeArrangement = true
        trailing.layoutMargins = UIEdgeInsets(top: 0, left: 4, bottom: 0, right: 6)
        clear.widthAnchor.constraint(equalToConstant: 32).isActive = true
        field.rightView = trailing
        field.rightViewMode = .always
        return clear
    }
}
