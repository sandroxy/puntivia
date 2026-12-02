import UIKit

/// Optional notice for a standalone map host. The caller supplies its privacy copy and handles the decision.
@MainActor public final class InspectorConsentPanel: UIViewController {
  private let heading: String, message: String, accept: String, cancel: String
  private var decision: ((Bool) -> Void)?
  public init(
    title: String, message: String, accept: String, cancel: String,
    decision: @escaping (Bool) -> Void
  ) {
    heading = title
    self.message = message
    self.accept = accept
    self.cancel = cancel
    self.decision = decision
    super.init(nibName: nil, bundle: nil)
    modalPresentationStyle = .overFullScreen
    modalTransitionStyle = .crossDissolve
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
  public override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = UIColor(red: 16 / 255, green: 36 / 255, blue: 29 / 255, alpha: 0.36)
    view.accessibilityViewIsModal = true
    let surface = UIScrollView()
    surface.backgroundColor = .pvSurface
    surface.layer.cornerRadius = 20
    surface.layer.cornerCurve = .continuous
    surface.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(surface)
    let stack = UIStackView()
    stack.axis = .vertical
    stack.spacing = 7
    stack.translatesAutoresizingMaskIntoConstraints = false
    surface.addSubview(stack)
    let title = UILabel()
    let body = UILabel()
    title.text = heading
    title.font = InspectorStyle.text(21, .semibold)
    title.textColor = .pvInk
    body.text = message
    body.font = InspectorStyle.text(13)
    body.textColor = .pvSub
    for (label, spacing) in [(title, CGFloat(9)), (body, CGFloat(15))] {
      label.numberOfLines = 0
      label.adjustsFontForContentSizeCategory = true
      stack.addArrangedSubview(label)
      stack.setCustomSpacing(spacing, after: label)
    }
    let palette = InspectorPalette(accent: presentingViewController?.view.tintColor ?? .pvAccent)
    for (text, confirm) in [(accept, true), (cancel, false)] {
      let button = UIButton(type: .system)
      button.tintColor = palette.accent
      var c = UIButton.Configuration.filled()
      c.title = text
      c.background.cornerRadius = 13
      c.cornerStyle = .fixed
      c.titleTextAttributesTransformer = .init { old in
        var a = old
        a.font = InspectorStyle.text(14, .semibold)
        return a
      }
      button.configuration = c
      InspectorStyle.action(button, primary: confirm)
      button.accessibilityIdentifier = "puntivia." + (confirm ? "consentAllow" : "consentLater")
      button.addAction(UIAction { [weak self] _ in self?.finish(confirm) }, for: .touchUpInside)
      stack.addArrangedSubview(button)
      button.heightAnchor.constraint(greaterThanOrEqualToConstant: 46).isActive = true
    }
    let safe = view.safeAreaLayoutGuide
    let width = surface.widthAnchor.constraint(equalTo: safe.widthAnchor, constant: -52)
    width.priority = .defaultHigh
    let height = surface.heightAnchor.constraint(equalTo: stack.heightAnchor, constant: 38)
    height.priority = .defaultHigh
    NSLayoutConstraint.activate([
      surface.centerXAnchor.constraint(equalTo: safe.centerXAnchor),
      surface.centerYAnchor.constraint(equalTo: view.centerYAnchor),
      width, surface.widthAnchor.constraint(lessThanOrEqualToConstant: 330),
      surface.widthAnchor.constraint(lessThanOrEqualTo: safe.widthAnchor, constant: -32),
      height, surface.heightAnchor.constraint(lessThanOrEqualTo: safe.heightAnchor, constant: -16),
      stack.leadingAnchor.constraint(
        equalTo: surface.contentLayoutGuide.leadingAnchor, constant: 19),
      stack.trailingAnchor.constraint(
        equalTo: surface.contentLayoutGuide.trailingAnchor, constant: -19),
      stack.topAnchor.constraint(equalTo: surface.contentLayoutGuide.topAnchor, constant: 19),
      stack.bottomAnchor.constraint(
        equalTo: surface.contentLayoutGuide.bottomAnchor, constant: -19),
      stack.widthAnchor.constraint(equalTo: surface.frameLayoutGuide.widthAnchor, constant: -38),
    ])
  }
  private func finish(_ agree: Bool) {
    guard let choice = decision else { return }
    decision = nil
    dismiss(animated: true) { choice(agree) }
  }
  public override func accessibilityPerformEscape() -> Bool {
    finish(false)
    return true
  }
}
