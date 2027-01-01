// R6-8 新增（SA-6.7）：forge AddReloadListenerEvent。引用面证据（146 jar 面）：
// Mekanism-1.20.1 mekanism.common.Mekanism.addReloadListenersLowest @5、create
// CommonEvents（×3 invoke）、Botania ForgeXplatImpl、AE2 TransformLogic、balm-forge
// ForgeBalmRuntime —— 均 invokevirtual
// AddReloadListenerEvent.addListener:(Lnet/minecraft/server/packs/resources/
// PreparableReloadListener;)V；此前 src/dist 链无 forge 面（仅 neoforged 有），
// Mekanism 类装载将 NCDFE。真实形态（Forge 1.20.1）：extends Event +
// addListener(PreparableReloadListener) + getServerResources()。
package net.minecraftforge.event;

import nexus.runtime.BehaviorProbe;

public class AddReloadListenerEvent extends net.minecraftforge.eventbus.api.Event {

    public void addListener(net.minecraft.server.packs.resources.PreparableReloadListener p0) {
        BehaviorProbe.record("net.minecraftforge.event.AddReloadListenerEvent.addListener", "addListener(net.minecraft.server.packs.resources.PreparableReloadListener)");
    }

    public net.minecraft.server.ReloadableServerResources getServerResources() {
        BehaviorProbe.record("net.minecraftforge.event.AddReloadListenerEvent.getServerResources", "getServerResources()");
        return null;
    }
}
