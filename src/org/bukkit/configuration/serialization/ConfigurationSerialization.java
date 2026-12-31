package org.bukkit.configuration.serialization;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import nexus.runtime.BehaviorProbe;

/**
 * ConfigurationSerialization：类型注册表 + 反序列化（真实 Bukkit：全 static）。
 *
 * 修复 K5/K6：CoreProtect BlockMetaCodec/EntityDataCodec 经 invokestatic 调
 * deserializeObject(Map,Class)/getAlias(Class)/getClassByAlias(String)（此前为
 * 实例方法 → ICCE/NSME）；multiverse MultiverseCore 经 invokestatic 调
 * registerClass(Class) ×3（此前缺失 → NSME）。
 *
 * 反序列化尽力构造链（真实 Bukkit 语义）：构造器 (Map) → 静态 valueOf(Map) →
 * 静态 deserialize(Map)；@DelegateDeserialization 委托目标类；全部失败 → null + 留痕
 * （真实 Bukkit 抛 IllegalArgumentException；行为级 ABSENT 语义，不抛）。
 */
public class ConfigurationSerialization {

    /** 别名 → 已注册类（真实 Bukkit aliases 注册表；并发安全）。 */
    private static final Map<String, Class<? extends ConfigurationSerializable>> ALIASES =
            new ConcurrentHashMap<>();

