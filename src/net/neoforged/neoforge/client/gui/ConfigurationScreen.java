// v6 补全：Mekanism-1.21.1 MekanismClient 引用面（链接期类存在；
// 客户端 GUI 行为面在 dedicated 宿主不可达，如不伪造）。
package net.neoforged.neoforge.client.gui;

import nexus.runtime.BehaviorProbe;

public class ConfigurationScreen {

    public ConfigurationScreen(net.minecraft.client.gui.screens.Screen p0,
            net.neoforged.fml.config.IConfigSpec p1) {
        BehaviorProbe.record("net.neoforged.neoforge.client.gui.ConfigurationScreen.<init>", "<init>(net.minecraft.client.gui.screens.Screen,net.neoforged.fml.config.IConfigSpec)");
    }

    /** V9.5：Mekanism-1.21.1 真实构造形态（ModContainer + Screen）。 */
    public ConfigurationScreen(net.neoforged.fml.ModContainer p0,
            net.minecraft.client.gui.screens.Screen p1) {
        BehaviorProbe.record("net.neoforged.neoforge.client.gui.ConfigurationScreen.<init>",
                "<init>(net.neoforged.fml.ModContainer,net.minecraft.client.gui.screens.Screen)");
    }

    public net.minecraft.client.gui.screens.Screen getParent() {
        BehaviorProbe.record("net.neoforged.neoforge.client.gui.ConfigurationScreen.getParent", "getParent()");
        return null;
    }

    public static class Base {
    }
}
