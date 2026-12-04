import PuntiviaLocation
import SwiftUI
import CoreLocation

/// One editable configuration for every inspector request. Native request-only arguments remain explicit.
@MainActor final class InspectorConfigurationEditor: ObservableObject {
    typealias Option = BaiduLocationSettings.Option
    static let options = Option.allCases.filter { $0 != .singleAddress }
    @Published var draft = BaiduLocationSettings.initial
    @Published var applied = BaiduLocationSettings.initial
    @Published var sharing = false
    @Published var error: String?
    @Published var inputs: [Option: String] = [:]
    @Published var invalid: Set<Option> = []
    private var pendingInputs: Set<Option> = []
    @Published var deadline = ""
    @Published var stale = ""
    @Published var checksStale = true
    private var timingLoaded = false
    private var loaded = false
    @Published var coordinate: CoordinateSystem?
    @Published var overseas: Bool?
    private var launchLoaded = false

    func loadLaunch(_ policy: InspectorMapHost?) {
        guard !launchLoaded, let policy else { return }
        coordinate = policy.preferredSystem()
        overseas = policy.preferredOverseas?()
        launchLoaded = true
    }

    /// An editor owns its unfinished input. Only confirmation replaces the shared draft.
    func workingCopy() -> InspectorConfigurationEditor {
        let copy = InspectorConfigurationEditor()
        copy.accept(self)
        return copy
    }
    func accept(_ copy: InspectorConfigurationEditor) {
        draft = copy.draft; inputs = copy.inputs; invalid = copy.invalid; pendingInputs = copy.pendingInputs
        deadline = copy.deadline; stale = copy.stale; checksStale = copy.checksStale
        timingLoaded = copy.timingLoaded
        coordinate = copy.coordinate; overseas = copy.overseas; launchLoaded = copy.launchLoaded
        loaded = true
    }
    func confirmInputs() -> Bool {
        guard invalid.isEmpty else { return false }
        finishInputs()
        return invalid.isEmpty
    }
    func applyLaunch(_ policy: InspectorMapHost?) {
        if let coordinate, policy?.preferredSystem() != coordinate { policy?.selectSystem(coordinate) }
        if let overseas, policy?.preferredOverseas?() != overseas { policy?.selectOverseas?(overseas) }
    }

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
        timingLoaded = true
    }
    func restorePreferred(_ policy: InspectorMapHost? = nil) {
        draft = .initial; inputs = [:]; invalid = []; pendingInputs = []; error = nil
        deadline = "90"; stale = "30"; checksStale = true; timingLoaded = true
        if coordinate != nil, let baseline = policy?.preferredSystemBaseline { coordinate = baseline }
        if overseas != nil, let baseline = policy?.preferredOverseasBaseline { overseas = baseline }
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
    func changedOptions(from active: BaiduLocationSettings) -> [Option] {
        let before = Self.preview(active), after = Self.preview(draft)
        return Self.options.filter { key in
            let old = before[key.rawValue], new = after[key.rawValue]
            let numeric = key.metadata.domain.contains(":") || key == .desiredAccuracy
            let sameNumber = numeric && old.flatMap(Double.init) != nil && old.flatMap(Double.init) == new.flatMap(Double.init)
            return invalid.contains(key) || (!sameNumber && new != old)
                || key.metadata.domain == "private" && new == "•••" && !draft.hasSameOverride(key, as: active)
        }
    }
    func changed(_ key: Option, from active: BaiduLocationSettings) -> Bool { changedOptions(from: active).contains(key) }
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
    func reset() { draft = .initial; applied = .initial; loaded = false; sharing = false; error = nil; inputs = [:]; invalid = []; pendingInputs = []; timingLoaded = false; launchLoaded = false; coordinate = nil; overseas = nil }
}
