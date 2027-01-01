// R8-7（SA-8.7）家族定形：真实 NeoForge 继承链（javap 实证 + 官方源形态）——
//   BaseCapability（基）<- BlockCapability / EntityCapability / ItemCapability。
//   旧学习态 BaseCapability↔EntityCapability 证据环（gaps L2015，evidence=2，方向
//   相反）与 BlockCapability↔BaseCapability 环（L785/L2016）同族，一并定形修复。
package net.neoforged.neoforge.capabilities;

public class EntityCapability extends net.neoforged.neoforge.capabilities.BaseCapability {
}
