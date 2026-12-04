import SwiftUI
import PuntiviaLocation

@MainActor struct InspectorParameterText {
    typealias Option = BaiduLocationSettings.Option
    let t: InspectorText
    func label(_ key: Option) -> String { key == .continuousAddress ? t("include_address") : t.usesChineseLabels ? key.metadata.chinese : key.metadata.english }
    func textValue(_ value: String) -> String {
        switch value {
        case "true": return t("on_label")
        case "false": return t("off_label")
        case "undocumented": return t("not_published")
        case "argument": return t("arg_required")
        case "system": return t("system_source")
        case "other": return t.usesChineseLabels ? "其他" : "Other"
        case "automotive": return t.usesChineseLabels ? "驾车" : "Automotive"
        case "fitness": return t.usesChineseLabels ? "健身" : "Fitness"
        case "otherNavigation": return t.usesChineseLabels ? "其他导航" : "Other navigation"
        case "airborne": return t.usesChineseLabels ? "航空" : "Airborne"
        case "navigation": return t.usesChineseLabels ? "导航级" : "Best for navigation"
        case "best": return t.usesChineseLabels ? "最高" : "Best"
        case "reduced": return t.usesChineseLabels ? "近似" : "Reduced"
        default: return value
        }
    }
    func value(_ key: Option, _ raw: String?) -> String {
        guard let raw else { return "—" }
        if key == .desiredAccuracy, Double(raw) != nil { return raw + " m" }
        let parts = key.metadata.domain.split(separator: ":")
        return parts.count == 3 && Double(raw) != nil ? raw + " " + parts[0] : textValue(raw)
    }
}
