package net.minecraft.world;

// SA-7.1（Round 7）缺类补齐 #7（SA-6.15 诊断清单 #7/#8）：Jade ItemStorageProvider.putData / $Extension.getGroups
// 引用 net.minecraft.world.LockCode 与 LockCode.NO_LOCK，桩树此前无此类（ASM 穷举 CNFE）。
// 真实 1.21.1（javap bqu + mappings）：
//   public record LockCode(String key) {
//     static NO_LOCK; static Codec<LockCode> CODEC; static String TAG_LOCK = "Lock";
//     boolean unlocksWith(ItemStack); void addToTag(CompoundTag); static LockCode fromTag(CompoundTag); }

import nexus.runtime.BehaviorProbe;

public record LockCode(String key) {

    public static final String TAG_LOCK = "Lock";
    public static final LockCode NO_LOCK = new LockCode("");
    /** 真实 bqu.b：Codec.STRING.xmap(LockCode::new, LockCode::key)。 */
    public static final com.mojang.serialization.Codec<LockCode> CODEC = com.mojang.serialization.Codec.STRING.xmap(LockCode::new, LockCode::key);

    /** 真实 bqu.a(cuq)：stack.is(Items.KEY) && !key.isEmpty()。桩树缺 Items.KEY 常量，按同一语义以钥匙物品的描述 id（item.minecraft.key）判定。 */
    public boolean unlocksWith(net.minecraft.world.item.ItemStack p0) {
        BehaviorProbe.record("net.minecraft.world.LockCode.unlocksWith", "unlocksWith(net.minecraft.world.item.ItemStack)");
        if (this.key == null || this.key.isEmpty() || p0 == null) {
            return false;
        }
        return "item.minecraft.key".equals(p0.getDescriptionId());
    }

    /** 真实 bqu.a(ub)：key 非空时 putString("Lock", key)。 */
    public void addToTag(net.minecraft.nbt.CompoundTag p0) {
        BehaviorProbe.record("net.minecraft.world.LockCode.addToTag", "addToTag(net.minecraft.nbt.CompoundTag)");
        if (!this.key.isEmpty()) {
            p0.putString(TAG_LOCK, this.key);
        }
    }

    /** 真实 bqu.b(ub)：含 "Lock" 字符串标签 → new LockCode(tag.getString("Lock"))，否则 NO_LOCK。 */
    public static LockCode fromTag(net.minecraft.nbt.CompoundTag p0) {
        BehaviorProbe.record("net.minecraft.world.LockCode.fromTag", "fromTag(net.minecraft.nbt.CompoundTag)");
        if (p0 != null && p0.contains(TAG_LOCK, 8 /* Tag.TAG_STRING，桩 Tag 接口无该常量 */)) {
            net.minecraft.nbt.Tag tag = p0.get(TAG_LOCK);
            if (tag instanceof net.minecraft.nbt.StringTag stringtag) {
                return new LockCode(stringtag.getAsString());
            }
        }
        return NO_LOCK;
    }
}
