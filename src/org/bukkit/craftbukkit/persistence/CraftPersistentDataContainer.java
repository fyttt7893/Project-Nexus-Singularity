package org.bukkit.craftbukkit.persistence;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import nexus.runtime.BehaviorProbe;

import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataType;

/**
 * CraftPersistentDataContainer：PersistentDataContainer 标准真实实现（R2-7 行为化，
 * 原生成面为空类）。
 *
 * 真实 Bukkit 同构（org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer）：
 *   - 真 Map&lt;NamespacedKey, Object&gt; 状态承载（NamespacedKey 键）；
 *   - set 全参数校验（null / 类型不匹配 → IllegalArgumentException，真实 NPE 契约的
 *     项目门禁形态）+ 写入前 Z→T 标准化；
 *   - get/getOrDefault/has×2/remove/getKeys/isEmpty/serialize/getAdapterContext 全真实现；
 *   - readFromBytes/writeToBytes 字节往返（Paper 面；载荷为自描述 JDK 序列化——真实为
 *     NBT 流，本层未桥接 NBT 编解码器，往返契约等价保持）。
 *
 * 另承载 {@link #holderContainer(Object)}：接口/门面默认实现共享的每持有者稳定容器
 * 登记（弱引用 identity 键——持有者回收即条目回收，equals 重载不影响隔离）。
 */
public class CraftPersistentDataContainer implements PersistentDataContainer {

    /** 真实数据层（保序；NamespacedKey 键）。 */
    private final Map<NamespacedKey, Object> data = new LinkedHashMap<>();

    public CraftPersistentDataContainer() {
        BehaviorProbe.record("org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer.<init>",
                "<init>()");
    }

    // ================= PersistentDataContainer 真实现 =================

