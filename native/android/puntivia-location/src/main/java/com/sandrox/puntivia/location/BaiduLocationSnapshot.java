package com.sandrox.puntivia.location;

import android.os.Bundle;
import android.os.Parcel;
import com.baidu.location.BDLocation;
import java.util.IdentityHashMap;

/** Detaches callback data before it crosses a queue or becomes caller-owned. */
final class BaiduLocationSnapshot {
    private BaiduLocationSnapshot() {}

    static BDLocation copy(BDLocation source) { return copy(source, new IdentityHashMap<>()); }

    private static BDLocation copy(BDLocation source, IdentityHashMap<BDLocation, BDLocation> copies) {
        if (source == null) return null;
        if (copies.containsKey(source)) return copies.get(source);
        BDLocation result = new BDLocation(source);
        copies.put(source, result);
        // In 9.7.0 the copy constructor copies indoor support into the indoor-network field.
        result.setIndoorNetworkState(source.getIndoorNetworkState());
        result.setExtrainfo(copy(source.getExtraInfo()));
        result.setReallLocation(copy(source.getReallLocation(), copies));
        return result;
    }

    static Bundle copy(Bundle source) {
        if (source == null) return null;
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(source);
            parcel.setDataPosition(0);
            return parcel.readBundle(BDLocation.class.getClassLoader());
        } finally { parcel.recycle(); }
    }
}
