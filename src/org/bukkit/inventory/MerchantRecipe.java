// T3-E 行为化深化：构造器落字段；result/uses/maxUses/demand/ingredients 真实存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class MerchantRecipe implements org.bukkit.inventory.Recipe {
    private org.bukkit.inventory.ItemStack __nexus_result;
    private int __nexus_uses;
    private int __nexus_maxUses;
    private int __nexus_demand;
    private float __nexus_priceMultiplier = 0.0f;
    private int __nexus_villagerExperience;
    private boolean __nexus_experienceReward;
    private final java.util.List __nexus_ingredients = new java.util.ArrayList();

    public MerchantRecipe(org.bukkit.inventory.ItemStack p0, int p1) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.<init>", "<init>(org.bukkit.inventory.ItemStack,int)");
        __nexus_result = p0;
        __nexus_maxUses = p1;
    }

    public MerchantRecipe(org.bukkit.inventory.ItemStack p0, int p1, int p2, boolean p3) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.<init>", "<init>(org.bukkit.inventory.ItemStack,int,int,boolean)");
        __nexus_result = p0;
        __nexus_maxUses = p1;
        __nexus_uses = p2;
        __nexus_experienceReward = p3;
    }

    public MerchantRecipe(org.bukkit.inventory.ItemStack p0, int p1, int p2, boolean p3, int p4, float p5) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.<init>", "<init>(org.bukkit.inventory.ItemStack,int,int,boolean,int,float)");
        __nexus_result = p0;
        __nexus_maxUses = p1;
        __nexus_uses = p2;
        __nexus_experienceReward = p3;
        __nexus_villagerExperience = p4;
        __nexus_priceMultiplier = p5;
    }

    public MerchantRecipe() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.<init>", "<init>()");
    }

    public void addIngredient(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.addIngredient", "addIngredient(org.bukkit.inventory.ItemStack)");
        if (p0 != null) {
            __nexus_ingredients.add(p0);
        }
    }

    public void adjust(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.adjust", "adjust(org.bukkit.inventory.ItemStack)");
        if (p0 != null && __nexus_result != null && __nexus_result.isSimilar(p0)) {
            __nexus_demand++;
        }
    }

    public int getDemand() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.getDemand", "getDemand()");
        return __nexus_demand;
    }

    public int getMaxUses() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.getMaxUses", "getMaxUses()");
        return __nexus_maxUses;
    }

    public float getPriceMultiplier() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.getPriceMultiplier", "getPriceMultiplier()");
        return __nexus_priceMultiplier;
    }

    public org.bukkit.inventory.ItemStack getResult() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.getResult", "getResult()");
        return __nexus_result;
    }

    public int getUses() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.getUses", "getUses()");
        return __nexus_uses;
    }

    public int getVillagerExperience() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.getVillagerExperience", "getVillagerExperience()");
        return __nexus_villagerExperience;
    }

    public boolean hasExperienceReward() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.hasExperienceReward", "hasExperienceReward()");
        return __nexus_experienceReward;
    }

    public java.util.List getIngredients() {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.getIngredients", "getIngredients()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_ingredients));
    }

    public void setDemand(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.setDemand", "setDemand(int)");
        __nexus_demand = p0;
    }

    public void setMaxUses(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.setMaxUses", "setMaxUses(int)");
        __nexus_maxUses = p0;
    }

    public void setUses(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.setUses", "setUses(int)");
        __nexus_uses = p0;
    }

    public void setResult(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.setResult", "setResult(org.bukkit.inventory.ItemStack)");
        __nexus_result = p0;
    }

    public void setPriceMultiplier(float p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.setPriceMultiplier", "setPriceMultiplier(float)");
        __nexus_priceMultiplier = p0;
    }

    public void setVillagerExperience(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.setVillagerExperience", "setVillagerExperience(int)");
        __nexus_villagerExperience = p0;
    }

    public void setExperienceReward(boolean p0) {
        BehaviorProbe.record("org.bukkit.inventory.MerchantRecipe.setExperienceReward", "setExperienceReward(boolean)");
        __nexus_experienceReward = p0;
    }
}
