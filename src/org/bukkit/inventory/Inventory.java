// T3-E 行为化深化：接口无实例字段位——嵌套状态舱按实例挂弱引用注册表，
// getItem/setItem/addItem/removeItem/getContents 等真实槽位键值读写。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory;

import nexus.runtime.BehaviorProbe;

public interface Inventory {

    final class __NexusSlots {
        private static final java.util.Map REG =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap());

        private static java.util.Map slots(Inventory inv) {
            java.util.Map m = (java.util.Map) REG.get(inv);
            if (m == null) {
                m = new java.util.TreeMap();
                REG.put(inv, m);
            }
            return m;
        }
    }

    default java.util.HashMap addItem(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.addItem", "addItem(org.bukkit.inventory.ItemStack[])");
        java.util.HashMap leftover = new java.util.HashMap();
        if (p0 == null) {
            return leftover;
        }
        java.util.Map slots = __NexusSlots.slots(this);
        for (int i = 0; i < p0.length; i++) {
            org.bukkit.inventory.ItemStack add = p0[i];
            if (add == null || add.getType() == null) {
                continue;
            }
            int remaining = add.getAmount();
            java.util.Iterator it = slots.entrySet().iterator();
            while (remaining > 0 && it.hasNext()) {
                java.util.Map.Entry e = (java.util.Map.Entry) it.next();
                org.bukkit.inventory.ItemStack cur = (org.bukkit.inventory.ItemStack) e.getValue();
                if (cur != null && cur.isSimilar(add) && cur.getAmount() < 64) {
                    int take = Math.min(64 - cur.getAmount(), remaining);
                    cur.setAmount(cur.getAmount() + take);
                    remaining -= take;
                }
            }
            int probe = 0;
            while (remaining > 0) {
                while (slots.containsKey(Integer.valueOf(probe))) {
                    probe++;
                }
                int put = Math.min(64, remaining);
                org.bukkit.inventory.ItemStack placed = add.clone();
                placed.setAmount(put);
                slots.put(Integer.valueOf(probe), placed);
                remaining -= put;
            }
            if (remaining > 0) {
                org.bukkit.inventory.ItemStack rest = add.clone();
                rest.setAmount(remaining);
                leftover.put(Integer.valueOf(i), rest);
            }
        }
        return leftover;
    }

    default void clear() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.clear", "clear()");
        __NexusSlots.slots(this).clear();
    }

    default boolean contains(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.contains", "contains(org.bukkit.Material)");
        for (java.util.Iterator it = __NexusSlots.slots(this).values().iterator(); it.hasNext(); ) {
            org.bukkit.inventory.ItemStack s = (org.bukkit.inventory.ItemStack) it.next();
            if (s != null && s.getType() == p0) {
                return true;
            }
        }
        return false;
    }

    default int first(org.bukkit.Material p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.first", "first(org.bukkit.Material)");
        int best = -1;
        for (java.util.Iterator it = __NexusSlots.slots(this).entrySet().iterator(); it.hasNext(); ) {
            java.util.Map.Entry e = (java.util.Map.Entry) it.next();
            org.bukkit.inventory.ItemStack s = (org.bukkit.inventory.ItemStack) e.getValue();
            if (s != null && s.getType() == p0) {
                int idx = ((Integer) e.getKey()).intValue();
                if (best < 0 || idx < best) {
                    best = idx;
                }
            }
        }
        return best;
    }

    default int firstEmpty() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.firstEmpty", "firstEmpty()");
        int probe = 0;
        java.util.Map slots = __NexusSlots.slots(this);
        while (slots.containsKey(Integer.valueOf(probe))) {
            probe++;
        }
        return probe;
    }

    default void forEach(java.util.function.Consumer p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.forEach", "forEach(java.util.function.Consumer)");
        if (p0 != null) {
            for (java.util.Iterator it = __NexusSlots.slots(this).values().iterator(); it.hasNext(); ) {
                p0.accept(it.next());
            }
        }
    }

    default org.bukkit.inventory.ItemStack[] getContents() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getContents", "getContents()");
        java.util.Map slots = __NexusSlots.slots(this);
        org.bukkit.inventory.ItemStack[] out = new org.bukkit.inventory.ItemStack[getSize()];
        for (java.util.Iterator it = slots.entrySet().iterator(); it.hasNext(); ) {
            java.util.Map.Entry e = (java.util.Map.Entry) it.next();
            int idx = ((Integer) e.getKey()).intValue();
            if (idx < out.length) {
                out[idx] = (org.bukkit.inventory.ItemStack) e.getValue();
            }
        }
        return out;
    }

    default org.bukkit.inventory.InventoryHolder getHolder() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getHolder", "getHolder()");
        return BehaviorProbe.typedDefault(org.bukkit.inventory.InventoryHolder.class);
    }

    default org.bukkit.inventory.InventoryHolder getHolder(boolean p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getHolder", "getHolder(boolean)");
        return BehaviorProbe.typedDefault(org.bukkit.inventory.InventoryHolder.class);
    }

    default org.bukkit.inventory.ItemStack getItem(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getItem", "getItem(int)");
        return (org.bukkit.inventory.ItemStack) __NexusSlots.slots(this).get(Integer.valueOf(p0));
    }

    default int getMaxStackSize() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getMaxStackSize", "getMaxStackSize()");
        return 64;
    }

    default int getSize() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getSize", "getSize()");
        java.util.Map slots = __NexusSlots.slots(this);
        if (slots.isEmpty()) {
            return 0;
        }
        int max = 0;
        for (java.util.Iterator it = slots.keySet().iterator(); it.hasNext(); ) {
            int idx = ((Integer) it.next()).intValue();
            if (idx > max) {
                max = idx;
            }
        }
        return max + 1;
    }

    default org.bukkit.inventory.ItemStack[] getStorageContents() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getStorageContents", "getStorageContents()");
        return getContents();
    }

    default org.bukkit.event.inventory.InventoryType getType() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.getType", "getType()");
        return BehaviorProbe.typedDefault(org.bukkit.event.inventory.InventoryType.class);
    }

    default boolean isEmpty() {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.isEmpty", "isEmpty()");
        return __NexusSlots.slots(this).isEmpty();
    }

    default java.util.HashMap removeItem(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.removeItem", "removeItem(org.bukkit.inventory.ItemStack[])");
        java.util.HashMap leftover = new java.util.HashMap();
        if (p0 == null) {
            return leftover;
        }
        java.util.Map slots = __NexusSlots.slots(this);
        for (int i = 0; i < p0.length; i++) {
            org.bukkit.inventory.ItemStack rem = p0[i];
            if (rem == null) {
                continue;
            }
            int remaining = rem.getAmount();
            for (java.util.Iterator it = slots.entrySet().iterator(); it.hasNext() && remaining > 0; ) {
                java.util.Map.Entry e = (java.util.Map.Entry) it.next();
                org.bukkit.inventory.ItemStack cur = (org.bukkit.inventory.ItemStack) e.getValue();
                if (cur != null && cur.isSimilar(rem)) {
                    int take = Math.min(cur.getAmount(), remaining);
                    cur.setAmount(cur.getAmount() - take);
                    remaining -= take;
                    if (cur.getAmount() <= 0) {
                        it.remove();
                    }
                }
            }
            if (remaining > 0) {
                org.bukkit.inventory.ItemStack rest = rem.clone();
                rest.setAmount(remaining);
                leftover.put(Integer.valueOf(i), rest);
            }
        }
        return leftover;
    }

    default void setContents(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.setContents", "setContents(org.bukkit.inventory.ItemStack[])");
        java.util.Map slots = __NexusSlots.slots(this);
        slots.clear();
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                if (p0[i] != null) {
                    slots.put(Integer.valueOf(i), p0[i]);
                }
            }
        }
    }

    default void setItem(int p0, org.bukkit.inventory.ItemStack p1) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.setItem", "setItem(int,org.bukkit.inventory.ItemStack)");
        java.util.Map slots = __NexusSlots.slots(this);
        if (p1 == null) {
            slots.remove(Integer.valueOf(p0));
        } else {
            slots.put(Integer.valueOf(p0), p1);
        }
    }

    default void setStorageContents(org.bukkit.inventory.ItemStack[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.Inventory.setStorageContents", "setStorageContents(org.bukkit.inventory.ItemStack[])");
        setContents(p0);
    }
}
