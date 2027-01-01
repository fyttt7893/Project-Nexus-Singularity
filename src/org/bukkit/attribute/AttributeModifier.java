// R2-7 行为化（原生成面 4 构造器全空壳 + getter 全 null/0 假返回）：
//  - 真实字段承载（name/NamespacedKey/UUID/amount/operation/slot/group）；
//  - getAmount/getOperation/getSlot/getName/getKey/serialize 真实返回；
//  - equals/hashCode 值语义（ItemMeta.removeAttributeModifier 按 (Attribute, AttributeModifier)
//    匹配移除的先决条件）；
//  - deserialize(Map) 真实重建（key/uuid+name 双形态）；
//  - getUniqueId()/getSlotGroup() 补全（真实 Bukkit 面）。
// 签名（4 真实构造器 + deserialize）保持 v9.1 生成面不变。
package org.bukkit.attribute;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import nexus.runtime.BehaviorProbe;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;

public class AttributeModifier {

    private final UUID uuid;
    private final String name;
    private final NamespacedKey key;
    private final double amount;
    private final AttributeModifier$Operation operation;
    private final EquipmentSlot slot;
    private final EquipmentSlotGroup group;

    public AttributeModifier(java.lang.String name, double amount, AttributeModifier$Operation operation) {
        this(UUID.randomUUID(), name, null, amount, operation, null, null);
    }

    public AttributeModifier(java.util.UUID uuid, java.lang.String name, double amount,
            AttributeModifier$Operation operation, EquipmentSlot slot) {
        this(uuid, name, null, amount, operation, slot, null);
    }

    public AttributeModifier(org.bukkit.NamespacedKey key, double amount,
            AttributeModifier$Operation operation, EquipmentSlotGroup group) {
        this(UUID.nameUUIDFromBytes(key.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                key.toString(), key, amount, operation, null, group);
        // key 形态：现代标识（1.20.5+ 面）；uuid 由 key 派生（getUniqueId 稳定唯一）
    }

    private AttributeModifier(UUID uuid, String name, NamespacedKey key, double amount,
            AttributeModifier$Operation operation, EquipmentSlot slot, EquipmentSlotGroup group) {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.<init>",
                "<init>(" + (name == null ? "key-form" : name) + ", " + amount + ")");
        this.uuid = uuid;
        this.name = name;
        this.key = key;
        this.amount = amount;
        this.operation = operation;
        this.slot = slot;
        this.group = group;
    }

    public AttributeModifier() {
        this(UUID.randomUUID(), null, null, 0.0d, AttributeModifier$Operation.ADD_NUMBER, null, null);
    }

    public static org.bukkit.attribute.AttributeModifier deserialize(java.util.Map args) {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.deserialize",
                "deserialize(java.util.Map)");
        if (args == null) {
            throw new IllegalArgumentException("deserialize: args cannot be null");
        }
        try {
            String keyString = String.valueOf(args.get("key"));
            AttributeModifier$Operation op = AttributeModifier$Operation
                    .valueOf(String.valueOf(args.get("operation")));
            double amount = Double.parseDouble(String.valueOf(args.get("amount")));
            Object groupRaw = args.get("group");
            if (groupRaw != null) {
                EquipmentSlotGroup group = EquipmentSlotGroup.getByName(String.valueOf(groupRaw));
                if (group == null) {
                    throw new IllegalArgumentException(
                            "deserialize: unknown group " + groupRaw);
                }
                return new AttributeModifier(NamespacedKey.fromString(keyString), amount, op, group);
            }
            Object slotRaw = args.get("slot");
            EquipmentSlot slot = slotRaw == null ? null : EquipmentSlot.valueOf(String.valueOf(slotRaw));
            String name = String.valueOf(args.get("name"));
            Object uuidRaw = args.get("uuid");
            UUID uuid = uuidRaw == null ? UUID.randomUUID() : UUID.fromString(String.valueOf(uuidRaw));
            return new AttributeModifier(uuid, name, null, amount, op, slot, null);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new IllegalArgumentException("deserialize: invalid modifier map (" + args + "): " + invalid);
        }
    }

    public double getAmount() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.getAmount", "getAmount()");
        return amount;
    }

    /** 现代标识（key 形态构造时非 null；legacy name 形态为 null）。 */
    public org.bukkit.NamespacedKey getKey() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.getKey", "getKey()");
        return key;
    }

    /** 名称：key 形态 → "ns:key"；legacy 形态 → 构造名。 */
    public java.lang.String getName() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.getName", "getName()");
        return key != null ? key.toString() : name;
    }

    public org.bukkit.attribute.AttributeModifier$Operation getOperation() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.getOperation", "getOperation()");
        return operation;
    }

    /** 固定槽位（null = 任意槽位；group 形态按组推导单槽或 null）。 */
    public org.bukkit.inventory.EquipmentSlot getSlot() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.getSlot", "getSlot()");
        if (slot != null) {
            return slot;
        }
        if (group != null) {
            EquipmentSlot only = null;
            for (EquipmentSlot s : EquipmentSlot.values()) {
                if (group.test(s)) {
                    if (only != null) {
                        return null; // 跨多槽位组：无单一槽位
                    }
                    only = s;
                }
            }
            return only;
        }
        return null;
    }

    /** 槽位组（group 形态构造时非 null；slot/legacy 形态为 null）。 */
    public org.bukkit.inventory.EquipmentSlotGroup getSlotGroup() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.getSlotGroup", "getSlotGroup()");
        return group;
    }

    /** 唯一 ID（legacy/派生；真实 Bukkit 1.9+ 面）。 */
    public java.util.UUID getUniqueId() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.getUniqueId", "getUniqueId()");
        return uuid;
    }

    /** ConfigurationSerialization 形态：key 形态 {"key","amount","operation"}；legacy 附 uuid/name/slot。 */
    public java.util.Map serialize() {
        BehaviorProbe.record("org.bukkit.attribute.AttributeModifier.serialize", "serialize()");
        java.util.Map out = new java.util.LinkedHashMap();
        if (key != null) {
            out.put("key", key.toString());
        } else {
            out.put("uuid", uuid == null ? null : uuid.toString());
            out.put("name", name);
        }
        out.put("amount", amount);
        out.put("operation", operation == null ? null : operation.name());
        if (slot != null) {
            out.put("slot", slot.name());
        }
        if (group != null) {
            out.put("group", group.toString());
        }
        return out;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof AttributeModifier)) {
            return false;
        }
        AttributeModifier other = (AttributeModifier) obj;
        return Objects.equals(key, other.key)
                && amount == other.amount
                && operation == other.operation
                && Objects.equals(slot, other.slot)
                && Objects.equals(group, other.group);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, amount, operation, slot, group);
    }

    @Override
    public String toString() {
        return "AttributeModifier{" + getName() + ", amount=" + amount
                + ", operation=" + operation + ", slot=" + (slot == null ? "any" : slot) + "}";
    }
}
