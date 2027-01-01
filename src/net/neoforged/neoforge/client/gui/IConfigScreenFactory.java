// R8-6（SA-8.6）形态定形：真实 NeoForge 1.21.1 为函数式接口（旧 class 桩 =
// Mekanism-1.21.1 BootstrapMethodError 根因："LambdaConversionException:
// net.neoforged.neoforge.client.gui.IConfigScreenFactory is not an interface"，
// R01/R11/R12 三轮在案）。
// SAM 证据（javap Mekanism-1.21.1 MekanismClient BootstrapMethods #243）：
//   createScreen:(Lnet/neoforged/fml/ModContainer;Lnet/minecraft/client/gui/screens/Screen;)
//   Lnet/minecraft/client/gui/screens/Screen;（Jade lambda$init$5 同形态）。
// extends IExtensionPoint 证据：balm NeoForgeBalmConfig L9 将 lambda 值传入
//   ModContainer.registerExtensionPoint(Class, IExtensionPoint) 实参位——
// 可赋值性必需（与真实 NeoForge 一致）。
package net.neoforged.neoforge.client.gui;

public interface IConfigScreenFactory extends net.neoforged.fml.IExtensionPoint {

    net.minecraft.client.gui.screens.Screen createScreen(net.neoforged.fml.ModContainer p0,
            net.minecraft.client.gui.screens.Screen p1);
}
