// T3-E 行为化深化：真实键值状态（lore/Map 附魔/Set 旗标/属性对/PDC），全方法无空壳。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class ItemMeta {
    private java.lang.String __nexus_displayName;
    private net.kyori.adventure.text.Component __nexus_displayNameComponent;
    private net.kyori.adventure.text.Component __nexus_customNameComponent;
    private java.lang.String __nexus_itemName;
    private net.kyori.adventure.text.Component __nexus_itemNameComponent;
    private java.util.List __nexus_lore;
    private java.util.List __nexus_loreComponents;
    private java.lang.Integer __nexus_customModelData;
    private org.bukkit.inventory.meta.components.CustomModelDataComponent __nexus_customModelDataComponent;
    private org.bukkit.NamespacedKey __nexus_itemModel;
    private boolean __nexus_unbreakable;
    private java.lang.Integer __nexus_maxStackSize;
    private final java.util.Map __nexus_enchants = new java.util.HashMap();
    private final java.util.Set __nexus_itemFlags = new java.util.LinkedHashSet();
    private final java.util.List __nexus_attributePairs = new java.util.ArrayList();
    private final org.bukkit.inventory.meta.ItemMeta.__NexusPdc __nexus_pdc = new org.bukkit.inventory.meta.ItemMeta.__NexusPdc();

    public boolean addAttributeModifier(org.bukkit.attribute.Attribute p0, org.bukkit.attribute.AttributeModifier p1) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.addAttributeModifier", "addAttributeModifier(org.bukkit.attribute.Attribute,org.bukkit.attribute.AttributeModifier)");
        if (p0 == null || p1 == null) {
            return false;
        }
        __nexus_attributePairs.add(new Object[]{p0, p1});
        return true;
    }

    public boolean addEnchant(org.bukkit.enchantments.Enchantment p0, int p1, boolean p2) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.addEnchant", "addEnchant(org.bukkit.enchantments.Enchantment,int,boolean)");
        if (p0 == null) {
            return false;
        }
        __nexus_enchants.put(p0, Integer.valueOf(p1));
        return true;
    }

    public void addItemFlags(org.bukkit.inventory.ItemFlag[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.addItemFlags", "addItemFlags(org.bukkit.inventory.ItemFlag[])");
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                __nexus_itemFlags.add(p0[i]);
            }
        }
    }

    public net.kyori.adventure.text.Component customName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.customName", "customName()");
        return __nexus_customNameComponent;
    }

    public void customName(net.kyori.adventure.text.Component p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.customName", "customName(net.kyori.adventure.text.Component)");
        __nexus_customNameComponent = p0;
    }

    public net.kyori.adventure.text.Component displayName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.displayName", "displayName()");
        return __nexus_displayNameComponent;
    }

    public void displayName(net.kyori.adventure.text.Component p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.displayName", "displayName(net.kyori.adventure.text.Component)");
        __nexus_displayNameComponent = p0;
    }

    public com.google.common.collect.Multimap getAttributeModifiers() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getAttributeModifiers", "getAttributeModifiers()");
        if (__nexus_attributePairs.isEmpty()) {
            return null;
        }
        com.google.common.collect.Multimap mm = com.google.common.collect.HashMultimap.create();
        for (java.util.Iterator it = __nexus_attributePairs.iterator(); it.hasNext(); ) {
            Object[] pair = (Object[]) it.next();
            mm.put(pair[0], pair[1]);
        }
        return mm;
    }

    /** R2-7（真实 Bukkit 面）：指定属性的全部修改器；无则 null。 */
    public java.util.Collection getAttributeModifiers(org.bukkit.attribute.Attribute attribute) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getAttributeModifiers",
                "getAttributeModifiers(org.bukkit.attribute.Attribute)");
        if (attribute == null) {
            throw new IllegalArgumentException("getAttributeModifiers: attribute cannot be null");
        }
        java.util.List out = new java.util.ArrayList();
        for (java.util.Iterator it = __nexus_attributePairs.iterator(); it.hasNext(); ) {
            Object[] pair = (Object[]) it.next();
            if (java.util.Objects.equals(pair[0], attribute)) {
                out.add(pair[1]);
            }
        }
        return out.isEmpty() ? null : out;
    }

    /** R2-7（真实 Bukkit 面）：作用于指定槽位的（属性 → 修改器）；无则 null。 */
    public com.google.common.collect.Multimap getAttributeModifiers(org.bukkit.inventory.EquipmentSlot slot) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getAttributeModifiers",
                "getAttributeModifiers(org.bukkit.inventory.EquipmentSlot)");
        if (slot == null) {
            throw new IllegalArgumentException("getAttributeModifiers: slot cannot be null");
        }
        com.google.common.collect.Multimap out = com.google.common.collect.HashMultimap.create();
        for (java.util.Iterator it = __nexus_attributePairs.iterator(); it.hasNext(); ) {
            Object[] pair = (Object[]) it.next();
            if (modifierAppliesTo(pair[1], slot)) {
                out.put(pair[0], pair[1]);
            }
        }
        return out.isEmpty() ? null : out;
    }

    /** R2-7（真实 Bukkit 面）：整体替换属性修改器（null = 清空）。 */
    public void setAttributeModifiers(com.google.common.collect.Multimap attributeModifiers) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setAttributeModifiers",
                "setAttributeModifiers(com.google.common.collect.Multimap)");
        __nexus_attributePairs.clear();
        if (attributeModifiers != null) {
            for (Object entry : attributeModifiers.entries()) {
                java.util.Map.Entry e = (java.util.Map.Entry) entry;
                __nexus_attributePairs.add(new Object[]{e.getKey(), e.getValue()});
            }
        }
    }

    /** 修改器是否作用于槽位（固定槽等值；任意槽 = null/ANY 组全命中）。 */
    private static boolean modifierAppliesTo(Object modifier, org.bukkit.inventory.EquipmentSlot slot) {
        if (!(modifier instanceof org.bukkit.attribute.AttributeModifier)) {
            return false;
        }
        org.bukkit.attribute.AttributeModifier m = (org.bukkit.attribute.AttributeModifier) modifier;
        org.bukkit.inventory.EquipmentSlot fixed = m.getSlot();
        if (fixed != null) {
            return fixed == slot;
        }
        org.bukkit.inventory.EquipmentSlotGroup group = m.getSlotGroup();
        return group == null || group.test(slot);
    }

    public int getCustomModelData() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getCustomModelData", "getCustomModelData()");
        return __nexus_customModelData == null ? 0 : __nexus_customModelData.intValue();
    }

    public org.bukkit.inventory.meta.components.CustomModelDataComponent getCustomModelDataComponent() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getCustomModelDataComponent", "getCustomModelDataComponent()");
        return __nexus_customModelDataComponent;
    }

    public java.lang.String getDisplayName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getDisplayName", "getDisplayName()");
        return __nexus_displayName;
    }

    public int getEnchantLevel(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getEnchantLevel", "getEnchantLevel(org.bukkit.enchantments.Enchantment)");
        if (p0 == null) {
            return 0;
        }
        Object lvl = __nexus_enchants.get(p0);
        return lvl instanceof Integer ? ((Integer) lvl).intValue() : 0;
    }

    public java.util.Map getEnchants() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getEnchants", "getEnchants()");
        return java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap(__nexus_enchants));
    }

    public java.util.Set getItemFlags() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getItemFlags", "getItemFlags()");
        return java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet(__nexus_itemFlags));
    }

    public org.bukkit.NamespacedKey getItemModel() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getItemModel", "getItemModel()");
        return __nexus_itemModel;
    }

    public java.lang.String getItemName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getItemName", "getItemName()");
        return __nexus_itemName;
    }

    public int getMaxStackSize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getMaxStackSize", "getMaxStackSize()");
        return __nexus_maxStackSize == null ? 64 : __nexus_maxStackSize.intValue();
    }

    public org.bukkit.persistence.PersistentDataContainer getPersistentDataContainer() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getPersistentDataContainer", "getPersistentDataContainer()");
        return __nexus_pdc;
    }

    public boolean hasAttributeModifiers() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasAttributeModifiers", "hasAttributeModifiers()");
        return !__nexus_attributePairs.isEmpty();
    }

    public boolean hasCustomModelData() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasCustomModelData", "hasCustomModelData()");
        return __nexus_customModelData != null || __nexus_customModelDataComponent != null;
    }

    public boolean hasCustomName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasCustomName", "hasCustomName()");
        return __nexus_customNameComponent != null;
    }

    public boolean hasDisplayName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasDisplayName", "hasDisplayName()");
        return __nexus_displayName != null || __nexus_displayNameComponent != null;
    }

    public boolean hasEnchant(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasEnchant", "hasEnchant(org.bukkit.enchantments.Enchantment)");
        return p0 != null && __nexus_enchants.containsKey(p0);
    }

    public boolean hasEnchants() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasEnchants", "hasEnchants()");
        return !__nexus_enchants.isEmpty();
    }

    public boolean hasItemModel() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasItemModel", "hasItemModel()");
        return __nexus_itemModel != null;
    }

    public boolean hasItemName() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasItemName", "hasItemName()");
        return __nexus_itemName != null || __nexus_itemNameComponent != null;
    }

    public boolean hasLore() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasLore", "hasLore()");
        return (__nexus_lore != null && !__nexus_lore.isEmpty())
                || (__nexus_loreComponents != null && !__nexus_loreComponents.isEmpty());
    }

    public boolean hasMaxStackSize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hasMaxStackSize", "hasMaxStackSize()");
        return __nexus_maxStackSize != null;
    }

    public boolean isUnbreakable() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.isUnbreakable", "isUnbreakable()");
        return __nexus_unbreakable;
    }

    public void itemName(net.kyori.adventure.text.Component p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.itemName", "itemName(net.kyori.adventure.text.Component)");
        __nexus_itemNameComponent = p0;
    }

    public boolean removeAttributeModifier(org.bukkit.attribute.Attribute p0, org.bukkit.attribute.AttributeModifier p1) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.removeAttributeModifier", "removeAttributeModifier(org.bukkit.attribute.Attribute,org.bukkit.attribute.AttributeModifier)");
        boolean removed = false;
        for (java.util.Iterator it = __nexus_attributePairs.iterator(); it.hasNext(); ) {
            Object[] pair = (Object[]) it.next();
            if (java.util.Objects.equals(pair[0], p0) && java.util.Objects.equals(pair[1], p1)) {
                it.remove();
                removed = true;
            }
        }
        return removed;
    }

    /** R2-7（真实 Bukkit 面）：移除指定属性的全部修改器；是否有移除。 */
    public boolean removeAttributeModifier(org.bukkit.attribute.Attribute attribute) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.removeAttributeModifier",
                "removeAttributeModifier(org.bukkit.attribute.Attribute)");
        if (attribute == null) {
            throw new IllegalArgumentException("removeAttributeModifier: attribute cannot be null");
        }
        boolean removed = __nexus_attributePairs.removeIf(
                pair -> java.util.Objects.equals(((Object[]) pair)[0], attribute));
        return removed;
    }

    /** R2-7（真实 Bukkit 面）：移除作用于指定槽位的全部修改器；是否有移除。 */
    public boolean removeAttributeModifier(org.bukkit.inventory.EquipmentSlot slot) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.removeAttributeModifier",
                "removeAttributeModifier(org.bukkit.inventory.EquipmentSlot)");
        if (slot == null) {
            throw new IllegalArgumentException("removeAttributeModifier: slot cannot be null");
        }
        boolean removed = __nexus_attributePairs.removeIf(
                pair -> modifierAppliesTo(((Object[]) pair)[1], slot));
        return removed;
    }

    public boolean removeEnchant(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.removeEnchant", "removeEnchant(org.bukkit.enchantments.Enchantment)");
        return p0 != null && __nexus_enchants.remove(p0) != null;
    }

    public void removeItemFlags(org.bukkit.inventory.ItemFlag[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.removeItemFlags", "removeItemFlags(org.bukkit.inventory.ItemFlag[])");
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                __nexus_itemFlags.remove(p0[i]);
            }
        }
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.serialize", "serialize()");
        return __nexus_stateMap();
    }

    public void setCustomModelData(java.lang.Integer p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setCustomModelData", "setCustomModelData(java.lang.Integer)");
        __nexus_customModelData = p0;
    }

    public void setCustomModelDataComponent(org.bukkit.inventory.meta.components.CustomModelDataComponent p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setCustomModelDataComponent", "setCustomModelDataComponent(org.bukkit.inventory.meta.components.CustomModelDataComponent)");
        __nexus_customModelDataComponent = p0;
    }

    public void setDisplayName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setDisplayName", "setDisplayName(java.lang.String)");
        __nexus_displayName = p0;
    }

    public void setItemModel(org.bukkit.NamespacedKey p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setItemModel", "setItemModel(org.bukkit.NamespacedKey)");
        __nexus_itemModel = p0;
    }

    public void setItemName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setItemName", "setItemName(java.lang.String)");
        __nexus_itemName = p0;
    }

    public void setMaxStackSize(java.lang.Integer p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setMaxStackSize", "setMaxStackSize(java.lang.Integer)");
        __nexus_maxStackSize = p0;
    }

    public void setUnbreakable(boolean p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setUnbreakable", "setUnbreakable(boolean)");
        __nexus_unbreakable = p0;
    }

    public org.bukkit.inventory.meta.ItemMeta$Spigot spigot() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.spigot", "spigot()");
        return new org.bukkit.inventory.meta.ItemMeta$Spigot(this);
    }

    public void setLore(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.setLore", "setLore(java.util.List)");
        __nexus_lore = p0 == null ? null : new java.util.ArrayList(p0);
    }

    public java.util.List getLore() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getLore", "getLore()");
        return __nexus_lore == null ? null : new java.util.ArrayList(__nexus_lore);
    }

    public void lore(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.lore", "lore(java.util.List)");
        __nexus_loreComponents = p0 == null ? null : new java.util.ArrayList(p0);
    }

    public java.util.List lore() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.lore", "lore()");
        return __nexus_loreComponents == null ? null : new java.util.ArrayList(__nexus_loreComponents);
    }

    public java.lang.String getAsString() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.getAsString", "getAsString()");
        return String.valueOf(__nexus_stateMap());
    }

    public org.bukkit.inventory.meta.ItemMeta clone() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.clone", "clone()");
        org.bukkit.inventory.meta.ItemMeta c = new org.bukkit.inventory.meta.ItemMeta();
        c.__nexus_displayName = __nexus_displayName;
        c.__nexus_displayNameComponent = __nexus_displayNameComponent;
        c.__nexus_customNameComponent = __nexus_customNameComponent;
        c.__nexus_itemName = __nexus_itemName;
        c.__nexus_itemNameComponent = __nexus_itemNameComponent;
        c.__nexus_lore = __nexus_lore == null ? null : new java.util.ArrayList(__nexus_lore);
        c.__nexus_loreComponents = __nexus_loreComponents == null ? null : new java.util.ArrayList(__nexus_loreComponents);
        c.__nexus_customModelData = __nexus_customModelData;
        c.__nexus_customModelDataComponent = __nexus_customModelDataComponent;
        c.__nexus_itemModel = __nexus_itemModel;
        c.__nexus_unbreakable = __nexus_unbreakable;
        c.__nexus_maxStackSize = __nexus_maxStackSize;
        c.__nexus_enchants.putAll(__nexus_enchants);
        c.__nexus_itemFlags.addAll(__nexus_itemFlags);
        c.__nexus_attributePairs.addAll(__nexus_attributePairs);
        c.__nexus_pdc.__nexus_data.putAll(__nexus_pdc.__nexus_data);
        return c;
    }

    public boolean equals(java.lang.Object p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.equals", "equals(java.lang.Object)");
        if (this == p0) {
            return true;
        }
        if (!(p0 instanceof org.bukkit.inventory.meta.ItemMeta)) {
            return false;
        }
        org.bukkit.inventory.meta.ItemMeta o = (org.bukkit.inventory.meta.ItemMeta) p0;
        return java.util.Objects.equals(__nexus_displayName, o.__nexus_displayName)
                && java.util.Objects.equals(__nexus_displayNameComponent, o.__nexus_displayNameComponent)
                && java.util.Objects.equals(__nexus_customNameComponent, o.__nexus_customNameComponent)
                && java.util.Objects.equals(__nexus_itemName, o.__nexus_itemName)
                && java.util.Objects.equals(__nexus_itemNameComponent, o.__nexus_itemNameComponent)
                && java.util.Objects.equals(__nexus_lore, o.__nexus_lore)
                && java.util.Objects.equals(__nexus_loreComponents, o.__nexus_loreComponents)
                && java.util.Objects.equals(__nexus_customModelData, o.__nexus_customModelData)
                && java.util.Objects.equals(__nexus_itemModel, o.__nexus_itemModel)
                && __nexus_unbreakable == o.__nexus_unbreakable
                && java.util.Objects.equals(__nexus_maxStackSize, o.__nexus_maxStackSize)
                && __nexus_enchants.equals(o.__nexus_enchants)
                && __nexus_itemFlags.equals(o.__nexus_itemFlags)
                && __nexus_attributePairs.equals(o.__nexus_attributePairs)
                && __nexus_pdc.__nexus_data.equals(o.__nexus_pdc.__nexus_data);
    }

    public int hashCode() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.hashCode", "hashCode()");
        return java.util.Objects.hash(__nexus_displayName, __nexus_displayNameComponent,
                __nexus_customNameComponent, __nexus_itemName, __nexus_itemNameComponent,
                __nexus_lore, __nexus_customModelData, __nexus_itemModel,
                Boolean.valueOf(__nexus_unbreakable), __nexus_maxStackSize,
                __nexus_enchants, __nexus_itemFlags, __nexus_pdc.__nexus_data);
    }

    public java.lang.String toString() {
        BehaviorProbe.record("org.bukkit.inventory.meta.ItemMeta.toString", "toString()");
        return getAsString();
    }

    private java.util.Map __nexus_stateMap() {
        java.util.Map m = new java.util.LinkedHashMap();
        if (__nexus_displayName != null) {
            m.put("display-name", __nexus_displayName);
        }
        if (__nexus_displayNameComponent != null) {
            m.put("display-name-component", __nexus_displayNameComponent);
        }
        if (__nexus_customNameComponent != null) {
            m.put("custom-name-component", __nexus_customNameComponent);
        }
        if (__nexus_itemName != null) {
            m.put("item-name", __nexus_itemName);
        }
        if (__nexus_itemNameComponent != null) {
            m.put("item-name-component", __nexus_itemNameComponent);
        }
        if (__nexus_lore != null) {
            m.put("lore", new java.util.ArrayList(__nexus_lore));
        }
        if (__nexus_loreComponents != null) {
            m.put("lore-components", new java.util.ArrayList(__nexus_loreComponents));
        }
        if (__nexus_customModelData != null) {
            m.put("custom-model-data", __nexus_customModelData);
        }
        if (__nexus_customModelDataComponent != null) {
            m.put("custom-model-data-component", __nexus_customModelDataComponent);
        }
        if (__nexus_itemModel != null) {
            m.put("item-model", __nexus_itemModel);
        }
        if (!__nexus_enchants.isEmpty()) {
            m.put("enchants", new java.util.LinkedHashMap(__nexus_enchants));
        }
        if (!__nexus_itemFlags.isEmpty()) {
            m.put("ItemFlags", new java.util.ArrayList(__nexus_itemFlags));
        }
        if (__nexus_unbreakable) {
            m.put("unbreakable", Boolean.TRUE);
        }
        if (__nexus_maxStackSize != null) {
            m.put("max-stack-size", __nexus_maxStackSize);
        }
        if (!__nexus_attributePairs.isEmpty()) {
            m.put("attribute-modifiers", new java.util.ArrayList(__nexus_attributePairs));
        }
        if (!__nexus_pdc.__nexus_data.isEmpty()) {
            m.put("persistent-data", new java.util.LinkedHashMap(__nexus_pdc.__nexus_data));
        }
        return m;
    }

    static final class __NexusPdc implements org.bukkit.persistence.PersistentDataContainer {
        private final java.util.Map __nexus_data = new java.util.LinkedHashMap();

        public void set(org.bukkit.NamespacedKey p0, org.bukkit.persistence.PersistentDataType p1, java.lang.Object p2) {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.set", "set(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType,java.lang.Object)");
            if (p0 == null) {
                throw new IllegalArgumentException("set: key cannot be null");
            }
            if (p1 == null) {
                throw new IllegalArgumentException("set: type cannot be null");
            }
            if (p2 == null) {
                throw new IllegalArgumentException("set: value cannot be null (use remove(key) instead)");
            }
            if (!p1.getComplexType().isInstance(p2)) {
                throw new IllegalArgumentException("set: value of " + p2.getClass().getName()
                        + " does not match type " + p1.getComplexType().getName());
            }
            __nexus_data.put(p0, p2);
        }

        public java.lang.Object get(org.bukkit.NamespacedKey p0, org.bukkit.persistence.PersistentDataType p1) {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.get", "get(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType)");
            if (p0 == null || p1 == null) {
                throw new IllegalArgumentException("get: key/type cannot be null");
            }
            java.lang.Object v = __nexus_data.get(p0);
            return p1.getComplexType().isInstance(v) ? v : null;
        }

        public java.lang.Object getOrDefault(org.bukkit.NamespacedKey p0, org.bukkit.persistence.PersistentDataType p1, java.lang.Object p2) {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.getOrDefault", "getOrDefault(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType,java.lang.Object)");
            java.lang.Object v = get(p0, p1);
            return v != null ? v : p2;
        }

        public boolean has(org.bukkit.NamespacedKey p0) {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.has", "has(org.bukkit.NamespacedKey)");
            if (p0 == null) {
                throw new IllegalArgumentException("has: key cannot be null");
            }
            return __nexus_data.containsKey(p0);
        }

        public boolean has(org.bukkit.NamespacedKey p0, org.bukkit.persistence.PersistentDataType p1) {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.has", "has(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType)");
            return get(p0, p1) != null;
        }

        public void remove(org.bukkit.NamespacedKey p0) {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.remove", "remove(org.bukkit.NamespacedKey)");
            if (p0 == null) {
                throw new IllegalArgumentException("remove: key cannot be null");
            }
            __nexus_data.remove(p0);
        }

        public java.util.Set getKeys() {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.getKeys", "getKeys()");
            return java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet(__nexus_data.keySet()));
        }

        public boolean isEmpty() {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.isEmpty", "isEmpty()");
            return __nexus_data.isEmpty();
        }

        /** R2-7：真实字节往返（Paper 面；自描述 JDK 序列化载荷，与 CraftPDC 同格式）。 */
        public void readFromBytes(byte[] p0) {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.readFromBytes", "readFromBytes(byte[])");
            if (p0 == null) {
                throw new IllegalArgumentException("readFromBytes: bytes cannot be null");
            }
            if (p0.length == 0) {
                throw new IllegalArgumentException("readFromBytes: bytes cannot be empty");
            }
            try (java.io.ObjectInputStream ois = new java.io.ObjectInputStream(
                    new java.io.ByteArrayInputStream(p0))) {
                java.lang.Object raw = ois.readObject();
                if (!(raw instanceof java.util.Map)) {
                    throw new IllegalArgumentException("readFromBytes: payload is not a map (" + raw + ")");
                }
                __nexus_data.clear();
                for (java.util.Iterator it = ((java.util.Map) raw).entrySet().iterator(); it.hasNext(); ) {
                    java.util.Map.Entry e = (java.util.Map.Entry) it.next();
                    if (e.getKey() instanceof org.bukkit.NamespacedKey) {
                        __nexus_data.put(e.getKey(), e.getValue());
                    }
                }
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Throwable corrupt) {
                throw new IllegalArgumentException("readFromBytes: corrupt payload (" + corrupt + ")");
            }
        }

        /** R2-7：序列化为字节（readFromBytes 往返一致）。 */
        public byte[] writeToBytes() {
            BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.writeToBytes", "writeToBytes()");
            try (java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
                oos.writeObject(new java.util.LinkedHashMap(__nexus_data));
                oos.flush();
                return bos.toByteArray();
            } catch (java.io.IOException e) {
                throw new IllegalArgumentException("writeToBytes: payload not serializable (" + e + ")");
            }
        }
    }
}
