package com.sandrox.puntivia.location;

import com.baidu.location.LocationClientOption;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Immutable settings for the next client. Single and continuous profiles are independent. */
public final class BaiduLocationSettings {
    public enum Option {
        PURPOSE("场景预设", "Location purpose", "SignIn|Sport|Transport", "—", null, null),
        MODE("定位模式", "Location mode", "Hight_Accuracy|Battery_Saving|Device_Sensors|Fuzzy_Locating", "—", "Hight_Accuracy", "Hight_Accuracy"),
        FIRST_FIX("首次返回策略", "First fix strategy", "SPEED_IN_FIRST_LOC|ACCURACY_IN_FIRST_LOC", "SPEED_IN_FIRST_LOC", "ACCURACY_IN_FIRST_LOC", "ACCURACY_IN_FIRST_LOC"),
        ONCE("SDK 单次定位", "SDK one-shot", "bool", "false", "true", "false"),
        SCAN_MS("扫描间隔", "Scan interval", "ms:0:2147483647", "1000", null, null),
        GNSS("启用 GNSS", "Enable GNSS", "bool", "false", null, null),
        GNSS_NOTIFY("有效 GNSS 每秒回报", "Report valid GNSS every second", "bool", "false", null, "true"),
        TIMEOUT_MS("SDK 网络超时", "SDK network timeout", "ms:1:2147483647", "12000", null, null),
        WIFI_CACHE_MS("Wi-Fi 缓存有效期", "Wi-Fi cache timeout", "ms:10000:2147483647", "2147483647", null, null),
        ADDRESS("返回地址", "Include address", "bool", "false", null, null),
        DESCRIPTION("位置描述", "Location description", "bool", "false", null, null),
        POIS("附近兴趣点", "Nearby POIs", "bool", "false", null, null),
        REGION("兴趣点区域", "POI region", "bool", "false", null, null),
        REGULAR("常规语义信息", "Regular semantic details", "bool", "false", null, null),
        NEW_RGC("新版逆地理数据", "Updated reverse geocoding", "bool", "true", null, null),
        DIRECTION("设备方向信息", "Device direction", "bool", "false", null, null),
        ALTITUDE("附加海拔", "Include altitude", "bool", "false", null, null),
        BEIDOU_MODE("北斗模式", "BeiDou mode", "bool", "false", null, null),
        ONLY_BEIDOU("仅北斗", "BeiDou only", "bool", "false", null, null),
        PRIORITY("旧版定位优先级", "Legacy provider priority", "1|3", "1", null, null),
        AUTO_NOTIFY("自动通知模式", "Automatic notification mode", "bool", "false", null, null),
        AUTO_MIN_MS("自动通知最短间隔", "Minimum notification interval", "ms:0:2147482647", "0", null, null),
        AUTO_DISTANCE_M("自动通知最短距离", "Minimum notification distance", "m:0:2147483647", "0", null, null),
        AUTO_SENSITIVITY("自动通知灵敏度", "Notification sensitivity", "0.5|0.3|0.1", "0.5", null, null),
        AUTO_MAX_MS("自动通知最长间隔", "Maximum notification interval", "ms:10000:2147483647", "0", null, null),
        SDK_CACHE("允许 SDK 缓存", "Enable SDK cache", "bool", "true", null, null),
        DISABLE_LOC_CACHE("禁用旧版定位缓存", "Disable legacy location cache", "bool", "true", null, null),
        SYSTEM_FALLBACK("系统网络定位回退", "System network fallback", "bool", "true", null, null),
        SIMULATED_GNSS("允许模拟 GNSS", "Allow simulated GNSS", "bool", "false", null, null),
        IGNORE_CACHE_EXCEPTION("忽略缓存异常", "Ignore cache exceptions", "bool", "true", null, null),
        IGNORE_KILL_PROCESS("忽略服务进程退出", "Ignore service process termination", "bool", "true", null, null),
        LOC_STATUS("SDK 定位状态标志", "SDK location status flag", "bool", "true", null, null),
        GLOBAL_URL("使用全球服务地址", "Force global service URL", "bool", "false", null, null),
        PRODUCT("产品标识", "Product identifier", "text", "SDK6.0", null, null),
        SERVICE("服务名称（旧接口）", "Service name (legacy)", "text", "com.baidu.location.service_v2.9", null, null),
        PROXY_HOST("HTTP 代理主机", "HTTP proxy host", "private", "—", null, null),
        PROXY_PORT("HTTP 代理端口", "HTTP proxy port", "port:1:65535", "-1", null, null),
        PROXY_USER("代理用户名", "Proxy username", "private", "—", null, null),
        PROXY_PASSWORD("代理密码", "Proxy password", "private", "—", null, null),
        INDOOR("尝试高精度室内定位", "Try high-accuracy indoor positioning", "bool", "false", null, null);

