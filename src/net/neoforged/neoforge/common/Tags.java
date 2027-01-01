// R3-8 SA-3.8：NCDFE 缺口 #6 补桩（component_pool 全量常量池扫描：10 mod jar、85 处引用）。
// 判定: class (kind=8, ctors=0, methods=1, fields=0)。
// 嵌套桩 Tags$Blocks/$DamageTypes/$EntityTypes/$Fluids/$Items 已存在（Tags$Biomes
// 同轮补齐）；宿主缺失导致 1.21.1 NeoForge 语料 NCDFE。
// 成员级扫描实证：getTagTranslationKey(TagKey) 2 处真实调用（sophisticated*）。
package net.neoforged.neoforge.common;

import nexus.runtime.BehaviorProbe;

public class Tags {

    public Tags() {
        BehaviorProbe.record("net.neoforged.neoforge.common.Tags.<init>", "ctor()");
    }

    public static String getTagTranslationKey(net.minecraft.tags.TagKey p0) {
        BehaviorProbe.record("net.neoforged.neoforge.common.Tags.getTagTranslationKey",
                "getTagTranslationKey(net.minecraft.tags.TagKey)");
        return p0 == null ? "tag." : "tag." + p0;
    }
}
