// T3-E 行为化深化：implements Recipe；input/result 真实字段（构造器/设置器缺失时为 ABSENT null）。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class FurnaceRecipe implements org.bukkit.inventory.Recipe {
    private org.bukkit.inventory.ItemStack __nexus_input;
    private org.bukkit.inventory.ItemStack __nexus_result;
    private org.bukkit.inventory.RecipeChoice __nexus_inputChoice;

    public FurnaceRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceRecipe.<init>", "<init>()");
    }

    public org.bukkit.inventory.ItemStack getInput() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceRecipe.getInput", "getInput()");
        return __nexus_input;
    }

    public org.bukkit.inventory.RecipeChoice getInputChoice() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceRecipe.getInputChoice", "getInputChoice()");
        return __nexus_inputChoice;
    }

    public org.bukkit.inventory.ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceRecipe.getResult", "getResult()");
        return __nexus_result;
    }

    public void setInput(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceRecipe.setInput", "setInput(org.bukkit.inventory.ItemStack)");
        __nexus_input = p0;
    }

    public void setResult(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceRecipe.setResult", "setResult(org.bukkit.inventory.ItemStack)");
        __nexus_result = p0;
    }

    public void setInputChoice(org.bukkit.inventory.RecipeChoice p0) {
        BehaviorProbe.record("org.bukkit.inventory.FurnaceRecipe.setInputChoice", "setInputChoice(org.bukkit.inventory.RecipeChoice)");
        __nexus_inputChoice = p0;
    }
}
