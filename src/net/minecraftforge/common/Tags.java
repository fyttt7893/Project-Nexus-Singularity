// R3-8 SA-3.8：NCDFE 缺口 #5 补桩（component_pool 全量常量池扫描：11 mod jar、91 处引用）。
// 判定: class (kind=null, ctors=0, methods=0, fields=0) —— 纯常量宿主容器。
// 嵌套桩 Tags$Blocks/$EntityTypes/$Fluids/$IOptionalNamedTag/$Items 已存在
// （Tags$Biomes 同轮补齐，见独立文件）；宿主缺失导致 Forge 1.18-1.21 语料
// （Botania/FD/IE/Jade/Mekanism/Quark/AE2/collective/create/ironchest）解析
// 嵌套常量时 NCDFE。真实语义：纯常量持有类（宿主无被调成员）。
package net.minecraftforge.common;

import nexus.runtime.BehaviorProbe;

public class Tags {

    static {
        BehaviorProbe.record("net.minecraftforge.common.Tags.<clinit>", "tag constants holder");
    }
}