        public final String chinese, english, domain, vendorDefault;
        private final String once, watch;
        Option(String chinese, String english, String domain, String vendorDefault, String once, String watch) {
            this.chinese = chinese;
            this.english = english;
            this.domain = domain;
            this.vendorDefault = vendorDefault;
            this.once = once;
            this.watch = watch;
        }
        public String sdkName() {
            switch (this) {
                case PURPOSE: return "setLocationPurpose";
                case MODE: return "setLocationMode";
                case FIRST_FIX: return "setFirstLocType";
                case ONCE: return "setOnceLocation";
                case SCAN_MS: return "setScanSpan";
                case GNSS: return "setOpenGnss / setOpenGps";
                case GNSS_NOTIFY: return "setLocationNotify";
                case TIMEOUT_MS: return "setTimeOut";
                case WIFI_CACHE_MS: return "setWifiCacheTimeOut";
                case ADDRESS: return "setIsNeedAddress / setAddrType";
                case DESCRIPTION: return "setIsNeedLocationDescribe / setSema";
                case POIS: return "setIsNeedLocationPoiList";
                case REGION: return "setSema / isNeedPoiRegion";
                case REGULAR: return "setSema / isNeedRegular";
                case NEW_RGC: return "setNeedNewVersionRgc";
                case DIRECTION: return "setNeedDeviceDirect";
                case ALTITUDE: return "setIsNeedAltitude";
                case BEIDOU_MODE: return "setIsEnableBeidouMode";
                case ONLY_BEIDOU: return "setOnlyBeidou";
                case PRIORITY: return "setPriority";
                case AUTO_NOTIFY: return "setOpenAutoNotifyMode";
                case AUTO_MIN_MS: return "autoNotifyMinTimeInterval";
                case AUTO_DISTANCE_M: return "autoNotifyMinDistance";
                case AUTO_SENSITIVITY: return "autoNotifyLocSensitivity";
                case AUTO_MAX_MS: return "autoNotifyMaxInterval";
                case SDK_CACHE: return "setEnableCache";
                case DISABLE_LOC_CACHE: return "disableCache";
                case SYSTEM_FALLBACK: return "setEnableSystemNetworkFallback";
                case SIMULATED_GNSS: return "setEnableSimulateGnss / setEnableSimulateGps";
                case IGNORE_CACHE_EXCEPTION: return "SetIgnoreCacheException";
                case IGNORE_KILL_PROCESS: return "setIgnoreKillProcess";
                case LOC_STATUS: return "setLocStatus / locLegalStatus";
                case GLOBAL_URL: return "setForceGlobalUrl";
                case PRODUCT: return "setProdName";
                case SERVICE: return "setServiceName";
                case PROXY_HOST: return "setProxy / mProxyHost";
                case PROXY_PORT: return "setProxy / mProxyPort";
                case PROXY_USER: return "setHttpProxyUsernameAndPassword / mUsername";
                case PROXY_PASSWORD: return "setHttpProxyUsernameAndPassword / mPassword";
                case INDOOR: return "startIndoorMode / stopIndoorMode";
                default: throw new AssertionError(this);
            }
        }
        public String condition(boolean zh) {
            switch (this) {
                case PURPOSE: return zh ? "场景组合先应用，随后应用单项覆盖。" : "Compound preset. Applied before individual overrides.";
                case MODE: return zh ? "同时设置 GNSS 和优先级，请查看客户端回读。" : "Changes GNSS and priority together. Inspect the resulting client.";
                case FIRST_FIX: return zh ? "只影响首点，与定位模式独立。" : "First callback only. Independent of acquisition mode.";
                case ONCE: return zh ? "供应商单次开关。宿主订阅独立决定交付和取消。" : "Provider one-shot flag. The host handle still owns delivery and cancellation.";
                case SCAN_MS: return zh ? "9.7.0 将小于 1000 毫秒的值修正至 1000。单次仍在一次有效定位后结束。" : "9.7.0 clamps values below 1000 ms to 1000. A one-shot still ends after one fix.";
                case GNSS: return zh ? "依赖权限、硬件和现场信号。" : "Requires location access and hardware. Signal acquisition varies.";
                case GNSS_NOTIFY: return zh ? "仅启用 GNSS 且取得有效卫星定位时生效。" : "Only while GNSS is enabled and delivering valid data.";
                case TIMEOUT_MS: return zh ? "供应商网络超时。订阅的首点期限独立计时。" : "Vendor network timeout. Each subscription has an independent first-fix deadline.";
                case WIFI_CACHE_MS: return zh ? "网络定位使用，setter 忽略小于 10000 毫秒的值。" : "Network fixes. The setter ignores values below 10000 ms.";
                case ADDRESS: return zh ? "回包地址取决于供应商结果和网络服务。" : "Address fields depend on a provider result and network service.";
                case DESCRIPTION: return zh ? "百度回包有语义描述时返回。" : "Semantic description when available from Baidu.";
                case POIS: return zh ? "百度回包有附近兴趣点时返回。" : "Nearby POIs when present in the provider result.";
                case REGION: return zh ? "setSema 的三个独立参数之一。" : "One of three independent setSema flags.";
                case REGULAR: return zh ? "语义标志。SDK 没有公开独立的结果读取接口。" : "Vendor semantic flag. The SDK has no dedicated result getter.";
                case NEW_RGC: return zh ? "适用于需要返回地址的请求。" : "Relevant to reverse-geocoded results.";
                case DIRECTION: return zh ? "供应商方向数据取决于传感器及模式。" : "Provider direction data depends on sensors and mode.";
                case ALTITUDE: return zh ? "请求附加海拔。有实际观测时返回。" : "Requests extra altitude. The fix reports observed altitude if available.";
                case BEIDOU_MODE: return zh ? "依赖支持北斗的接收机及可见卫星。" : "Supported receivers and satellite visibility required.";
                case ONLY_BEIDOU: return zh ? "与北斗模式独立，依赖硬件支持。" : "Independent of BeiDou mode, receiver support required.";
                case PRIORITY: return zh ? "旧 setter 接受 1 或 3。纯卫星的 2 与模糊模式的 4 通过定位模式产生。" : "Legacy setter accepts 1 or 3. GNSS-only (2) and fuzzy (4) are set by mode.";
                case AUTO_NOTIFY: return zh ? "开启 SDK 自动通知，初始最长间隔 180000 毫秒、灵敏度高。" : "Enables SDK automatic reporting. Defaults are 180000 ms maximum and high sensitivity.";
                case AUTO_MIN_MS: return zh ? "仅用于自动通知，最长间隔应大于最短间隔。" : "Only with automatic notifications. Configure maximum above minimum.";
                case AUTO_DISTANCE_M: return zh ? "仅用于自动通知。" : "Only with automatic notifications.";
                case AUTO_SENSITIVITY: return zh ? "仅用于自动通知，高 0.5、中 0.3、低 0.1。" : "Only with automatic notifications. High 0.5, medium 0.3, low 0.1.";
                case AUTO_MAX_MS: return zh ? "正数会开启自动通知，通过自动通知开关关闭。" : "A positive maximum enables automatic notifications. Disable via automatic mode.";
                case SDK_CACHE: return zh ? "与 disableCache 定位缓存标志独立。" : "Independent of the disable-location-cache field.";
                case DISABLE_LOC_CACHE: return zh ? "旧 disableCache 标志，新版同时公开独立的 enableCache。" : "Legacy disableCache flag. The current SDK also exposes enableCache.";
                case SYSTEM_FALLBACK: return zh ? "系统网络定位回退。旧包没有同名开关。" : "Network fallback. Old SDK has no equivalent switch.";
                case SIMULATED_GNSS: return zh ? "仅在有可用模拟 GNSS 输入时影响取点。" : "Applies to GNSS input when simulation is available.";
                case IGNORE_CACHE_EXCEPTION: return zh ? "供应商异常处理。" : "Vendor exception handling.";
                case IGNORE_KILL_PROCESS: return zh ? "作用于停止服务时的百度独立进程。" : "Applies to the dedicated Baidu service process on shutdown.";
                case LOC_STATUS: return zh ? "setter 将开编码为 1、关编码为 −2。宿主隐私同意另行管理。" : "Setter encodes true as 1 and false as −2. Provider legal status is not host consent.";
                case GLOBAL_URL: return zh ? "影响 SDK 网络服务地址，宿主坐标约定独立。" : "Changes the SDK network endpoint. Independent from the coordinate contract.";
                case PRODUCT: return zh ? "SDK 请求中的产品标识，不改变应用名称。最多 64 个字符。" : "Identifies the product in SDK requests; does not rename the app. Up to 64 characters.";
                case SERVICE: return zh ? "SDK 已废弃此接口。可设置和读回，当前版本实际作用未验证。" : "Deprecated SDK interface. Can be set and read back; its runtime effect in this version is unverified.";
                case PROXY_HOST: return zh ? "需要可达的代理及端口。输入脱敏。" : "Requires a reachable proxy and a valid port. Input is masked.";
                case PROXY_PORT: return zh ? "需要同时配置 HTTP 代理主机。" : "Requires an HTTP proxy host.";
                case PROXY_USER: return zh ? "仅认证代理需要。输入脱敏。" : "Requires a proxy with authentication. Input is masked.";
                case PROXY_PASSWORD: return zh ? "仅认证代理需要。输入脱敏。" : "Requires a proxy with authentication. Input is masked.";
                case INDOOR: return zh ? "Location_All 9.7.0。发起室内请求后，需结合建筑与楼层回包判断覆盖。" : "Location_All 9.7.0. Starting the API does not confirm coverage. Inspect building and floor observations.";
                default: throw new AssertionError(this);
            }
        }
        public String initial(boolean single) { return single ? once : watch; }
        public boolean isPrivate() { return domain.equals("private"); }
        private String validate(String value) {
            if (domain.equals("text") || isPrivate()) {
                if (value.isEmpty() || (this == PRODUCT && value.length() > 64)) throw invalid();
            } else if (domain.contains(":")) {
                String[] range = domain.split(":");
                try {
                    int n = Integer.parseInt(value);
                    if (n < Integer.parseInt(range[1]) || n > Integer.parseInt(range[2])) throw invalid();
                    return Integer.toString(n);
                } catch (NumberFormatException error) { throw invalid(); }
            } else if (!java.util.Arrays.asList(choices()).contains(value)) throw invalid();
            return value;
        }
        public String[] choices() {
            return domain.equals("bool") ? new String[]{"true", "false"} : domain.split("\\|");
        }
        private IllegalArgumentException invalid() { return new IllegalArgumentException(name() + " · " + domain); }
    }

