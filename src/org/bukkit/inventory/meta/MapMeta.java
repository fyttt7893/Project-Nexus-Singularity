// T3-E 行为化深化：extends ItemMeta；hasX 真实判定、serialize 真实状态 Map。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class MapMeta extends org.bukkit.inventory.meta.ItemMeta {
    private org.bukkit.Color __nexus_color;
    private java.lang.String __nexus_locationName;
    private org.bukkit.map.MapView __nexus_mapView;
    private boolean __nexus_scaling;

    public org.bukkit.Color getColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.getColor", "getColor()");
        return __nexus_color;
    }

    public java.lang.String getLocationName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.getLocationName", "getLocationName()");
        return __nexus_locationName;
    }

    public org.bukkit.map.MapView getMapView() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.getMapView", "getMapView()");
        return __nexus_mapView;
    }

    public boolean hasColor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.hasColor", "hasColor()");
        return __nexus_color != null;
    }

    public boolean hasLocationName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.hasLocationName", "hasLocationName()");
        return __nexus_locationName != null;
    }

    public boolean hasMapView() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.hasMapView", "hasMapView()");
        return __nexus_mapView != null;
    }

    public boolean isScaling() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.isScaling", "isScaling()");
        return __nexus_scaling;
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap(super.serialize());
        if (__nexus_color != null) {
            m.put("color", __nexus_color);
        }
        if (__nexus_locationName != null) {
            m.put("location-name", __nexus_locationName);
        }
        if (__nexus_scaling) {
            m.put("scaling", Boolean.TRUE);
        }
        if (__nexus_mapView != null) {
            m.put("map-id", __nexus_mapView);
        }
        return m;
    }

    public void setColor(org.bukkit.Color p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.setColor", "setColor(org.bukkit.Color)");
        __nexus_color = p0;
    }

    public void setLocationName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.setLocationName", "setLocationName(java.lang.String)");
        __nexus_locationName = p0;
    }

    public void setMapView(org.bukkit.map.MapView p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.setMapView", "setMapView(org.bukkit.map.MapView)");
        __nexus_mapView = p0;
    }

    public void setScaling(boolean p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.MapMeta.setScaling", "setScaling(boolean)");
        __nexus_scaling = p0;
    }
}
