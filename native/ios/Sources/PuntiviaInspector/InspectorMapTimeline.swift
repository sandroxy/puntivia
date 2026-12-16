import UIKit

/// Two readings of the same fix. The connector follows the actual row centres,
/// including when a translated label wraps or the user increases the text size.
@MainActor final class InspectorMapTimeline: UIStackView {
  private let sampled = UILabel(), received = UILabel(), interval = UILabel()
  private let note = UIStackView()
  private let sampleLabel = UILabel(), receiptLabel = UILabel()
  private let first = UIView(), last = UIView()

  init() {
    super.init(frame: .zero)
    axis = .vertical
    let line = UIView()
    line.backgroundColor = .pvMuted
    line.alpha = 0.5
    line.translatesAutoresizingMaskIntoConstraints = false
    addSubview(line)
    for (dot, label, value, key) in [(first, sampleLabel, sampled, "sampled"), (last, receiptLabel, received, "received")] {
      dot.layer.cornerRadius = 3
      dot.backgroundColor = .pvEtch
      label.font = InspectorStyle.text(13, .medium)
      label.textColor = .pvSub
      label.numberOfLines = 0
      value.textAlignment = .right
      value.setContentCompressionResistancePriority(.required, for: .horizontal)
      value.accessibilityIdentifier = "puntivia.mapFact." + key
      for item in [label, value] { item.adjustsFontForContentSizeCategory = true }
      let row = UIStackView(arrangedSubviews: [dot, label, value])
      row.alignment = .center
      row.spacing = 12
      row.isLayoutMarginsRelativeArrangement = true
      row.directionalLayoutMargins = .init(top: 7, leading: 0, bottom: 7, trailing: 0)
      row.heightAnchor.constraint(greaterThanOrEqualToConstant: 36).isActive = true
      dot.widthAnchor.constraint(equalToConstant: 6).isActive = true
      dot.heightAnchor.constraint(equalToConstant: 6).isActive = true
      addArrangedSubview(row)
    }
    NSLayoutConstraint.activate([
      line.widthAnchor.constraint(equalToConstant: 1),
      line.centerXAnchor.constraint(equalTo: first.centerXAnchor),
      line.topAnchor.constraint(equalTo: first.centerYAnchor),
      line.bottomAnchor.constraint(equalTo: last.centerYAnchor),
    ])
    interval.accessibilityIdentifier = "puntivia.mapInterval"
    interval.font = InspectorStyle.text(12)
    interval.textColor = .pvMuted
    interval.numberOfLines = 0
    interval.adjustsFontForContentSizeCategory = true
    note.addArrangedSubview(interval)
    note.isLayoutMarginsRelativeArrangement = true
    note.directionalLayoutMargins = .init(top: 6, leading: 18, bottom: 4, trailing: 0)
    addArrangedSubview(note)
  }
  @available(*, unavailable) required init(coder: NSCoder) { fatalError() }

  func render(_ sample: InspectorText.MapSample?, text: InspectorText) {
    isHidden = sample == nil
    guard let sample else { return }
    sampleLabel.text = text("sampled")
    receiptLabel.text = text("received")
    sampled.text = sample.sampled ?? text("field_absent")
    sampled.font = sample.sampled == nil ? InspectorStyle.text(13) : InspectorStyle.monospaced(15, .medium)
    sampled.textColor = sample.sampled == nil ? .pvMuted : .pvInk
    first.backgroundColor = sample.sampled == nil ? .pvMuted : .pvEtch
    received.text = sample.received
    received.font = InspectorStyle.monospaced(15, .medium)
    received.textColor = .pvInk
    interval.text = sample.interval
    note.isHidden = sample.interval == nil
  }
}
