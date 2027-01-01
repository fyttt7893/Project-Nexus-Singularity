// V9.5：SlimeFun dough MinecraftRecipe 类字面量引用（缺失导致 NCDFE）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public abstract class CookingRecipe implements Recipe {

    protected CookingRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.CookingRecipe.<init>", "<init>()");
    }

    public ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.CookingRecipe.getResult", "getResult()");
        return null;
    }

    public ItemStack getInput() {
        BehaviorProbe.record("org.bukkit.inventory.CookingRecipe.getInput", "getInput()");
        return null;
    }
}
