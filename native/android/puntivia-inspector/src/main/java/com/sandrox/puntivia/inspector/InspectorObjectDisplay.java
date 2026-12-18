package com.sandrox.puntivia.inspector;

import java.util.Objects;
import org.json.JSONException;
import org.json.JSONObject;

/** Per-object presentation. A point's reference distance is independent of its geometry. */
final class InspectorObjectDisplay {
    static final InspectorObjectDisplay DEFAULT = new InspectorObjectDisplay(false, null, false);
    final boolean hidden, rangeEnabled;
    final Integer rangeMeters;

    InspectorObjectDisplay(boolean hidden, Integer rangeMeters, boolean rangeEnabled) {
        if ((rangeMeters != null && rangeMeters < 1) || (rangeEnabled && rangeMeters == null))
            throw new IllegalArgumentException("Invalid point reference radius");
        this.hidden = hidden;
        this.rangeMeters = rangeMeters;
        this.rangeEnabled = rangeEnabled;
    }
    InspectorObjectDisplay toggleHidden() {
        return new InspectorObjectDisplay(!hidden, rangeMeters, rangeEnabled);
    }
    JSONObject json() throws JSONException {
        return new JSONObject().put("hidden", hidden).put("rangeMeters", rangeMeters).put("rangeEnabled", rangeEnabled);
    }
    static InspectorObjectDisplay read(JSONObject object) throws JSONException {
        if (!object.has("display")) return DEFAULT;
        JSONObject value = object.getJSONObject("display");
        return new InspectorObjectDisplay(value.getBoolean("hidden"),
            value.has("rangeMeters") ? value.getInt("rangeMeters") : null, value.getBoolean("rangeEnabled"));
    }
    @Override public boolean equals(Object value) {
        if (!(value instanceof InspectorObjectDisplay)) return false;
        InspectorObjectDisplay other = (InspectorObjectDisplay)value;
        return hidden == other.hidden && rangeEnabled == other.rangeEnabled && Objects.equals(rangeMeters, other.rangeMeters);
    }
    @Override public int hashCode() { return Objects.hash(hidden, rangeMeters, rangeEnabled); }
}
