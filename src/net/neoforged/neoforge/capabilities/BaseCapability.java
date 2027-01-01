// R8-6（SA-8.6）继承链定形：真实 NeoForge 1.21.1 基类形态——去除旧学习态的
// 「extends BlockCapability」（方向相反，证据环 L785/L2016；真实链方向以
// BlockCapability extends BaseCapability 为准，R8-7 同族定形）。
// 成员面（javap 实证，保留 + 补员）：
//  - typeClass()/contextClass()：balm NeoForgeBalmCapabilities.addExistingType L15/19
//    invokevirtual BaseCapability.typeClass/contextClass；
//  - name()：Mekanism-1.21.1 CapabilityCache L67 invokevirtual
//    BlockCapability.name:()ResourceLocation（真实 NeoForge 声明于基类，子类继承解析）。
package net.neoforged.neoforge.capabilities;

import nexus.runtime.BehaviorProbe;

public class BaseCapability {

    public net.minecraft.resources.ResourceLocation name() {
        BehaviorProbe.record("net.neoforged.neoforge.capabilities.BaseCapability.name", "name()");
        return null;
    }

    public java.lang.Class<?> typeClass() {
        BehaviorProbe.record("net.neoforged.neoforge.capabilities.BaseCapability.typeClass", "typeClass()");
        return null;
    }

    public java.lang.Class<?> contextClass() {
        BehaviorProbe.record("net.neoforged.neoforge.capabilities.BaseCapability.contextClass", "contextClass()");
        return null;
    }
}