    public final boolean usesVendorDefaults;
    private final EnumMap<Option, String> changes;
    // A null entry explicitly suppresses this profile's optional setter.
    private BaiduLocationSettings(boolean vendor, EnumMap<Option, String> changes) {
        this.usesVendorDefaults = vendor;
        this.changes = changes;
    }
    public static BaiduLocationSettings initial() { return new BaiduLocationSettings(false, new EnumMap<>(Option.class)); }
    public static BaiduLocationSettings vendorDefaults() { return new BaiduLocationSettings(true, new EnumMap<>(Option.class)); }

    /** A null value removes this override. Secrets never appear in preview or request diagnostics. */
    public BaiduLocationSettings with(Option option, String value) {
        Objects.requireNonNull(option);
        EnumMap<Option, String> values = new EnumMap<>(changes);
        if (value == null) values.remove(option); else values.put(option, option.validate(value));
        return new BaiduLocationSettings(usesVendorDefaults, values);
    }
    /** Omits this setter, including when the initial profile would write it. */
    public BaiduLocationSettings followingSdk(Option key) {
        EnumMap<Option, String> values = new EnumMap<>(changes);
        values.put(Objects.requireNonNull(key), null);
        return new BaiduLocationSettings(usesVendorDefaults, values);
    }
    public boolean followsSdk(Option key) { return changes.containsKey(key) && changes.get(key) == null; }
    public Map<Option, String> arguments(boolean single) {
        EnumMap<Option, String> writes = new EnumMap<>(Option.class);
        for (Option key : Option.values()) {
            String value = changes.containsKey(key) ? changes.get(key) : usesVendorDefaults ? null : key.initial(single);
            if (value != null) writes.put(key, key.isPrivate() ? "•••" : value);
        }
        return Collections.unmodifiableMap(writes);
    }
    public boolean overrides(Option key) { return changes.containsKey(key); }
    /** Compares drafts without exposing private option contents. */
    public boolean hasSameOverride(Option key, BaiduLocationSettings other) {
        return overrides(key) == other.overrides(key) && Objects.equals(changes.get(key), other.changes.get(key));
    }
    boolean indoor() { return Boolean.parseBoolean(changes.get(Option.INDOOR)); }
    public Map<Option, String> preview(boolean single, CoordinateSystem system) {
        return read(makeOptions(single, system));
    }

