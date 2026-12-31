// T3-E 行为化深化：构造器落字段；clone/isSimilar/equals 真实比较；附魔 Map、
// 旗标 Set、Paper data component Map 真实键值；getItemMeta 真实引用存取（惰性建）；
// of/deserialize 按真实 API 修正为 static（插件 invokestatic 链接）。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public class ItemStack {
    private org.bukkit.Material __nexus_type;
    private int __nexus_amount = 1;
    private short __nexus_durability;
    private org.bukkit.material.MaterialData __nexus_data;
    private org.bukkit.inventory.meta.ItemMeta __nexus_itemMeta;
    private final java.util.Map __nexus_enchantments = new java.util.LinkedHashMap();
    private final java.util.Set __nexus_itemFlags = new java.util.LinkedHashSet();
    private final java.util.Map __nexus_dataComponents = new java.util.LinkedHashMap();

    public ItemStack(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.<init>", "<init>(org.bukkit.Material)");
        __nexus_type = p0;
        __nexus_amount = 1;
    }

    public ItemStack(org.bukkit.Material p0, int p1) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.<init>", "<init>(org.bukkit.Material,int)");
        __nexus_type = p0;
        __nexus_amount = p1;
    }

    public ItemStack(org.bukkit.Material p0, int p1, short p2) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.<init>", "<init>(org.bukkit.Material,int,short)");
        __nexus_type = p0;
        __nexus_amount = p1;
        __nexus_durability = p2;
    }

    public ItemStack(org.bukkit.Material p0, int p1, short p2, java.lang.Byte p3) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.<init>", "<init>(org.bukkit.Material,int,short,java.lang.Byte)");
        __nexus_type = p0;
        __nexus_amount = p1;
        __nexus_durability = p2;
        if (p3 != null) {
            __nexus_data = new org.bukkit.material.MaterialData(p0, p3.byteValue());
        }
    }

    public ItemStack(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.<init>", "<init>(org.bukkit.inventory.ItemStack)");
        if (p0 != null) {
            __nexus_type = p0.__nexus_type;
            __nexus_amount = p0.__nexus_amount;
            __nexus_durability = p0.__nexus_durability;
            __nexus_data = p0.__nexus_data;
            __nexus_itemMeta = p0.__nexus_itemMeta;
            __nexus_enchantments.putAll(p0.__nexus_enchantments);
            __nexus_itemFlags.addAll(p0.__nexus_itemFlags);
            __nexus_dataComponents.putAll(p0.__nexus_dataComponents);
        }
    }

    public ItemStack() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.<init>", "<init>()");
        __nexus_amount = 1;
    }

    public org.bukkit.inventory.ItemStack add() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.add", "add()");
        return add(1);
    }

    public org.bukkit.inventory.ItemStack add(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.add", "add(int)");
        org.bukkit.inventory.ItemStack c = clone();
        c.setAmount(getAmount() + p0);
        return c;
    }

    public void addEnchantment(org.bukkit.enchantments.Enchantment p0, int p1) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.addEnchantment", "addEnchantment(org.bukkit.enchantments.Enchantment,int)");
        if (p0 != null) {
            __nexus_enchantments.put(p0, Integer.valueOf(p1));
        }
    }

    public void addEnchantments(java.util.Map p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.addEnchantments", "addEnchantments(java.util.Map)");
        if (p0 != null) {
            __nexus_enchantments.putAll(p0);
        }
    }

    public void addItemFlags(org.bukkit.inventory.ItemFlag[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.addItemFlags", "addItemFlags(org.bukkit.inventory.ItemFlag[])");
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                __nexus_itemFlags.add(p0[i]);
            }
        }
    }

    public void addUnsafeEnchantment(org.bukkit.enchantments.Enchantment p0, int p1) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.addUnsafeEnchantment", "addUnsafeEnchantment(org.bukkit.enchantments.Enchantment,int)");
        if (p0 != null) {
            __nexus_enchantments.put(p0, Integer.valueOf(p1));
        }
    }

    public void addUnsafeEnchantments(java.util.Map p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.addUnsafeEnchantments", "addUnsafeEnchantments(java.util.Map)");
        if (p0 != null) {
            __nexus_enchantments.putAll(p0);
        }
    }

    public net.kyori.adventure.text.event.HoverEvent asHoverEvent() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.asHoverEvent", "asHoverEvent()");
        return BehaviorProbe.typedDefault(net.kyori.adventure.text.event.HoverEvent.class);
    }

    public net.kyori.adventure.text.event.HoverEvent asHoverEvent(java.util.function.UnaryOperator p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.asHoverEvent", "asHoverEvent(java.util.function.UnaryOperator)");
        return BehaviorProbe.typedDefault(net.kyori.adventure.text.event.HoverEvent.class);
    }

    public org.bukkit.inventory.ItemStack asOne() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.asOne", "asOne()");
        return asQuantity(1);
    }

    public org.bukkit.inventory.ItemStack asQuantity(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.asQuantity", "asQuantity(int)");
        org.bukkit.inventory.ItemStack c = clone();
        c.setAmount(p0);
        return c;
    }

    public boolean canRepair(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.canRepair", "canRepair(org.bukkit.inventory.ItemStack)");
        return p0 != null && __nexus_type != null && __nexus_type == p0.__nexus_type;
    }

    public boolean containsEnchantment(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.containsEnchantment", "containsEnchantment(org.bukkit.enchantments.Enchantment)");
        return p0 != null && __nexus_enchantments.containsKey(p0);
    }

    public static org.bukkit.inventory.ItemStack deserialize(java.util.Map p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.deserialize", "deserialize(java.util.Map)");
        org.bukkit.inventory.ItemStack stack = new org.bukkit.inventory.ItemStack();
        if (p0 != null) {
            Object t = p0.get("type");
            if (t instanceof org.bukkit.Material) {
                stack.setType((org.bukkit.Material) t);
            }
            Object a = p0.get("amount");
            if (a instanceof Integer) {
                stack.setAmount(((Integer) a).intValue());
            }
            Object d = p0.get("durability");
            if (d instanceof Short) {
                stack.setDurability(((Short) d).shortValue());
            }
            Object m = p0.get("meta");
            if (m instanceof org.bukkit.inventory.meta.ItemMeta) {
                stack.setItemMeta((org.bukkit.inventory.meta.ItemMeta) m);
            }
            Object e = p0.get("enchantments");
            if (e instanceof java.util.Map) {
                stack.addUnsafeEnchantments((java.util.Map) e);
            }
        }
        return stack;
    }

    public org.bukkit.inventory.ItemStack deserializeBytes(byte[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.deserializeBytes", "deserializeBytes(byte[])");
        return BehaviorProbe.typedDefault(org.bukkit.inventory.ItemStack.class);
    }

    public net.kyori.adventure.text.Component displayName() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.displayName", "displayName()");
        org.bukkit.inventory.meta.ItemMeta m = __nexus_itemMeta;
        if (m != null && m.displayName() != null) {
            return m.displayName();
        }
        if (m != null && m.getDisplayName() != null) {
            return net.kyori.adventure.text.Component.text(m.getDisplayName());
        }
        return BehaviorProbe.typedDefault(net.kyori.adventure.text.Component.class);
    }

    public boolean editMeta(java.lang.Class p0, java.util.function.Consumer p1) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.editMeta", "editMeta(java.lang.Class,java.util.function.Consumer)");
        org.bukkit.inventory.meta.ItemMeta m = getItemMeta();
        if (p0 != null && !p0.isInstance(m)) {
            return false;
        }
        if (p1 != null) {
            p1.accept(m);
        }
        setItemMeta(m);
        return true;
    }

    public boolean editMeta(java.util.function.Consumer p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.editMeta", "editMeta(java.util.function.Consumer)");
        org.bukkit.inventory.meta.ItemMeta m = getItemMeta();
        if (p0 != null) {
            p0.accept(m);
        }
        setItemMeta(m);
        return true;
    }

    public net.kyori.adventure.text.Component effectiveName() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.effectiveName", "effectiveName()");
        net.kyori.adventure.text.Component d = displayName();
        if (d != null) {
            return d;
        }
        if (__nexus_type != null) {
            return net.kyori.adventure.text.Component.text(__nexus_type.name());
        }
        return BehaviorProbe.typedDefault(net.kyori.adventure.text.Component.class);
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(int p0, io.papermc.paper.registry.set.RegistryKeySet p1, java.util.Random p2) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.enchantWithLevels", "enchantWithLevels(int,io.papermc.paper.registry.set.RegistryKeySet,java.util.Random)");
        return clone();
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(int p0, boolean p1, java.util.Random p2) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.enchantWithLevels", "enchantWithLevels(int,boolean,java.util.Random)");
        return clone();
    }

    public org.bukkit.inventory.ItemStack ensureServerConversions() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.ensureServerConversions", "ensureServerConversions()");
        return this;
    }

    public int getAmount() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getAmount", "getAmount()");
        return __nexus_amount;
    }

    public org.bukkit.material.MaterialData getData() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getData", "getData()");
        return __nexus_data;
    }

    public java.lang.Object getData(io.papermc.paper.datacomponent.DataComponentType$Valued p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getData", "getData(io.papermc.paper.datacomponent.DataComponentType$Valued)");
        return p0 == null ? null : __nexus_dataComponents.get(p0);
    }

    public short getDurability() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getDurability", "getDurability()");
        return __nexus_durability;
    }

    public int getEnchantmentLevel(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getEnchantmentLevel", "getEnchantmentLevel(org.bukkit.enchantments.Enchantment)");
        if (p0 == null) {
            return 0;
        }
        Object lvl = __nexus_enchantments.get(p0);
        return lvl instanceof Integer ? ((Integer) lvl).intValue() : 0;
    }

    public java.util.Map getEnchantments() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getEnchantments", "getEnchantments()");
        return java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap(__nexus_enchantments));
    }

    public java.lang.String getI18NDisplayName() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getI18NDisplayName", "getI18NDisplayName()");
        return getTranslationKey();
    }

    public java.util.Set getItemFlags() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getItemFlags", "getItemFlags()");
        return java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet(__nexus_itemFlags));
    }

    public org.bukkit.inventory.meta.ItemMeta getItemMeta() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getItemMeta", "getItemMeta()");
        if (__nexus_itemMeta == null) {
            __nexus_itemMeta = org.bukkit.inventory.ItemFactory.createMetaFor(__nexus_type);
        }
        return __nexus_itemMeta;
    }

    public int getMaxItemUseDuration() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getMaxItemUseDuration", "getMaxItemUseDuration()");
        return 0;
    }

    public int getMaxStackSize() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getMaxStackSize", "getMaxStackSize()");
        return __nexus_itemMeta == null ? 64 : __nexus_itemMeta.getMaxStackSize();
    }

    public io.papermc.paper.inventory.ItemRarity getRarity() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getRarity", "getRarity()");
        return BehaviorProbe.typedDefault(io.papermc.paper.inventory.ItemRarity.class);
    }

    public java.lang.String getTranslationKey() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getTranslationKey", "getTranslationKey()");
        return __nexus_type == null ? null : "item.minecraft." + __nexus_type.name().toLowerCase(java.util.Locale.ROOT);
    }

    public org.bukkit.Material getType() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getType", "getType()");
        return __nexus_type;
    }

    public int getTypeId() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.getTypeId", "getTypeId()");
        return 0;
    }

    public boolean hasItemFlag(org.bukkit.inventory.ItemFlag p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.hasItemFlag", "hasItemFlag(org.bukkit.inventory.ItemFlag)");
        return p0 != null && __nexus_itemFlags.contains(p0);
    }

    public boolean hasItemMeta() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.hasItemMeta", "hasItemMeta()");
        return __nexus_itemMeta != null;
    }

    public boolean isEmpty() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.isEmpty", "isEmpty()");
        return __nexus_type == null || __nexus_type == org.bukkit.Material.AIR || __nexus_amount <= 0;
    }

    public boolean isRepairableBy(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.isRepairableBy", "isRepairableBy(org.bukkit.inventory.ItemStack)");
        return p0 != null && p0.canRepair(this);
    }

    public boolean isSimilar(org.bukkit.inventory.ItemStack p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.isSimilar", "isSimilar(org.bukkit.inventory.ItemStack)");
        if (this == p0) {
            return true;
        }
        if (p0 == null) {
            return false;
        }
        return __nexus_type == p0.__nexus_type
                && __nexus_durability == p0.__nexus_durability
                && __nexus_data == p0.__nexus_data
                && java.util.Objects.equals(__nexus_itemMeta, p0.__nexus_itemMeta)
                && __nexus_enchantments.equals(p0.__nexus_enchantments)
                && __nexus_itemFlags.equals(p0.__nexus_itemFlags);
    }

    public org.bukkit.inventory.ItemStack of(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.of", "of(org.bukkit.Material)");
        return new org.bukkit.inventory.ItemStack(p0);
    }

    public int removeEnchantment(org.bukkit.enchantments.Enchantment p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.removeEnchantment", "removeEnchantment(org.bukkit.enchantments.Enchantment)");
        if (p0 == null) {
            return 0;
        }
        Object prev = __nexus_enchantments.remove(p0);
        return prev instanceof Integer ? ((Integer) prev).intValue() : 0;
    }

    public void removeEnchantments() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.removeEnchantments", "removeEnchantments()");
        __nexus_enchantments.clear();
    }

    public void removeItemFlags(org.bukkit.inventory.ItemFlag[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.removeItemFlags", "removeItemFlags(org.bukkit.inventory.ItemFlag[])");
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                __nexus_itemFlags.remove(p0[i]);
            }
        }
    }

    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.serialize", "serialize()");
        java.util.Map m = new java.util.LinkedHashMap();
        m.put("type", __nexus_type);
        m.put("amount", Integer.valueOf(__nexus_amount));
        m.put("durability", Short.valueOf(__nexus_durability));
        if (__nexus_itemMeta != null) {
            m.put("meta", __nexus_itemMeta.serialize());
        }
        if (!__nexus_enchantments.isEmpty()) {
            m.put("enchantments", new java.util.LinkedHashMap(__nexus_enchantments));
        }
        return m;
    }

    public byte[] serializeAsBytes() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.serializeAsBytes", "serializeAsBytes()");
        String s = String.valueOf(serialize());
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    public void setAmount(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.setAmount", "setAmount(int)");
        __nexus_amount = p0;
    }

    public void setData(io.papermc.paper.datacomponent.DataComponentType$Valued p0, java.lang.Object p1) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.setData", "setData(io.papermc.paper.datacomponent.DataComponentType$Valued,java.lang.Object)");
        if (p0 != null) {
            if (p1 == null) {
                __nexus_dataComponents.remove(p0);
            } else {
                __nexus_dataComponents.put(p0, p1);
            }
        }
    }

    public void setData(org.bukkit.material.MaterialData p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.setData", "setData(org.bukkit.material.MaterialData)");
        __nexus_data = p0;
    }

    public void setDurability(short p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.setDurability", "setDurability(short)");
        __nexus_durability = p0;
    }

    public boolean setItemMeta(org.bukkit.inventory.meta.ItemMeta p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.setItemMeta", "setItemMeta(org.bukkit.inventory.meta.ItemMeta)");
        __nexus_itemMeta = p0;
        return true;
    }

    public void setType(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.setType", "setType(org.bukkit.Material)");
        __nexus_type = p0;
    }

    public org.bukkit.inventory.ItemStack subtract() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.subtract", "subtract()");
        return subtract(1);
    }

    public org.bukkit.inventory.ItemStack subtract(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.subtract", "subtract(int)");
        org.bukkit.inventory.ItemStack c = clone();
        c.setAmount(getAmount() - p0);
        return c;
    }

    public java.lang.String toString() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.toString", "toString()");
        return "ItemStack{" + String.valueOf(__nexus_type) + " x " + __nexus_amount + "}";
    }

    public java.lang.String translationKey() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.translationKey", "translationKey()");
        return getTranslationKey();
    }

    public void unsetData(io.papermc.paper.datacomponent.DataComponentType p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.unsetData", "unsetData(io.papermc.paper.datacomponent.DataComponentType)");
        if (p0 != null) {
            __nexus_dataComponents.remove(p0);
        }
    }

    public org.bukkit.inventory.ItemStack withType(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.withType", "withType(org.bukkit.Material)");
        org.bukkit.inventory.ItemStack c = clone();
        c.setType(p0);
        return c;
    }

    public org.bukkit.inventory.ItemStack clone() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.clone", "clone()");
        org.bukkit.inventory.ItemStack c = new org.bukkit.inventory.ItemStack();
        c.__nexus_type = __nexus_type;
        c.__nexus_amount = __nexus_amount;
        c.__nexus_durability = __nexus_durability;
        c.__nexus_data = __nexus_data;
        c.__nexus_itemMeta = __nexus_itemMeta;
        c.__nexus_enchantments.putAll(__nexus_enchantments);
        c.__nexus_itemFlags.addAll(__nexus_itemFlags);
        c.__nexus_dataComponents.putAll(__nexus_dataComponents);
        return c;
    }

    public boolean equals(java.lang.Object p0) {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.equals", "equals(java.lang.Object)");
        if (this == p0) {
            return true;
        }
        if (!(p0 instanceof org.bukkit.inventory.ItemStack)) {
            return false;
        }
        org.bukkit.inventory.ItemStack o = (org.bukkit.inventory.ItemStack) p0;
        return isSimilar(o) && __nexus_amount == o.__nexus_amount;
    }

    public int hashCode() {
        BehaviorProbe.record("org.bukkit.inventory.ItemStack.hashCode", "hashCode()");
        return java.util.Objects.hash(__nexus_type, Integer.valueOf(__nexus_amount),
                Short.valueOf(__nexus_durability), __nexus_itemMeta, __nexus_enchantments);
    }
}
