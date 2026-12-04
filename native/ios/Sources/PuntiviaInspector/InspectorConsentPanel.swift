import UIKit

/// Optional notice for a standalone map host. The caller supplies its privacy copy and handles the decision.
@MainActor public final class InspectorConsentPanel: UIViewController {
  private let heading: String, message: String, accept: String, cancel: String
  private var decision: ((Bool) -> Void)?
  private weak var notice: UIAlertController?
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
    view.backgroundColor = .clear
    view.accessibilityViewIsModal = true
  }
  public override func viewDidAppear(_ animated: Bool) {
    super.viewDidAppear(animated)
    guard notice == nil, decision != nil else { return }
    let alert = UIAlertController(title: heading, message: message, preferredStyle: .alert)
    let later = UIAlertAction(title: cancel, style: .cancel) { [weak self] _ in self?.finish(false) }
    later.accessibilityIdentifier = "puntivia.consentLater"
    let allow = UIAlertAction(title: accept, style: .default) { [weak self] _ in self?.finish(true) }
    allow.accessibilityIdentifier = "puntivia.consentAllow"
    alert.addAction(later)
    alert.addAction(allow)
    alert.preferredAction = allow
    alert.view.tintColor = presentingViewController?.view.tintColor ?? .pvAccent
    alert.view.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
    notice = alert
    present(alert, animated: true)
  }
  private func finish(_ agree: Bool) {
    guard let choice = decision else { return }
    decision = nil
    // Dismiss both controllers before the host requests system authorization.
    presentingViewController?.dismiss(animated: true) { choice(agree) }
  }
  public override func accessibilityPerformEscape() -> Bool {
    finish(false)
    return true
  }
}