    LocationClientOption makeOptions(boolean single, CoordinateSystem system) {
        LocationClientOption o = new LocationClientOption();
        // Apply compound options before their individually configured fields.
        for (Option key : Option.values()) {
            String value = overrides(key) ? changes.get(key) : usesVendorDefaults ? null : key.initial(single);
            if (value != null) apply(o, key, value);
        }
        // An explicit off wins over retained notification thresholds.
        if ("false".equals(changes.get(Option.AUTO_NOTIFY))) o.autoNotifyMaxInterval = 0;
        else if (o.autoNotifyMaxInterval > 0) {
            int sensitivity = o.autoNotifyLocSensitivity == 0.1f ? 3 : o.autoNotifyLocSensitivity == 0.3f ? 2 : 1;
            int maximum = o.autoNotifyMaxInterval;
            o.setOpenAutoNotifyMode(o.autoNotifyMinTimeInterval, o.autoNotifyMinDistance, sensitivity);
            if (changes.get(Option.AUTO_MAX_MS) != null) o.autoNotifyMaxInterval = maximum;
        }
        o.setCoorType(system.identifier);
        return o;
    }
    private static void apply(LocationClientOption o, Option key, String v) {
        boolean b = Boolean.parseBoolean(v);
        int n = key.domain.contains(":") ? Integer.parseInt(v) : 0;
        switch (key) {
            case PURPOSE: o.setLocationPurpose(LocationClientOption.BDLocationPurpose.valueOf(v)); break;
            case MODE: o.setLocationMode(LocationClientOption.LocationMode.valueOf(v)); break;
            case FIRST_FIX: o.setFirstLocType(LocationClientOption.FirstLocType.valueOf(v)); break;
            case ONCE: o.setOnceLocation(b); break;
            case SCAN_MS: o.setScanSpan(n); break;
            case GNSS: o.setOpenGnss(b); break;
            case GNSS_NOTIFY: o.setLocationNotify(b); break;
            case TIMEOUT_MS: o.setTimeOut(n); break;
            case WIFI_CACHE_MS: o.setWifiCacheTimeOut(n); break;
            case ADDRESS: o.setIsNeedAddress(b); break;
            case DESCRIPTION: o.setIsNeedLocationDescribe(b); break;
            case POIS: o.setIsNeedLocationPoiList(b); break;
            case REGION: o.setSema(o.isNeedAptag, b, o.isNeedRegular); break;
            case REGULAR: o.setSema(o.isNeedAptag, o.isNeedPoiRegion, b); break;
            case NEW_RGC: o.setNeedNewVersionRgc(b); break;
            case DIRECTION: o.setNeedDeviceDirect(b); break;
            case ALTITUDE: o.setIsNeedAltitude(b); break;
            case BEIDOU_MODE: o.setIsEnableBeidouMode(b); break;
            case ONLY_BEIDOU: o.setOnlyBeidou(b); break;
            case PRIORITY: o.setPriority(Integer.parseInt(v)); break;
            case AUTO_NOTIFY: if (b) o.setOpenAutoNotifyMode(); else o.autoNotifyMaxInterval = 0; break;
            case AUTO_MIN_MS: o.autoNotifyMinTimeInterval = n; break;
            case AUTO_DISTANCE_M: o.autoNotifyMinDistance = n; break;
            case AUTO_SENSITIVITY: o.autoNotifyLocSensitivity = Float.parseFloat(v); break;
            case AUTO_MAX_MS: o.autoNotifyMaxInterval = n; break;
            case SDK_CACHE: o.setEnableCache(b); break;
            case DISABLE_LOC_CACHE: o.disableCache(b); break;
            case SYSTEM_FALLBACK: o.setEnableSystemNetworkFallback(b); break;
            case SIMULATED_GNSS: o.setEnableSimulateGnss(b); break;
            case IGNORE_CACHE_EXCEPTION: o.SetIgnoreCacheException(b); break;
            case IGNORE_KILL_PROCESS: o.setIgnoreKillProcess(b); break;
            case LOC_STATUS: o.setLocStatus(b); break;
            case GLOBAL_URL: o.setForceGlobalUrl(b); break;
            case PRODUCT: o.setProdName(v); break;
            case SERVICE: o.setServiceName(v); break;
            case PROXY_HOST: o.setProxy(v, o.mProxyPort); break;
            case PROXY_PORT: o.setProxy(o.mProxyHost, n); break;
            case PROXY_USER: o.setHttpProxyUsernameAndPassword(v, o.mPassword); break;
            case PROXY_PASSWORD: o.setHttpProxyUsernameAndPassword(o.mUsername, v); break;
            case INDOOR: break;
        }
    }
    Map<Option, String> read(LocationClientOption o) {
        EnumMap<Option, String> values = new EnumMap<>(Option.class);
        for (Option key : Option.values()) {
            Object value;
            switch (key) {
                case PURPOSE: value = changes.get(key); break;
                case MODE: value = o.getLocationMode(); break;
                case FIRST_FIX: value = o.firstLocType; break;
                case ONCE: value = o.isOnceLocation(); break;
                case SCAN_MS: value = o.getScanSpan(); break;
                case GNSS: value = o.isOpenGnss(); break;
                case GNSS_NOTIFY: value = o.isLocationNotify(); break;
                case TIMEOUT_MS: value = o.getTimeOut(); break;
                case WIFI_CACHE_MS: value = o.wifiCacheTimeOut; break;
                case ADDRESS: value = "all".equals(o.getAddrType()); break;
                case DESCRIPTION: value = o.isNeedAptag; break;
                case POIS: value = o.isNeedAptagd; break;
                case REGION: value = o.isNeedPoiRegion; break;
                case REGULAR: value = o.isNeedRegular; break;
                case NEW_RGC: value = o.isNeedNewVersionRgc; break;
                case DIRECTION: value = o.mIsNeedDeviceDirect; break;
                case ALTITUDE: value = o.isNeedAltitude; break;
                case BEIDOU_MODE: value = o.isEnableBeidouMode; break;
                case ONLY_BEIDOU: value = o.isOnlyBeidou(); break;
                case PRIORITY: value = o.getPriority(); break;
                case AUTO_NOTIFY: value = o.autoNotifyMaxInterval > 0; break;
                case AUTO_MIN_MS: value = o.autoNotifyMinTimeInterval; break;
                case AUTO_DISTANCE_M: value = o.autoNotifyMinDistance; break;
                case AUTO_SENSITIVITY: value = o.autoNotifyLocSensitivity; break;
                case AUTO_MAX_MS: value = o.autoNotifyMaxInterval; break;
                case SDK_CACHE: value = o.isEnableCache(); break;
                case DISABLE_LOC_CACHE: value = o.isDisableCache(); break;
                case SYSTEM_FALLBACK: value = o.isEnableSystemNetworkFallback(); break;
                case SIMULATED_GNSS: value = o.enableSimulateGps; break;
                case IGNORE_CACHE_EXCEPTION: value = o.isIgnoreCacheException; break;
                case IGNORE_KILL_PROCESS: value = o.isIgnoreKillProcess; break;
                case LOC_STATUS: value = o.locLegalStatus == 1; break;
                case GLOBAL_URL: value = o.isForceGlobalUrl(); break;
                case PRODUCT: value = o.getProdName(); break;
                case SERVICE: value = o.getServiceName(); break;
                case PROXY_HOST: value = o.mProxyHost; break;
                case PROXY_PORT: value = o.mProxyPort; break;
                case PROXY_USER: value = o.mUsername; break;
                case PROXY_PASSWORD: value = o.mPassword; break;
                case INDOOR: value = indoor(); break;
                default: throw new AssertionError(key);
            }
            values.put(key, value == null ? "—" : key.isPrivate() ? "•••" : value.toString());
        }
        return Collections.unmodifiableMap(values);
    }
}
