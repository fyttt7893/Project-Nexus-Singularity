// T3-E 行为化深化：implements Recipe；inputChoice 真实字段。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class StonecuttingRecipe implements org.bukkit.inventory.Recipe {
    private org.bukkit.inventory.RecipeChoice __nexus_inputChoice;

    public StonecuttingRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.StonecuttingRecipe.<init>", "<init>()");
    }

    public org.bukkit.inventory.RecipeChoice getInputChoice() {
        BehaviorProbe.record("org.bukkit.inventory.StonecuttingRecipe.getInputChoice", "getInputChoice()");
        return __nexus_inputChoice;
    }

    public void setInputChoice(org.bukkit.inventory.RecipeChoice p0) {
        BehaviorProbe.record("org.bukkit.inventory.StonecuttingRecipe.setInputChoice", "setInputChoice(org.bukkit.inventory.RecipeChoice)");
        __nexus_inputChoice = p0;
    }
}
