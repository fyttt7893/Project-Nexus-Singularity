// v9.6 R8-8 手工补充（SA-8.8）——neoforge 侧 LootModifier 存根缺失面修复。
// v9.1 生成语料（146 jar）未覆盖 neoforge 引用面（IGlobalLootModifier 空壳已生成，但
// LootModifier 整类缺失）；forge 侧孪生 net/minecraftforge/common/loot/LootModifier 已存在。
// corpus 引用面（javap 精确提取，2 jar 3 处真实命中）：
//   - data/components/supplementaries-1.21.1-4.1.10-neoforge.jar ::
//       net/mehvahdjukaar/supplementaries/platform/ReplaceRopeByConfigModifier
//         super=net/neoforged/neoforge/common/loot/LootModifier
//         invokespecial LootModifier."<init>":([Lnet/minecraft/world/level/storage/loot/predicates/LootItemCondition;)V
//   - data/components/balm-neoforge-1.21.1-21.0.68.jar ::
//       net/blay09/mods/balm/neoforge/loot/NeoForgeBalmLootModifier（同上超类+同构造器）
// 判定: class kind=2, ctors=1, methods=0, fields=1（真实 NeoForge 1.21.1 API 面：protected
// 构造器 + protected final conditions 字段；IGLM 保持 class 模型与 forge 孪生一致）。
package net.neoforged.neoforge.common.loot;

import nexus.runtime.BehaviorProbe;

public abstract class LootModifier extends net.neoforged.neoforge.common.loot.IGlobalLootModifier {

    protected final net.minecraft.world.level.storage.loot.predicates.LootItemCondition[] conditions;

    protected LootModifier(net.minecraft.world.level.storage.loot.predicates.LootItemCondition[] conditionsIn) {
        BehaviorProbe.record("net.neoforged.neoforge.common.loot.LootModifier.<init>",
                "<init>(net.minecraft.world.level.storage.loot.predicates.LootItemCondition[])");
        this.conditions = conditionsIn;
    }
}
