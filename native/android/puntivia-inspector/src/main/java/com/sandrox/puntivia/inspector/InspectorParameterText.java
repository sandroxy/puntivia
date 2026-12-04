package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.BaiduLocationSettings.Option;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorParameterText {
    private final PuntiviaInspectorActivity host;
    InspectorParameterText(PuntiviaInspectorActivity host) { this.host = host; }
    private boolean chinese() { return host.ui.context.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh"); }
    private String s(int id) { return host.ui.s(id); }
    String editorTitle(Option key) { return key == Option.PROXY_HOST ? s(pv_network_proxy) : label(key); }
    String label(Option key) {
        return chinese() ? key.chinese : key.english;
    }
    private String value(String v) {
        if (v == null) return "—";
        if (v.equals("true") || v.equals("false")) return s(v.equals("true") ? pv_on_label : pv_off_label);
        return v;
    }
    String display(Option key, String v) {
        if (v == null || v.equals("—") || key == Option.PROXY_PORT && v.equals("-1")) return s(pv_not_set);
        if (key == Option.AUTO_SENSITIVITY) return s(v.equals("0.5") ? pv_sensitivity_high : v.equals("0.3") ? pv_sensitivity_medium : pv_sensitivity_low);
        switch (v) {
            case "SignIn":
                return chinese() ? "签到" : "Check-in";
            case "Sport":
                return chinese() ? "运动" : "Sport";
            case "Transport":
                return chinese() ? "交通出行" : "Transport";
            case "Hight_Accuracy":
                return chinese() ? "高精度" : "High accuracy";
            case "Battery_Saving":
                return chinese() ? "低功耗" : "Battery saving";
            case "Device_Sensors":
                return chinese() ? "仅设备传感器" : "Device sensors";
            case "Fuzzy_Locating":
                return chinese() ? "模糊定位" : "Approximate";
            case "SPEED_IN_FIRST_LOC":
                return chinese() ? "速度优先" : "Speed first";
            case "ACCURACY_IN_FIRST_LOC":
                return chinese() ? "准确性优先" : "Accuracy first";
        }
        if (key.domain.startsWith("ms:")) return new java.text.DecimalFormat("0.###").format(Long.parseLong(v) / 1000.0) + " s";
        if (key.domain.startsWith("m:")) return v + " m";
        return value(v);
    }
}
