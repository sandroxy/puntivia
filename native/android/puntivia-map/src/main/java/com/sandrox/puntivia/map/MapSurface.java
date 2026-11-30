package com.sandrox.puntivia.map;

import android.content.Context;
import android.graphics.Point;
import android.view.View;
import com.baidu.mapapi.map.BaiduMap;
import com.baidu.mapapi.map.BaiduMapOptions;
import com.baidu.mapapi.map.CustomMapStyleCallBack;
import com.baidu.mapapi.map.LogoPosition;
import com.baidu.mapapi.map.MapCustomStyleOptions;
import com.baidu.mapapi.map.MapView;
import com.baidu.mapapi.map.TextureMapView;

/** Owns the SDK container choice and forwards its distinct view lifecycle. */
final class MapSurface {
    final View view;
    private final MapView standard;
    private final TextureMapView texture;

    MapSurface(Context context, BaiduMapOptions options, PuntiviaMap.SurfaceKind kind) {
        if (kind == PuntiviaMap.SurfaceKind.TEXTURE) {
            texture = new TextureMapView(context, options);
            standard = null;
            view = texture;
        } else {
            standard = new MapView(context, options);
            texture = null;
            view = standard;
        }
    }

    BaiduMap getMap() { return standard != null ? standard.getMap() : texture.getMap(); }
    void onResume() { if (standard != null) standard.onResume(); else texture.onResume(); }
    void onPause() { if (standard != null) standard.onPause(); else texture.onPause(); }
    void onDestroy() { if (standard != null) standard.onDestroy(); else texture.onDestroy(); }
    void showZoomControls(boolean enabled) {
        if (standard != null) standard.showZoomControls(enabled); else texture.showZoomControls(enabled);
    }
    void showScaleControl(boolean enabled) {
        if (standard != null) standard.showScaleControl(enabled); else texture.showScaleControl(enabled);
    }
    Boolean isShowScaleControl() { return standard != null ? standard.isShowScaleControl() : null; }
    void setMapCustomStyle(MapCustomStyleOptions options, CustomMapStyleCallBack callback) {
        if (standard != null) standard.setMapCustomStyle(options, callback); else texture.setMapCustomStyle(options, callback);
    }
    void setMapCustomStyleEnable(boolean enabled) {
        if (standard != null) standard.setMapCustomStyleEnable(enabled); else texture.setMapCustomStyleEnable(enabled);
    }
    void logo(LogoPosition position) {
        if (standard != null) standard.setLogoPosition(position); else texture.setLogoPosition(position);
    }
    void scalePosition(Point point) {
        if (standard != null) standard.setScaleControlPosition(point); else texture.setScaleControlPosition(point);
    }
    void zoomPosition(Point point) {
        if (standard != null) standard.setZoomControlsPosition(point); else texture.setZoomControlsPosition(point);
    }
    int mapLevel() { return standard != null ? standard.getMapLevel() : texture.getMapLevel(); }
}
