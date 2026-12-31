// T3-E 行为化深化：构造器落字段；ingredients 真实 List、fluent 返回 this。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class ShapelessRecipe extends org.bukkit.inventory.CraftingRecipe implements org.bukkit.inventory.Recipe {
    private org.bukkit.inventory.ItemStack __nexus_result;
    private final java.util.List __nexus_ingredients = new java.util.ArrayList();

    public ShapelessRecipe(org.bukkit.NamespacedKey p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.<init>", "<init>(org.bukkit.NamespacedKey,org.bukkit.inventory.ItemStack)");
        __nexus_result = p1;
    }

    public ShapelessRecipe(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.<init>", "<init>(org.bukkit.inventory.ItemStack)");
        __nexus_result = p0;
    }

    public ShapelessRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.<init>", "<init>()");
    }

    public org.bukkit.inventory.ShapelessRecipe addIngredient(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.addIngredient", "addIngredient(org.bukkit.Material)");
        __nexus_ingredients.add(p0);
        return this;
    }

    public org.bukkit.inventory.ShapelessRecipe addIngredient(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.addIngredient", "addIngredient(org.bukkit.inventory.ItemStack)");
        __nexus_ingredients.add(p0);
        return this;
    }

    public org.bukkit.inventory.ShapelessRecipe addIngredient(org.bukkit.inventory.RecipeChoice p0) {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.addIngredient", "addIngredient(org.bukkit.inventory.RecipeChoice)");
        __nexus_ingredients.add(p0);
        return this;
    }

    public java.util.List getIngredientList() {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.getIngredientList", "getIngredientList()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_ingredients));
    }

    public org.bukkit.inventory.ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.ShapelessRecipe.getResult", "getResult()");
        return __nexus_result;
    }
}