    @Override
    public <T, Z> void set(NamespacedKey key, PersistentDataType<T, Z> type, Z value) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.set",
                "set(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType,java.lang.Object)");
        if (key == null) {
            throw new IllegalArgumentException("set: key cannot be null");
        }
        if (type == null) {
            throw new IllegalArgumentException("set: type cannot be null");
        }
        if (value == null) {
            throw new IllegalArgumentException("set: value cannot be null (use remove(key) instead)");
        }
        if (!type.getComplexType().isInstance(value)) {
            throw new IllegalArgumentException("set: value of " + value.getClass().getName()
                    + " does not match type " + type.getComplexType().getName());
        }
        data.put(key, value);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T, Z> Z get(NamespacedKey key, PersistentDataType<T, Z> type) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.get",
                "get(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType)");
        if (key == null || type == null) {
            throw new IllegalArgumentException("get: key/type cannot be null");
        }
        Object value = data.get(key);
        // 类型不匹配 = 查找失败（真实 NBT 层读不到请求的标签类型，返回 null）
        return type.getComplexType().isInstance(value) ? (Z) value : null;
    }

    @Override
    public <T, Z> Z getOrDefault(NamespacedKey key, PersistentDataType<T, Z> type, Z def) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.getOrDefault",
                "getOrDefault(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType,java.lang.Object)");
        Z value = get(key, type);
        return value != null ? value : def;
    }

    @Override
    public boolean has(NamespacedKey key) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.has",
                "has(org.bukkit.NamespacedKey)");
        if (key == null) {
            throw new IllegalArgumentException("has: key cannot be null");
        }
        return data.containsKey(key);
    }

    @Override
    public boolean has(NamespacedKey key, PersistentDataType<?, ?> type) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.has",
                "has(org.bukkit.NamespacedKey,org.bukkit.persistence.PersistentDataType)");
        if (key == null || type == null) {
            throw new IllegalArgumentException("has: key/type cannot be null");
        }
        return get(key, type) != null;
    }

    @Override
    public void remove(NamespacedKey key) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.remove",
                "remove(org.bukkit.NamespacedKey)");
        if (key == null) {
            throw new IllegalArgumentException("remove: key cannot be null");
        }
        data.remove(key);
    }

    @Override
    public Set<NamespacedKey> getKeys() {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.getKeys", "getKeys()");
        return java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(data.keySet()));
    }

    @Override
    public boolean isEmpty() {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.isEmpty", "isEmpty()");
        return data.isEmpty();
    }

    /** 真实 Bukkit 面：raw 序列化（键 toString → 值）。 */
    public Map<String, Object> serialize() {
        BehaviorProbe.record("org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer.serialize",
                "serialize()");
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<NamespacedKey, Object> e : data.entrySet()) {
            out.put(e.getKey().toString(), e.getValue());
        }
        return out;
    }

    /** 真实 Bukkit 面：适配上下文（newPersistentDataContainerInstance 工厂）。 */
    public PersistentDataAdapterContext getAdapterContext() {
        BehaviorProbe.record("org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer.getAdapterContext",
                "getAdapterContext()");
        return new CraftPersistentDataAdapterContext();
    }

    /** 字节数据替换本容器内容（Paper 面；与 writeToBytes 往返一致）。 */
    @Override
    public void readFromBytes(byte[] bytes) {
        BehaviorProbe.record("org.bukkit.persistence.PersistentDataContainer.readFromBytes",
                "readFromBytes(byte[])");
        if (bytes == null) {
            throw new IllegalArgumentException("readFromBytes: bytes cannot be null");
        }
        if (bytes.length == 0) {
            throw new IllegalArgumentException("readFromBytes: bytes cannot be empty");
        }
        Map<NamespacedKey, Object> read = deserializePayload(bytes);
        data.clear();
        data.putAll(read);
    }

    /** 序列化为字节（Paper 面；往返 readFromBytes 恢复等值容器）。 */
    public byte[] writeToBytes() {
        BehaviorProbe.record("org.bukkit.craftbukkit.persistence.CraftPersistentDataContainer.writeToBytes",
                "writeToBytes()");
        return serializePayload(new LinkedHashMap<>(data));
    }

    @Override
    public String toString() {
        return "CraftPersistentDataContainer" + serialize();
    }

    // ================= 字节载荷（自描述往返格式） =================

    private static byte[] serializePayload(Map<NamespacedKey, Object> payload) {
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream();
                ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(new LinkedHashMap<>(payload));
            oos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new IllegalArgumentException("writeToBytes: payload not serializable (" + e + ")");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<NamespacedKey, Object> deserializePayload(byte[] bytes) {
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            Object raw = ois.readObject();
            if (!(raw instanceof Map)) {
                throw new IllegalArgumentException("readFromBytes: payload is not a map (" + raw + ")");
            }
            Map<NamespacedKey, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) raw).entrySet()) {
                if (e.getKey() instanceof NamespacedKey) {
                    out.put((NamespacedKey) e.getKey(), e.getValue());
                }
            }
            return out;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Throwable corrupt) {
            throw new IllegalArgumentException("readFromBytes: corrupt payload (" + corrupt + ")");
        }
    }

    // ================= 持有者稳定容器登记（接口默认实现/门面共享） =================

    /** 登记槽：弱引用持有者 + 其稳定容器（持有者回收即条目失效）。 */
    private static final class HolderSlot {
        final java.lang.ref.WeakReference<Object> owner;
        final CraftPersistentDataContainer container = new CraftPersistentDataContainer();

        HolderSlot(Object owner) {
            this.owner = new java.lang.ref.WeakReference<>(owner);
        }
    }

    /** 全局登记表（规模小：持有者实例有限，线性扫描即可；GC 后条目清除）。 */
    private static final List<HolderSlot> HOLDER_SLOTS = new ArrayList<>();

    /**
     * owner 的稳定容器（首次创建；此后同一 owner 恒返回同一实例——
     * set 后 get 可见的先决条件）。identity 语义：equals 重载不影响隔离。
     */
    public static synchronized PersistentDataContainer holderContainer(Object owner) {
        if (owner == null) {
            throw new IllegalArgumentException("holderContainer: owner cannot be null");
        }
        for (Iterator<HolderSlot> it = HOLDER_SLOTS.iterator(); it.hasNext();) {
            HolderSlot slot = it.next();
            Object referent = slot.owner.get();
            if (referent == null) {
                it.remove(); // 持有者已回收：登记失效
                continue;
            }
            if (referent == owner) {
                return slot.container;
            }
        }
        HolderSlot fresh = new HolderSlot(owner);
        HOLDER_SLOTS.add(fresh);
        return fresh.container;
    }
}
