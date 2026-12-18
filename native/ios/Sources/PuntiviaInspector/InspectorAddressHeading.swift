import PuntiviaMap
import SwiftUI

/// Both surfaces keep the original address. A unique street can follow a township omitted from the administrative fields.
enum InspectorAddressLines {
  static func region(in line: String, province: String?, city: String?, district: String?, street: String? = nil) -> String? {
    var prefix = ""
    for part in [province, city, district].compactMap({ $0 }) where !prefix.hasSuffix(part) {
      prefix += part
    }
    guard !prefix.isEmpty, line.hasPrefix(prefix), line.count > prefix.count,
          let last = prefix.unicodeScalars.last, (0x4E00...0x9FFF).contains(last.value) else { return nil }
    if let street, !street.isEmpty {
      let rest = line.dropFirst(prefix.count)
      if let start = rest.range(of: street)?.lowerBound, start == rest.range(of: street, options: .backwards)?.lowerBound {
        return String(line[..<start])
      }
    }
    return prefix
  }

  static func region(_ address: PlaceAddress) -> String? {
    region(in: address.formatted, province: address.province, city: address.city, district: address.district, street: address.street)
  }
}

struct InspectorAddressHeading: View {
  let address: PlaceAddress

  var body: some View {
    let line = address.formatted
    let region = InspectorAddressLines.region(address)
    VStack(alignment: .leading, spacing: 8) {
      if let region {
        HStack(spacing: 5) {
          InspectorToolComponents.icon("pin", 16).foregroundColor(.accentColor)
          Text(region).font(InspectorToolComponents.font(15, .medium))
            .foregroundColor(InspectorToolComponents.color(.pvSub))
        }
      }
      Text(String(line.dropFirst(region?.count ?? 0)))
        .font(InspectorToolComponents.font(24, .semibold)).lineSpacing(4)
    }
    .fixedSize(horizontal: false, vertical: true)
    .frame(maxWidth: .infinity, alignment: .leading)
    .padding(.top, 22).padding(.bottom, 6)
    .accessibilityElement(children: .ignore).accessibilityLabel(line)
    .accessibilityIdentifier("puntivia.nearbyAddress")
  }
}
