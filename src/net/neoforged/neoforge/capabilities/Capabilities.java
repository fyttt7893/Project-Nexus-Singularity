// R3-8 SA-3.8：NCDFE 缺口 #2 补桩（component_pool 全量常量池扫描：11 mod jar、208 处引用）。
// 判定: class (kind=null, ctors=0, methods=0, fields=0) —— 纯常量宿主容器。
// 嵌套桩 Capabilities$ItemHandler/$FluidHandler/$EnergyStorage（BLOCK/ITEM/ENTITY 常量）
// 已存在；宿主缺失导致 1.21.1 NeoForge 语料（IE/Mekanism/AE2/create/sophisticated* 等）
// 解析嵌套类时 NCDFE。真实语义：纯常量持有类（无被调成员）。
package net.neoforged.neoforge.capabilities;

import nexus.runtime.BehaviorProbe;

public class Capabilities {

    static {
        BehaviorProbe.record("net.neoforged.neoforge.capabilities.Capabilities.<clinit>",
                "capability constants holder");
    }
}
