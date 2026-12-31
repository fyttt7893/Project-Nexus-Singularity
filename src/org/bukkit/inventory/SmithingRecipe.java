// T3-E 行为化深化：implements Recipe；base/addition 真实字段。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class SmithingRecipe implements org.bukkit.inventory.Recipe {
    private org.bukkit.inventory.RecipeChoice __nexus_addition;
    private org.bukkit.inventory.RecipeChoice __nexus_base;

    public SmithingRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.SmithingRecipe.<init>", "<init>()");
    }

    public org.bukkit.inventory.RecipeChoice getAddition() {
        BehaviorProbe.record("org.bukkit.inventory.SmithingRecipe.getAddition", "getAddition()");
        return __nexus_addition;
    }

    public org.bukkit.inventory.RecipeChoice getBase() {
        BehaviorProbe.record("org.bukkit.inventory.SmithingRecipe.getBase", "getBase()");
        return __nexus_base;
    }

    public void setAddition(org.bukkit.inventory.RecipeChoice p0) {
        BehaviorProbe.record("org.bukkit.inventory.SmithingRecipe.setAddition", "setAddition(org.bukkit.inventory.RecipeChoice)");
        __nexus_addition = p0;
    }

    public void setBase(org.bukkit.inventory.RecipeChoice p0) {
        BehaviorProbe.record("org.bukkit.inventory.SmithingRecipe.setBase", "setBase(org.bukkit.inventory.RecipeChoice)");
        __nexus_base = p0;
    }
}
