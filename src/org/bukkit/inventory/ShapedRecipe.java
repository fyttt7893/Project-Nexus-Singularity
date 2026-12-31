// T3-E 行为化深化：构造器落字段；key/result/shape/ingredients 真实键值存取，fluent 返回 this。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class ShapedRecipe extends org.bukkit.inventory.CraftingRecipe implements org.bukkit.inventory.Recipe {
    private org.bukkit.NamespacedKey __nexus_key;
    private org.bukkit.inventory.ItemStack __nexus_result;
    private java.lang.String[] __nexus_shape = new java.lang.String[0];
    private final java.util.Map __nexus_ingredients = new java.util.LinkedHashMap();

    public ShapedRecipe(org.bukkit.NamespacedKey p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.<init>", "<init>(org.bukkit.NamespacedKey,org.bukkit.inventory.ItemStack)");
        __nexus_key = p0;
        __nexus_result = p1;
    }

    public ShapedRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.<init>", "<init>()");
    }

    public java.util.Map getChoiceMap() {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.getChoiceMap", "getChoiceMap()");
        return java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap(__nexus_ingredients));
    }

    public java.util.Map getIngredientMap() {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.getIngredientMap", "getIngredientMap()");
        return java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap(__nexus_ingredients));
    }

    public org.bukkit.inventory.ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.getResult", "getResult()");
        return __nexus_result;
    }

    public java.lang.String[] getShape() {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.getShape", "getShape()");
        return (java.lang.String[]) __nexus_shape.clone();
    }

    public org.bukkit.inventory.ShapedRecipe setIngredient(char p0, org.bukkit.Material p1) {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.setIngredient", "setIngredient(char,org.bukkit.Material)");
        __nexus_ingredients.put(Character.valueOf(p0), p1);
        return this;
    }

    public org.bukkit.inventory.ShapedRecipe setIngredient(char p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.setIngredient", "setIngredient(char,org.bukkit.inventory.ItemStack)");
        __nexus_ingredients.put(Character.valueOf(p0), p1);
        return this;
    }

    public org.bukkit.inventory.ShapedRecipe setIngredient(char p0, org.bukkit.inventory.RecipeChoice p1) {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.setIngredient", "setIngredient(char,org.bukkit.inventory.RecipeChoice)");
        __nexus_ingredients.put(Character.valueOf(p0), p1);
        return this;
    }

    public org.bukkit.inventory.ShapedRecipe shape(java.lang.String[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.shape", "shape(java.lang.String[])");
        __nexus_shape = p0 == null ? new java.lang.String[0] : (java.lang.String[]) p0.clone();
        return this;
    }

    public org.bukkit.NamespacedKey getKey() {
        BehaviorProbe.record("org.bukkit.inventory.ShapedRecipe.getKey", "getKey()");
        return __nexus_key;
    }
}
