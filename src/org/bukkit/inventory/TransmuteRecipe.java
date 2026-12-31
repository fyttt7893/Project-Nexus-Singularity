// T3-E 行为化深化：implements Recipe；input/material 真实字段。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class TransmuteRecipe implements org.bukkit.inventory.Recipe {
    private org.bukkit.inventory.RecipeChoice __nexus_input;
    private org.bukkit.inventory.RecipeChoice __nexus_material;

    public TransmuteRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.TransmuteRecipe.<init>", "<init>()");
    }

    public org.bukkit.inventory.RecipeChoice getInput() {
        BehaviorProbe.record("org.bukkit.inventory.TransmuteRecipe.getInput", "getInput()");
        return __nexus_input;
    }

    public org.bukkit.inventory.RecipeChoice getMaterial() {
        BehaviorProbe.record("org.bukkit.inventory.TransmuteRecipe.getMaterial", "getMaterial()");
        return __nexus_material;
    }

    public void setInput(org.bukkit.inventory.RecipeChoice p0) {
        BehaviorProbe.record("org.bukkit.inventory.TransmuteRecipe.setInput", "setInput(org.bukkit.inventory.RecipeChoice)");
        __nexus_input = p0;
    }

    public void setMaterial(org.bukkit.inventory.RecipeChoice p0) {
        BehaviorProbe.record("org.bukkit.inventory.TransmuteRecipe.setMaterial", "setMaterial(org.bukkit.inventory.RecipeChoice)");
        __nexus_material = p0;
    }
}
