import Foundation

/// Immutable profile copied when the provider starts. Request deadlines are independent.
public struct BaiduLocationSettings {
    public enum Option: String, CaseIterable {
        case desiredAccuracy
        case distanceFilter
        case headingFilter
        case headingCalibration
        case activityType
        case pausesAutomatically
        case backgroundUpdates
        case backgroundIndicator
        case locationTimeout
        case reGeocodeTimeout
        case continuousAddress
        case newReGeocode
        case singleAddress
        case singleNetwork
        case userID
        case indoor
        public var sdkName: String {
            switch self {
            case .desiredAccuracy: return "desiredAccuracy"
            case .distanceFilter: return "distanceFilter"
            case .headingCalibration: return "BMKLocationManagerShouldDisplayHeadingCalibration"
            case .headingFilter: return "headingFilter"
            case .activityType: return "activityType"
            case .pausesAutomatically: return "pausesLocationUpdatesAutomatically"
            case .backgroundUpdates: return "allowsBackgroundLocationUpdates"
            case .backgroundIndicator: return "showsBackgroundLocationIndicator"
            case .locationTimeout: return "locationTimeout"
            case .reGeocodeTimeout: return "reGeocodeTimeout"
            case .continuousAddress: return "locatingWithReGeocode"
            case .newReGeocode: return "isNeedNewVersionReGeocode"
            case .singleAddress: return "requestLocationWithReGeocode"
            case .singleNetwork: return "withNetworkState"
            case .userID: return "userID"
            case .indoor: return "tryIndoorLocation / stopIndoorLocation"
            }
        }
        public func condition(chinese: Bool) -> String {
            switch self {
            case .desiredAccuracy: return chinese ? "选择系统提供的目标精度等级；实际精度以每次定位回包为准。" : "Choose a system accuracy target; each location result reports its actual accuracy estimate."
            case .distanceFilter: return chinese ? "最小位移米数，−1 表示不按距离过滤。系统可能合并更新。" : "Minimum movement in meters, −1 requests no filtering. System may coalesce updates."
            case .headingCalibration: return chinese ? "仅在设备需要校准方向时决定是否显示系统界面。" : "Only consulted when the handset needs heading calibration."
            case .headingFilter: return chinese ? "角度，−1 返回所有方向变化。需方向订阅及支持的硬件。" : "Degrees, −1 for all headings. Requires a heading observer and supported hardware."
            case .activityType: return chinese ? "影响系统对运动和能耗的判断。" : "Guides system power and motion decisions."
            case .pausesAutomatically: return chinese ? "由系统结合活动类型与设备状态判断是否暂停持续更新。" : "The system considers activity type and device state when pausing updates."
            case .backgroundUpdates: return chinese ? "需宿主声明后台定位模式、授权并管理相应生命周期。" : "Requires host UIBackgroundModes location, authorization and an appropriate lifecycle."
            case .backgroundIndicator: return chinese ? "需后台更新及始终授权。" : "Only meaningful with background updates and Always authorization."
            case .locationTimeout: return chinese ? "仅单次，最短 2 秒。从定位授权已明确后开始。" : "Single only, minimum 2 seconds. Starts after authorization is known."
            case .reGeocodeTimeout: return chinese ? "仅单次请求地址时适用，最短 2 秒。" : "Single with reverse geocoding, minimum 2 seconds."
            case .continuousAddress: return chinese ? "仅持续定位。地址依赖网络结果。" : "Continuous only. Returned address depends on the network result."
            case .newReGeocode: return chinese ? "适用于请求逆地理数据时。" : "Only when reverse geocoding was requested."
            case .singleAddress: return chinese ? "单次调用必填参数。未显式配置时由 Puntivia 传关。" : "Required argument to the single request call. Puntivia supplies false when unspecified."
            case .singleNetwork: return chinese ? "单次参数。返回的网络状态与位置来源分别记录。" : "Single-call argument. Reports network state separately from the location source."
            case .userID: return chinese ? "可选，回读脱敏。供应商未发布默认值。" : "Optional, masked in readback. The vendor does not publish a default value."
            case .indoor: return chinese ? "需要真机室内包、蓝牙授权及供应商已采集的建筑。" : "Requires the device indoor package, Bluetooth authorization and a surveyed building."
            }
        }
        public func applies(single: Bool) -> Bool {
            switch self {
            case .distanceFilter, .continuousAddress: return !single
            case .locationTimeout, .reGeocodeTimeout, .singleAddress, .singleNetwork: return single
            default: return true
            }
        }
        public var metadata: Metadata {
            switch self {
            case .desiredAccuracy: return Metadata("目标水平精度", "Desired horizontal accuracy", "navigation|best|10|100|1000|3000|reduced", "best", nil, nil)
            case .distanceFilter: return Metadata("最小位移", "Distance filter", "m:-1:2147483647", "-1", nil, nil)
            case .headingCalibration: return Metadata("显示方向校准界面", "Display heading calibration", "bool", "undocumented", nil, nil)
            case .headingFilter: return Metadata("朝向变化阈值", "Heading filter", "°:-1:360", "1", nil, nil)
            case .activityType: return Metadata("活动类型", "Activity type", "other|automotive|fitness|otherNavigation|airborne", "automotive", "other", "other")
            case .pausesAutomatically: return Metadata("允许自动暂停", "Allow automatic pauses", "system|true|false", "false", nil, nil)
            case .backgroundUpdates: return Metadata("允许后台更新", "Allow background updates", "bool", "false", nil, nil)
            case .backgroundIndicator: return Metadata("后台定位指示器", "Background indicator", "bool", "false", nil, nil)
            case .locationTimeout: return Metadata("SDK 单次定位超时", "SDK single location timeout", "s:2:2147483647", "10", nil, nil)
            case .reGeocodeTimeout: return Metadata("SDK 单次逆地理超时", "SDK single address timeout", "s:2:2147483647", "10", nil, nil)
            case .continuousAddress: return Metadata("持续定位返回地址", "Continuous reverse geocoding", "bool", "true", nil, "false")
            case .newReGeocode: return Metadata("新版逆地理数据", "Updated reverse geocoding", "bool", "true", nil, nil)
            case .singleAddress: return Metadata("单次定位请求地址", "Single request address", "bool", "argument", "false", nil)
            case .singleNetwork: return Metadata("单次定位请求网络状态", "Single request network state", "bool", "argument", "false", nil)
            case .userID: return Metadata("供应商用户标识", "Provider user ID", "private", "undocumented", nil, nil)
            case .indoor: return Metadata("尝试高精度室内定位", "Try high-accuracy indoor positioning", "bool", "false", nil, nil)
            }
        }
    }
    public struct Metadata {
        public let chinese, english, domain, vendorDefault: String
        public let single, watch: String?
        init(_ chinese: String, _ english: String, _ domain: String, _ vendorDefault: String, _ single: String?, _ watch: String?) {
            self.chinese = chinese; self.english = english; self.domain = domain
            self.vendorDefault = vendorDefault; self.single = single; self.watch = watch
        }
        public var choices: [String] {
            if domain == "bool" { return ["true", "false"] }
            return domain.contains("|") ? domain.components(separatedBy: "|") : []
        }
    }
    public let usesVendorDefaults: Bool
    private var overrides = [Option: String]()
    private var omitted = Set<Option>()
    public func followingSDK(_ key: Option) -> Self {
        var result = self
        result.overrides[key] = nil
        result.omitted.insert(key)
        return result
    }
    public func followsSDK(_ key: Option) -> Bool { omitted.contains(key) }
    private init(vendor: Bool) { usesVendorDefaults = vendor }
    public static var initial: Self { Self(vendor: false) }
    public static var vendorDefaults: Self { Self(vendor: true) }
    public func overrides(_ key: Option) -> Bool { overrides[key] != nil || omitted.contains(key) }
    public func with(_ key: Option, _ value: String?) throws -> Self {
        var result = self
        result.omitted.remove(key)
        guard let value else { result.overrides[key] = nil; return result }
        let meta = key.metadata
        let valid: Bool
        if key == .desiredAccuracy { valid = meta.choices.contains(value) || Double(value).map { $0.isFinite && $0 > 0 } == true }
        else if !meta.choices.isEmpty { valid = meta.choices.contains(value) }
        else if meta.domain == "private" { valid = !value.isEmpty }
        else {
            let bounds = meta.domain.components(separatedBy: ":")
            guard let number = Double(value), number.isFinite, let min = Double(bounds[1]), let max = Double(bounds[2]) else {
                throw LocationProblem("invalidOption", stage: key.rawValue)
            }
            valid = (min...max).contains(number) && (number >= 0 || number == -1)
                && (bounds[0] != "s" || number.rounded() == number)
        }
        guard valid else { throw LocationProblem("invalidOption", stage: key.rawValue) }
        result.overrides[key] = value
        return result
    }
    func arguments(single: Bool) -> [String: String] {
        var result = [String: String]()
        for key in Option.allCases where key.applies(single: single) && !omitted.contains(key) {
            let initial = single ? key.metadata.single : key.metadata.watch
            result[key.rawValue] = overrides[key] ?? (usesVendorDefaults ? nil : initial)
        }
        return result
    }
    /// Arguments sent by the selected request path. Private values are redacted.
    public func recordedArguments(single: Bool) -> [String: String] {
        var result = arguments(single: single)
        if result["userID"] != nil { result["userID"] = "•••" }
        return result
    }
    /// Compares two drafts without exposing private option contents.
    public func hasSameOverride(_ key: Option, as other: Self) -> Bool {
        overrides[key] == other.overrides[key] && followsSDK(key) == other.followsSDK(key)
    }
    public func preview(single: Bool) -> [String: String] {
        let args = arguments(single: single)
        var result = [String: String]()
        for key in Option.allCases {
            let value = args[key.rawValue]
            if !key.applies(single: single) { result[key.rawValue] = "—" }
            else if key == .userID && value != nil { result[key.rawValue] = "•••" }
            else { result[key.rawValue] = value ?? key.metadata.vendorDefault }
        }
        return result
    }
}

public struct ProviderConfiguration {
    public let configuredAt = Date()
    public let processID = ProcessInfo.processInfo.processIdentifier
    /// Version reported by the linked location kit at configuration readback.
    public let providerVersion: String
    public let attempt: Int
    public let single, usesVendorDefaults: Bool
    public let overrides: Set<BaiduLocationSettings.Option>
    public let coordinateSystem: CoordinateSystem
    /// Arguments submitted for this service. Private values are redacted.
    public let arguments: [String: String]
    public let values: [String: String]
}

public struct ProviderObservation {
    public let coordinate: GeoPoint?
    public let attempt, sequence: Int
    public let receivedAt: Date
    public let sampledAt: Date?
    public let accuracyMeters: Double?
    public let source: LocationDetails.Source
    /// Authorization observed at receipt. Source flags stay absent when the provider omits them.
    public let permission: LocationAccess.Permission
    public let simulatedBySoftware, producedByAccessory: Bool?
    public let outcome: String
    public let nativeCode: Int?
    public let floor, buildingID, buildingName: String?
    /// A snapshot of this callback, never substituted with the latest accepted location.
    public internal(set) var details: LocationDetails? = nil
    /// Logical requests observing this exact callback.
    public internal(set) var requestIDs: [Int] = []
}
