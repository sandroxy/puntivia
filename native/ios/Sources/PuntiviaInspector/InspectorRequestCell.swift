import UIKit

@MainActor final class InspectorRequestCell: UITableViewCell {
    private let name = UILabel(), readout = UILabel(), caption = UILabel()
    override init(style: UITableViewCell.CellStyle, reuseIdentifier: String?) {
        super.init(style: style, reuseIdentifier: reuseIdentifier)
        backgroundColor = UIColor(red: 0.14, green: 0.26, blue: 0.20, alpha: 1)
        name.font = .preferredFont(forTextStyle: .headline)
        readout.font = InspectorStyle.serif(55)
        caption.font = .preferredFont(forTextStyle: .caption1)
        [name, readout, caption].forEach {
            $0.textColor = .pvDockText
            $0.adjustsFontForContentSizeCategory = true
        }
        let labels = UIStackView(arrangedSubviews: [name, readout, caption])
        labels.axis = .vertical
        labels.spacing = 2
        let illustration = UIImageView(image: InspectorStyle.art("chart"))
        illustration.contentMode = .scaleAspectFit
        let row = UIStackView(arrangedSubviews: [labels, illustration])
        row.alignment = .center
        row.spacing = 8
        row.translatesAutoresizingMaskIntoConstraints = false
        contentView.addSubview(row)
        NSLayoutConstraint.activate([
            row.leadingAnchor.constraint(equalTo: contentView.leadingAnchor, constant: 20),
            row.trailingAnchor.constraint(equalTo: contentView.trailingAnchor, constant: -16),
            row.topAnchor.constraint(equalTo: contentView.topAnchor, constant: 16),
            row.bottomAnchor.constraint(equalTo: contentView.bottomAnchor, constant: -16),
            illustration.widthAnchor.constraint(equalToConstant: 90),
            illustration.heightAnchor.constraint(equalToConstant: 90),
        ])
        accessibilityIdentifier = "puntivia.requests"
        isAccessibilityElement = true
        accessibilityTraits = .button
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
    func update(title: String, caption: String, time: String) {
        name.text = title
        readout.text = time
        self.caption.text = caption
        accessibilityLabel = title
        accessibilityValue = caption + " · " + time
    }
}