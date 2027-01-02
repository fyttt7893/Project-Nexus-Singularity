// SA-4.4（Round 4）：形态照抄真实字节码 —— `class vazkii.botania.api.BotaniaAPI$2 implements net.minecraft.world.item.ArmorMaterial`
// （DUMMY_ARMOR_MATERIAL；方法名/描述符照抄真实 SRG 名，行为级：常量）。
// 注：1.20.1 ArmorMaterial 是 interface，1.21.1 宿主 csg 已是 record —— 这是 mod 舱内 ICCE 的真实根因
//     （见 progress/round_4_agent_4.md），本桩只在内核命名空间生效（内核 ArmorMaterial 桩为 interface）。
package vazkii.botania.api;
import nexus.runtime.BehaviorProbe;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ArmorItem$Type;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;

class BotaniaAPI$2 implements ArmorMaterial {

    BotaniaAPI$2() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI$2.BotaniaAPI$2", "BotaniaAPI$2()");
    }

    @Override
    public int m_7366_(ArmorItem$Type type) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI$2.m_7366_", "m_7366_()");
        return 0;
    }

    @Override
    public int m_6646_() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI$2.m_6646_", "m_6646_()");
        return 0;
    }

    public int m_266425_(ArmorItem$Type type) {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI$2.m_266425_", "m_266425_()");
        return 0;
    }

    public SoundEvent m_7344_() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI$2.m_7344_", "m_7344_()");
        return null;
    }

    public Ingredient m_6230_() {
        return Ingredient.EMPTY;
    }

    public String m_6082_() {
        return "";
    }

    @Override
    public float m_6651_() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI$2.m_6651_", "m_6651_()");
        return 0.0F;
    }

    @Override
    public float m_6649_() {
        BehaviorProbe.record("vazkii.botania.api.BotaniaAPI$2.m_6649_", "m_6649_()");
        return 0.0F;
    }
}
