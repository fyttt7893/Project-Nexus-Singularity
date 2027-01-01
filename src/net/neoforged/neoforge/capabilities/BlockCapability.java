// R8-6（SA-8.6）继承链定形：真实 NeoForge 1.21.1 —— BlockCapability extends
// BaseCapability。旧学习态「BaseCapability extends BlockCapability」方向相反 =
// balm-neoforge-1.21.1 VerifyError 根因：NeoForgeBalm.<init> @162 invokevirtual
// addExistingType(RL, BaseCapability) 实参 Capabilities$ItemHandler.BLOCK
// （BlockCapability 型）不可赋值到 BaseCapability（"Bad type on operand stack"，
// R01/R11/R12 在案）。与 R8-7 已定形的 ItemCapability/EntityCapability 同链。
// 成员面（javap 实证）：create(ResourceLocation, Class, Class) 静态 —— balm
// NeoForgeBalmCapabilities L10 invokestatic。
package net.neoforged.neoforge.capabilities;

import nexus.runtime.BehaviorProbe;

public class BlockCapability extends net.neoforged.neoforge.capabilities.BaseCapability {

    public static net.neoforged.neoforge.capabilities.BlockCapability create(
            net.minecraft.resources.ResourceLocation p0, java.lang.Class<?> p1, java.lang.Class<?> p2) {
        BehaviorProbe.record("net.neoforged.neoforge.capabilities.BlockCapability.create",
                "create(net.minecraft.resources.ResourceLocation,java.lang.Class,java.lang.Class)");
        return null;
    }
}