    public static void registerClass(Class<? extends ConfigurationSerializable> clazz) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#registerClass",
                "registerClass(" + (clazz == null ? "null" : clazz.getName()) + ")");
        if (clazz == null) {
            return;
        }
        registerClass(clazz, getAlias(clazz));
    }

    public static void registerClass(Class<? extends ConfigurationSerializable> clazz, String alias) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#registerClass",
                "registerClass(" + (clazz == null ? "null" : clazz.getName()) + ", " + alias + ")");
        if (clazz == null || alias == null) {
            return;
        }
        ALIASES.put(alias, clazz);
    }

    public static void unregisterClass(Class<? extends ConfigurationSerializable> clazz) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#unregisterClass",
                "unregisterClass(" + (clazz == null ? "null" : clazz.getName()) + ")");
        if (clazz == null) {
            return;
        }
        while (ALIASES.values().remove(clazz)) {
            // 移除该类全部别名
        }
    }

    public static void unregisterClass(String alias) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#unregisterClass",
                "unregisterClass(" + alias + ")");
        if (alias != null) {
            ALIASES.remove(alias);
        }
    }

    /** 别名解析：注册表 → Class.forName（含上下文类加载器兜底；真实 Bukkit 现代版同）。 */
    public static Class<? extends ConfigurationSerializable> getClassByAlias(String alias) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#getClassByAlias",
                "getClassByAlias(" + alias + ")");
        if (alias == null) {
            return null;
        }
        Class<? extends ConfigurationSerializable> hit = ALIASES.get(alias);
        if (hit != null) {
            return hit;
        }
        return forNameLenient(alias);
    }

    /** 类名/别名解析兜底（宿主插件类经其类加载器注册；找不到返回 null + 留痕）。 */
    @SuppressWarnings("unchecked")
    private static Class<? extends ConfigurationSerializable> forNameLenient(String name) {
        for (ClassLoader cl : new ClassLoader[] {
                Thread.currentThread().getContextClassLoader(),
                ConfigurationSerialization.class.getClassLoader(),
                ClassLoader.getSystemClassLoader()}) {
            if (cl == null) {
                continue;
            }
            try {
                Class<?> c = Class.forName(name, false, cl);
                if (ConfigurationSerializable.class.isAssignableFrom(c)) {
                    return (Class<? extends ConfigurationSerializable>) c;
                }
            } catch (Throwable ignored) {
                // 尝试下一个加载器
            }
        }
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization.getClassByAlias",
                "absent: no class for '" + name + "'");
        return null;
    }

    /** 类 → 别名：@SerializableAs 值 → @DelegateDeserialization 委托类别名 → 全限定名（真实语义）。 */
    public static String getAlias(Class<? extends ConfigurationSerializable> clazz) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#getAlias",
                "getAlias(" + (clazz == null ? "null" : clazz.getName()) + ")");
        if (clazz == null) {
            return null;
        }
        DelegateDeserialization delegate = clazz.getAnnotation(DelegateDeserialization.class);
        if (delegate != null && delegate.value() != clazz) {
            return getAlias(delegate.value());
        }
        SerializableAs serializableAs = clazz.getAnnotation(SerializableAs.class);
        if (serializableAs != null) {
            return serializableAs.value();
        }
        return clazz.getName();
    }

    // ================= 反序列化 =================

    /** 形态提示键（真实 Bukkit："==" 指示条目类型）。 */
    public static final String SERIALIZED_TYPE_KEY = "==";

    /** 单参反序列化：map 内 "==" 别名定位类后委托双参形态（真实 Bukkit 遗留 API）。 */
    public static ConfigurationSerializable deserializeObject(Map<?, ?> args) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#deserializeObject",
                "deserializeObject(map[" + (args == null ? 0 : args.size()) + "])");
        if (args == null) {
            return null;
        }
        Object type = args.containsKey(SERIALIZED_TYPE_KEY) ? args.get(SERIALIZED_TYPE_KEY) : null;
        if (type == null) {
            BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#deserializeObject",
                    "absent: no '" + SERIALIZED_TYPE_KEY + "' hint");
            return null;
        }
        Class<? extends ConfigurationSerializable> clazz = getClassByAlias(String.valueOf(type));
        return clazz == null ? null : deserializeObject(args, clazz);
    }

    /** 双参反序列化（CoreProtect 调用面）：委托注解 → (Map) 构造器 → valueOf(Map) → deserialize(Map)。 */
    public static ConfigurationSerializable deserializeObject(Map<?, ?> args,
            Class<? extends ConfigurationSerializable> clazz) {
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#deserializeObject",
                "deserializeObject(map[" + (args == null ? 0 : args.size()) + "], "
                        + (clazz == null ? "null" : clazz.getName()) + ")");
        if (args == null || clazz == null) {
            return null;
        }
        Class<? extends ConfigurationSerializable> target = clazz;
        DelegateDeserialization delegate = clazz.getAnnotation(DelegateDeserialization.class);
        if (delegate != null && delegate.value() != null && delegate.value() != clazz) {
            target = delegate.value(); // 真实语义：委托目标类执行反序列化
        }
        ConfigurationSerializable viaCtor = viaConstructor(target, args);
        if (viaCtor != null) {
            return viaCtor;
        }
        ConfigurationSerializable viaFactory = viaFactory(target, "valueOf", args);
        if (viaFactory != null) {
            return viaFactory;
        }
        viaFactory = viaFactory(target, "deserialize", args);
        if (viaFactory != null) {
            return viaFactory;
        }
        BehaviorProbe.record("org.bukkit.configuration.serialization.ConfigurationSerialization#deserializeObject",
                "absent: no (Map) ctor / valueOf / deserialize on " + target.getName());
        return null;
    }

    private static ConfigurationSerializable viaConstructor(Class<?> clazz, Map<?, ?> args) {
        try {
            Constructor<?> ctor = clazz.getDeclaredConstructor(Map.class);
            ctor.setAccessible(true);
            return (ConfigurationSerializable) ctor.newInstance(args);
        } catch (Throwable t) {
            return null;
        }
    }

    private static ConfigurationSerializable viaFactory(Class<?> clazz, String name, Map<?, ?> args) {
        try {
            for (Method m : clazz.getMethods()) {
                if (!m.getName().equals(name) || !Modifier.isStatic(m.getModifiers())) {
                    continue;
                }
                Class<?>[] params = m.getParameterTypes();
                if (params.length == 1 && Map.class.isAssignableFrom(params[0])
                        && ConfigurationSerializable.class.isAssignableFrom(m.getReturnType())) {
                    m.setAccessible(true);
                    return (ConfigurationSerializable) m.invoke(null, args);
                }
            }
        } catch (Throwable ignored) {
            // 尽力构造失败 → null（ABSENT）
        }
        return null;
    }
}
