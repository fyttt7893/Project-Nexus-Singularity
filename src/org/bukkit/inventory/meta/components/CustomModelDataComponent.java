// T3-E 行为化深化：真实四组键值（floats/strings/flags/colors）List 存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta.components;

import nexus.runtime.BehaviorProbe;

public class CustomModelDataComponent {
    private final java.util.List __nexus_floats = new java.util.ArrayList();
    private final java.util.List __nexus_strings = new java.util.ArrayList();
    private final java.util.List __nexus_flags = new java.util.ArrayList();
    private final java.util.List __nexus_colors = new java.util.ArrayList();

    public CustomModelDataComponent() {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.<init>", "<init>()");
    }

    public java.util.List getFloats() {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.getFloats", "getFloats()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_floats));
    }

    public void setFloats(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.setFloats", "setFloats(java.util.List)");
        __nexus_floats.clear();
        if (p0 != null) {
            __nexus_floats.addAll(p0);
        }
    }

    public java.util.List getStrings() {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.getStrings", "getStrings()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_strings));
    }

    public void setStrings(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.setStrings", "setStrings(java.util.List)");
        __nexus_strings.clear();
        if (p0 != null) {
            __nexus_strings.addAll(p0);
        }
    }

    public java.util.List getFlags() {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.getFlags", "getFlags()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_flags));
    }

    public void setFlags(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.setFlags", "setFlags(java.util.List)");
        __nexus_flags.clear();
        if (p0 != null) {
            __nexus_flags.addAll(p0);
        }
    }

    public java.util.List getColors() {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.getColors", "getColors()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_colors));
    }

    public void setColors(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.components.CustomModelDataComponent.setColors", "setColors(java.util.List)");
        __nexus_colors.clear();
        if (p0 != null) {
            __nexus_colors.addAll(p0);
        }
    }
}
