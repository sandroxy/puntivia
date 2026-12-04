import PuntiviaLocation
import SwiftUI

/// One editable configuration for every inspector request. Native request-only arguments remain explicit.
@MainActor final class InspectorConfigurationEditor: ObservableObject {
    typealias Option = BaiduLocationSettings.Option
    static let options = Option.allCases.filter { $0 != .singleAddress }
    @Published var draft = BaiduLocationSettings.initial
    @Published var field = Option.desiredAccuracy
    @Published var sharing = false
    @Published var error: String?
    private var loaded = false

    static func isSingleOnly(_ key: Option) -> Bool {
        [.locationTimeout, .reGeocodeTimeout, .singleNetwork].contains(key)
    }
    static func arguments(_ settings: BaiduLocationSettings) -> [String: String] {
        settings.recordedArguments(single: false).merging(settings.recordedArguments(single: true)) { first, _ in first }
    }
    static func preview(_ settings: BaiduLocationSettings) -> [String: String] {
        let watch = settings.preview(single: false)
        var once = settings.preview(single: true)
        // The native single request passes false when this required call argument is omitted.
        once[Option.singleNetwork.rawValue] = settings.recordedArguments(single: true)[Option.singleNetwork.rawValue] ?? "false"
        return Dictionary(uniqueKeysWithValues: options.compactMap { key in
            (isSingleOnly(key) ? once : watch)[key.rawValue].map { (key.rawValue, $0) }
        })
    }
    static func settings(_ shared: BaiduLocationSettings, single: Bool) throws -> BaiduLocationSettings {
        // These SDK entry points express the same preference. In particular, SDK defaults must not
        // make a one-shot omit addresses while the continuous manager requests them.
        guard single else { return shared }
        guard let address = shared.preview(single: false)[Option.continuousAddress.rawValue],
              address == "true" || address == "false" else {
            throw LocationProblem("invalidOption", stage: "continuousAddress")
        }
        return try shared.with(.singleAddress, address)
    }
    static func current(_ runtime: PuntiviaLocation) throws -> BaiduLocationSettings {
        var shared = runtime.watchSettings
        let once = runtime.singleSettings
        for key in options where isSingleOnly(key) {
            if once.followsSDK(key) { shared = shared.followingSDK(key) }
            else if once.overrides(key) { shared = try shared.with(key, once.recordedArguments(single: true)[key.rawValue]) }
        }
        return shared
    }
    func load(_ runtime: PuntiviaLocation) {
        guard !loaded else { return }
        // This combines only request-exclusive fields. Shared values always come from the same source.
        do { draft = try Self.current(runtime); loaded = true }
        catch { self.error = error.localizedDescription }
    }
    static func apply(_ shared: BaiduLocationSettings, to runtime: PuntiviaLocation) throws {
        guard !runtime.hasActiveRequests else { throw LocationProblem("activeRequests", stage: "configuration") }
        let once = try settings(shared, single: true)
        runtime.singleSettings = once
        runtime.watchSettings = shared
    }
    func reset() { draft = .initial; loaded = false; sharing = false; error = nil }
}
