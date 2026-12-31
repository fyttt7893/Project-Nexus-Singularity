// T3-E 行为化深化：choices 真实 List 存取；Material... 构造器与 getChoices 补齐。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class RecipeChoice$MaterialChoice extends org.bukkit.inventory.RecipeChoice {
    private final java.util.List __nexus_choices = new java.util.ArrayList();
    private org.bukkit.Tag __nexus_tag;

    public RecipeChoice$MaterialChoice(org.bukkit.Tag p0) {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.<init>", "<init>(org.bukkit.Tag)");
        __nexus_tag = p0;
    }

    public RecipeChoice$MaterialChoice(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.<init>", "<init>(org.bukkit.inventory.ItemStack)");
        if (p0 != null) {
            __nexus_choices.add(p0.getType());
        }
    }

    public RecipeChoice$MaterialChoice(org.bukkit.Material[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.<init>", "<init>(org.bukkit.Material[])");
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                __nexus_choices.add(p0[i]);
            }
        }
    }

    public RecipeChoice$MaterialChoice() {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.<init>", "<init>()");
    }

    public org.bukkit.inventory.ItemStack getItemStack() {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.getItemStack", "getItemStack()");
        if (__nexus_choices.isEmpty()) {
            return null;
        }
        return new org.bukkit.inventory.ItemStack((org.bukkit.Material) __nexus_choices.get(0));
    }

    public java.util.List getChoices() {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.getChoices", "getChoices()");
        return java.util.Collections.unmodifiableList(new java.util.ArrayList(__nexus_choices));
    }

    public boolean test(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.test", "test(org.bukkit.inventory.ItemStack)");
        if (p0 == null) {
            return false;
        }
        return __nexus_choices.contains(p0.getType());
    }

    public org.bukkit.Tag getTag() {
        BehaviorProbe.record("org.bukkit.inventory.RecipeChoice$MaterialChoice.getTag", "getTag()");
        return __nexus_tag;
    }
}
