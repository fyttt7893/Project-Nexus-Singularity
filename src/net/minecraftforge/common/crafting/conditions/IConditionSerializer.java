package net.minecraftforge.common.crafting.conditions;

/**
 * IConditionSerializer（内核 Forge API 面；Mekanism 1.20.1 @Mod 构造管线引用的真实形态，
 * Round 1 v4 真实案例：NoClassDefFoundError net/minecraftforge/common/crafting/conditions/IConditionSerializer）。
 */
public interface IConditionSerializer {

    Object fromJson(Object json);

    Object toJson(Object value);
}
