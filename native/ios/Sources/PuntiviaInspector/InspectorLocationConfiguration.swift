import PuntiviaLocation
import SwiftUI
import CoreLocation

/// One editable configuration for every inspector request. Native request-only arguments remain explicit.
@MainActor final class InspectorConfigurationEditor: ObservableObject {
    typealias Option = BaiduLocationSettings.Option
    static let options = Option.allCases.filter { $0 != .singleAddress }
    @Published var draft = BaiduLocationSettings.initial
    @Published var applied = BaiduLocationSettings.initial
    @Published var field = Option.desiredAccuracy
    @Published var sharing = false
    @Published var error: String?
    @Published var inputs: [Option: String] = [:]
    @Published var invalid: Set<Option> = []
    private var pendingInputs: Set<Option> = []
    @Published var deadline = ""
    @Published var stale = ""
    @Published var checksStale = true
    private var timingLoaded = false
    private var savedDeadline = "", savedStale = ""
    private var loaded = false

    static func isSingleOnly(_ key: Option) -> Bool {
        [.locationTimeout, .reGeocodeTimeout, .singleNetwork].contains(key)
    }
    static func arguments(_ settings: BaiduLocationSettings) -> [String: String] {
        settings.recordedArguments(single: false).merging(settings.recordedArguments(single: true)) { first, _ in first }
    }
    static func preview(_ settings: BaiduLocationSettings) -> [String: String] {
        var watch = settings.preview(single: false)
        if watch[Option.pausesAutomatically.rawValue] == "system" {
            watch[Option.pausesAutomatically.rawValue] = CLLocationManager().pausesLocationUpdatesAutomatically ? "true" : "false"
        }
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
        // This combines only request-exclusive fields. Shared values always come from the same source.
        do {
            applied = try Self.current(runtime)
            if !loaded { draft = applied; loaded = true }
        }
        catch { self.error = error.localizedDescription }
    }
    func loadTiming(_ policy: InspectorRequestPolicy) {
        guard !timingLoaded else { return }
        deadline = Self.seconds(policy.firstFixTimeoutMs)
        checksStale = policy.staleAfterMs != nil
        stale = policy.staleAfterMs.map(Self.seconds) ?? ""
        savedDeadline = deadline; savedStale = stale
        timingLoaded = true
    }
    func restorePreferred() {
        draft = .initial; inputs = [:]; invalid = []; pendingInputs = []; error = nil
        deadline = "90"; stale = "30"; checksStale = true; timingLoaded = true
        savedDeadline = deadline; savedStale = stale
    }
    func input(_ key: Option) -> String {
        if let input = inputs[key] { return input }
        if key.metadata.domain == "private" { return "" }
        let value = Self.preview(draft)[key.rawValue] ?? ""
        return ["undocumented", "argument", "—"].contains(value) ? "" : value
    }
    func edit(_ key: Option, _ input: String) {
        inputs[key] = input
        do {
            if key.metadata.domain == "private" && input.isEmpty { draft = draft.followingSDK(key) }
            else { draft = try draft.with(key, key.metadata.domain == "private" ? input : input.trimmingCharacters(in: .whitespacesAndNewlines)) }
            invalid.remove(key)
        } catch { invalid.insert(key) }
    }
    func typeInput(_ key: Option, _ input: String) {
        inputs[key] = input; pendingInputs.insert(key)
        do {
            if !(key.metadata.domain == "private" && input.isEmpty) {
                _ = try draft.with(key, key.metadata.domain == "private" ? input : input.trimmingCharacters(in: .whitespacesAndNewlines))
            }
            invalid.remove(key)
        } catch { invalid.insert(key) }
    }
    func finishInputs() {
        for key in pendingInputs {
            if invalid.remove(key) != nil { inputs[key] = nil }
            else if let input = inputs[key] { edit(key, input) }
        }
        pendingInputs = []
    }
    func finishTiming() {
        guard timingLoaded else { return }
        if Self.millis(deadline) != nil { savedDeadline = deadline } else { deadline = savedDeadline }
        if checksStale {
            if Self.millis(stale) != nil { savedStale = stale }
            else { stale = savedStale; if stale.isEmpty { checksStale = false } }
        }
    }
    func changed(_ key: Option, from active: BaiduLocationSettings) -> Bool {
        let before = Self.preview(active)[key.rawValue], after = Self.preview(draft)[key.rawValue]
        let numeric = key.metadata.domain.contains(":") || key == .desiredAccuracy
        let sameNumber = numeric && before.flatMap(Double.init) != nil && before.flatMap(Double.init) == after.flatMap(Double.init)
        return invalid.contains(key) || (!sameNumber && after != before)
            || key.metadata.domain == "private" && Self.preview(draft)[key.rawValue] == "•••" && !draft.hasSameOverride(key, as: active)
    }
    static func seconds(_ ms: Int) -> String { NSDecimalNumber(value: ms).dividing(by: 1000).stringValue }
    static func millis(_ text: String) -> Int? {
        guard let value = Decimal(string: text, locale: Locale(identifier: "en_US_POSIX")),
              let parsed = Double(text), parsed.isFinite else { return nil }
        let ms = NSDecimalNumber(decimal: value * 1000)
        let integer = ms.intValue
        guard integer > 0, integer <= Int32.max, ms == NSDecimalNumber(value: integer) else { return nil }
        return integer
    }
    var timingValid: Bool { Self.millis(deadline) != nil && (!checksStale || Self.millis(stale) != nil) }
    func applyTiming(_ policy: InspectorRequestPolicy) {
        guard let first = Self.millis(deadline), timingValid else { return }
        policy.firstFixTimeoutMs = first
        policy.staleAfterMs = checksStale ? Self.millis(stale) : nil
    }
    static func apply(_ shared: BaiduLocationSettings, to runtime: PuntiviaLocation) throws {
        guard !runtime.hasActiveRequests else { throw LocationProblem("activeRequests", stage: "configuration") }
        let once = try settings(shared, single: true)
        runtime.singleSettings = once
        runtime.watchSettings = shared
    }
    func reset() { draft = .initial; applied = .initial; loaded = false; sharing = false; error = nil; inputs = [:]; invalid = []; pendingInputs = []; timingLoaded = false }
}
