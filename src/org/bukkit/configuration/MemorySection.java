package org.bukkit.configuration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import nexus.runtime.BehaviorProbe;

import org.bukkit.inventory.ItemStack;

/**
 * MemorySection：配置节真实实现（嵌套节引擎）。
 *
 * 数据模型（真实 Bukkit 语义）：
 *   - 本层 map 的键不含 '.'：set("a.b.c", v) 沿路径逐级创建子 MemorySection（LinkedHashMap 保序）；
 *   - get 沿点分路径导航（子 MemorySection 或 YAML 解析产出的原始 Map 均可下钻）；
 *   - 读取未命中时回退根配置的 defaults 层（全路径查询）；
 *   - createSection/getConfigurationSection 返回"活"子节（与父/root 共享一棵树，getRoot 一致）；
 *   - getKeys/getValues 递归收集（deep=true 输出 "a.b.c" 全路径）。
 *
 * 签名来源：语料字节码引用面（T3-B，2026-12-31）——SkinsRestorer StoredData 的
 * LambdaMetafactory bootstrap 直接绑定 REF_invokeVirtual
 * MemorySection.set:(Ljava/lang/String;Ljava/lang/Object;)V（void，K1/K2 证据）；
 * FAWE 影子拷贝（com.fastasyncworldedit.core.configuration.MemorySection）给出全方法集参照。
 * 行内留痕遵循行为级模式：BehaviorProbe.record + 真实集合操作。
 */
public class MemorySection implements ConfigurationSection {

    /** 本层子键 → 值（标量 / List / MemorySection / 原始 Map）。键不含路径分隔符。 */
    protected final Map<String, Object> map = new LinkedHashMap<>();

    /** 根节（root == this 表示本节即根）。 */
    protected final MemorySection root;

    /** 父节（根节为 null）。 */
    protected final MemorySection parent;

    /** 本节相对根的路径（根节为 ""，子节为父路径 + 分隔符 + 键名）。 */
    protected final String path;

    /** 路径分隔符（整棵树一致；根节持有，默认 '.'，真实 Bukkit 存于 options）。 */
    protected final char pathSeparator;

    /** 根节构造（protected，真实 Bukkit 可见性；YamlConfiguration/MemoryConfiguration 经它成为根）。 */
    protected MemorySection() {
        this.root = this;
        this.parent = null;
        this.path = "";
        this.pathSeparator = '.';
        BehaviorProbe.record("org.bukkit.configuration.MemorySection.<init>", "<init>() root");
    }

    /** 子节构造（由 createSection/原始 Map 转节创建，父子/root 关联一致）。 */
    protected MemorySection(MemorySection parent, String path, char pathSeparator) {
        this.root = parent.root;
        this.parent = parent;
        this.path = path;
        this.pathSeparator = pathSeparator;
        BehaviorProbe.record("org.bukkit.configuration.MemorySection.<init>",
                "<init>(" + path + ") child of " + parent.getCurrentPath());
    }

    // ================= 路径工具 =================

    /** 首段（分隔符之前；无分隔符即整串）。 */
    private String first(String p) {
        int i = p.indexOf(pathSeparator);
        return i < 0 ? p : p.substring(0, i);
    }

    /** 余段（分隔符之后；无分隔符返回 null）。 */
    private String rest(String p) {
        int i = p.indexOf(pathSeparator);
        return i < 0 ? null : p.substring(i + 1);
    }

    /** 末段（最后一段键名）。 */
    private String last(String p) {
        int i = p.lastIndexOf(pathSeparator);
        return i < 0 ? p : p.substring(i + 1);
    }

    /** 本节内键 key 的全路径（root.defaults 回退查询用）。 */
    private String fullPath(String key) {
        return path.isEmpty() ? key : path + pathSeparator + key;
    }

    /** MemorySection 或原始 Map 均视为节（可下钻）。 */
    private static boolean isSection(Object v) {
        return v instanceof MemorySection || v instanceof Map;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object v) {
        return (Map<String, Object>) v;
    }

    /** 节内取键值（MemorySection → map.get；原始 Map → get）。 */
    private static Object childValue(Object section, String key) {
        return section instanceof MemorySection
                ? ((MemorySection) section).map.get(key)
                : asMap(section).get(key);
    }

    // ================= 导航 =================

    /** 仅在本层子树内导航（不查 defaults；isSet/原始定位用）。路径为空返回本节。 */
    private Object navigateOwn(String p) {
        if (p == null || p.isEmpty()) {
            return this;
        }
        Object cur = map.get(first(p));
        String rest = rest(p);
        while (cur != null && rest != null && !rest.isEmpty()) {
            if (!isSection(cur)) {
                return null; // 路径中间是标量：不可下钻（该路径无值）
            }
            cur = childValue(cur, first(rest));
            rest = rest(rest);
        }
        return cur;
    }

    /**
     * 定位路径末段所在的"活"容器节：沿途把原始 Map 中间节转换为 MemorySection
     * （真实 convertMapsToSections 惰性语义；转换即挂回本层 map，整树共享）。
     * 路径为空返回本节；中途遇标量返回 null。
     */
    private MemorySection containerOf(String p) {
        if (p == null || p.isEmpty()) {
            return this;
        }
        MemorySection cur = this;
        String rest = p;
        while (true) {
            String key = first(rest);
            String next = rest(rest);
            if (next == null || next.isEmpty()) {
                return cur;
            }
            Object child = cur.map.get(key);
            if (child instanceof MemorySection) {
                cur = (MemorySection) child;
            } else if (child instanceof Map) {
                cur = (MemorySection) cur.liveChild(key, child);
            } else {
                return null;
            }
            rest = next;
        }
    }

    /**
     * 把本层 map 中 key 处的原始 Map 值转为活节并挂回（MemorySection 值原样返回）。
     * 语义：转换后 set/get/getKeys 在同一棵树上进行。
     */
    private ConfigurationSection liveChild(String key, Object v) {
        if (v instanceof MemorySection) {
            return (MemorySection) v;
        }
        if (!(v instanceof Map)) {
            return null;
        }
        MemorySection live = new MemorySection(this, fullPath(key), pathSeparator);
        for (Map.Entry<String, Object> e : asMap(v).entrySet()) {
            live.set(e.getKey(), e.getValue());
        }
        map.put(key, live);
        BehaviorProbe.record("org.bukkit.configuration.MemorySection.convertMapsToSections",
                "converted raw map: " + fullPath(key));
        return live;
    }

    // ================= defaults 层回退 =================

    /** 根配置 defaults 层按全路径取值（root 为 MemoryConfiguration 且已设置 defaults 时才有）。 */
    private Object fromDefaults(String p) {
        if (root instanceof MemoryConfiguration) {
            Configuration defaults = ((MemoryConfiguration) root).defaults;
            if (defaults != null) {
                Object v = defaults.get(fullPath(p));
                if (v != null) {
                    BehaviorProbe.record("org.bukkit.configuration.MemorySection.defaults",
                            "defaults hit: " + fullPath(p));
                }
                return v;
            }
        }
        return null;
    }

    /** protected getDefault（真实 Bukkit 形态；FAWE 影子面同）。 */
    protected Object getDefault(String path) {
        return fromDefaults(path);
    }

    // ================= ConfigurationSection：读（原始） =================

    @Override
    public Object get(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#get", "get(" + path + ")");
        Object v = navigateOwn(path);
        return v != null ? v : fromDefaults(path);
    }

    @Override
    public Object get(String path, Object def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#get",
                "get(" + path + ", def)");
        Object v = get(path);
        return v != null ? v : def;
    }

    // ================= 读：类型化（真实 Object→目标转换） =================

    @Override
    public String getString(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getString", "getString(" + path + ")");
        Object v = get(path);
        return v == null ? null : String.valueOf(v);
    }

    @Override
    public String getString(String path, String def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getString",
                "getString(" + path + ", def)");
        String v = getString(path);
        return v != null ? v : def;
    }

    @Override
    public boolean isString(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isString", "isString(" + path + ")");
        return get(path) instanceof String;
    }

    @Override
    public int getInt(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getInt", "getInt(" + path + ")");
        return getInt(path, 0); // 委托 2 参：String 形态也真实解析
    }

    @Override
    public int getInt(String path, int def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getInt",
                "getInt(" + path + ", " + def + ")");
        Object v = get(path);
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof String) {
            try {
                return Integer.parseInt((String) v);
            } catch (NumberFormatException e) {
                BehaviorProbe.record("org.bukkit.configuration.MemorySection#getInt", "parse fail: " + v);
            }
        }
        return def;
    }

    @Override
    public boolean getBoolean(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getBoolean",
                "getBoolean(" + path + ")");
        return getBoolean(path, false); // 委托 2 参：String 形态也真实解析
    }

    @Override
    public boolean getBoolean(String path, boolean def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getBoolean",
                "getBoolean(" + path + ", " + def + ")");
        Object v = get(path);
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof String) {
            return Boolean.parseBoolean((String) v);
        }
        return def;
    }

    @Override
    public double getDouble(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getDouble",
                "getDouble(" + path + ")");
        return getDouble(path, 0.0); // 委托 2 参：String 形态也真实解析
    }

    @Override
    public double getDouble(String path, double def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getDouble",
                "getDouble(" + path + ", " + def + ")");
        Object v = get(path);
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException e) {
                BehaviorProbe.record("org.bukkit.configuration.MemorySection#getDouble",
                        "parse fail: " + v);
            }
        }
        return def;
    }

    @Override
    public long getLong(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getLong", "getLong(" + path + ")");
        return getLong(path, 0L); // 委托 2 参：String 形态也真实解析
    }

    @Override
    public long getLong(String path, long def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getLong",
                "getLong(" + path + ", " + def + ")");
        Object v = get(path);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        if (v instanceof String) {
            try {
                return Long.parseLong((String) v);
            } catch (NumberFormatException e) {
                BehaviorProbe.record("org.bukkit.configuration.MemorySection#getLong",
                        "parse fail: " + v);
            }
        }
        return def;
    }

    // ================= 读：列表（真实转换语义） =================

    @Override
    public List<?> getList(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getList", "getList(" + path + ")");
        Object v = get(path);
        return v instanceof List ? (List<?>) v : null;
    }

    @Override
    public List<?> getList(String path, List<?> def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getList",
                "getList(" + path + ", def)");
        List<?> v = getList(path);
        return v != null ? v : def;
    }

    @Override
    public boolean isList(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isList", "isList(" + path + ")");
        return get(path) instanceof List;
    }

    // ================= is* 类型判定家族（真实 Bukkit：全部声明于 MemorySection） =================
    //
    // SA-6.3 根修：GriefPrevention.loadConfig 以 FileConfiguration 为静态类型发起
    // invokevirtual FileConfiguration.isBoolean:(Ljava/lang/String;)Z（×2：LimitPistonsToLandClaims /
    // CheckPistonMovement 旧键迁移分支），JVM 解析沿 FileConfiguration → MemoryConfiguration →
    // MemorySection 上溯——此前整条链均无 isBoolean → NoSuchMethodError。真实 Bukkit 的 is* 家族
    // （isInt/isBoolean/isDouble/isLong/isList/isVector/isOfflinePlayer/isItemStack/isConfigurationSection）
    // 全部声明于 MemorySection，FileConfiguration 自身不声明任何 is*；故在此补齐整族，一次覆盖
    // YamlConfiguration/FileConfiguration/MemoryConfiguration/MemorySection 全部静态类型调用点。
    // 语义严格对齐真实实现：get(path) instanceof 精确目标类型（含 defaults 层回退），不做
    // String→目标宽化（"true" 不是 Boolean，getBoolean 才解析字符串）。类型产出与本仓库 YAML
    // 解析器一致：int 范围 → Integer、溢出 → Long、小数 → Double。

    public boolean isInt(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isInt", "isInt(" + path + ")");
        return get(path) instanceof Integer;
    }

    public boolean isBoolean(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isBoolean", "isBoolean(" + path + ")");
        return get(path) instanceof Boolean;
    }

    public boolean isDouble(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isDouble", "isDouble(" + path + ")");
        return get(path) instanceof Double;
    }

    public boolean isLong(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isLong", "isLong(" + path + ")");
        return get(path) instanceof Long;
    }

    public boolean isVector(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isVector", "isVector(" + path + ")");
        return get(path) instanceof org.bukkit.util.Vector;
    }

    public boolean isOfflinePlayer(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isOfflinePlayer",
                "isOfflinePlayer(" + path + ")");
        return get(path) instanceof org.bukkit.OfflinePlayer;
    }

    /** List→逐项 String.valueOf；非 List → 空列表（真实语义；永不返回 null）。 */
    @Override
    public List<String> getStringList(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getStringList",
                "getStringList(" + path + ")");
        List<String> out = new ArrayList<>();
        Object v = get(path);
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                out.add(String.valueOf(o));
            }
        }
        return out;
    }

    /** List→Number.intValue 逐项转换；单 Number/String → 单元素列表；失败项跳过（真实语义）。 */
    @Override
    public List<Integer> getIntegerList(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getIntegerList",
                "getIntegerList(" + path + ")");
        List<Integer> out = new ArrayList<>();
        Object v = get(path);
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                Integer parsed = toInteger(o);
                if (parsed != null) {
                    out.add(parsed);
                }
            }
            return out;
        }
        Integer single = toInteger(v);
        if (single != null) {
            out.add(single);
        }
        return out;
    }

    private static Integer toInteger(Object o) {
        if (o instanceof Number) {
            return ((Number) o).intValue();
        }
        if (o instanceof String) {
            try {
                return Integer.parseInt((String) o);
            } catch (NumberFormatException e) {
                BehaviorProbe.record("org.bukkit.configuration.MemorySection#getIntegerList",
                        "parse fail: " + o);
            }
        }
        return null;
    }

    // ================= 读：类型化列表族（R2-7，与 getIntegerList 同转换族） =================

    /** 转换族骨架：List→逐项转换（失败项跳过）；非 List 单值可转则单元素列表；永不返回 null。 */
    private <T> List<T> typedList(String path, String getter, java.util.function.Function<Object, T> convert) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#" + getter, getter + "(" + path + ")");
        List<T> out = new ArrayList<>();
        Object v = get(path);
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                T parsed = convert.apply(o);
                if (parsed != null) {
                    out.add(parsed);
                }
            }
            return out;
        }
        T single = convert.apply(v);
        if (single != null) {
            out.add(single);
        }
        return out;
    }

    private static Byte toByte(Object o) {
        if (o instanceof Number) {
            return ((Number) o).byteValue();
        }
        if (o instanceof String) {
            try {
                return Byte.parseByte((String) o);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Short toShort(Object o) {
        if (o instanceof Number) {
            return ((Number) o).shortValue();
        }
        if (o instanceof String) {
            try {
                return Short.parseShort((String) o);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Long toLong(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (o instanceof String) {
            try {
                return Long.parseLong((String) o);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Float toFloat(Object o) {
        if (o instanceof Number) {
            return ((Number) o).floatValue();
        }
        if (o instanceof String) {
            try {
                return Float.parseFloat((String) o);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Double toDouble(Object o) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        if (o instanceof String) {
            try {
                return Double.parseDouble((String) o);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Character toCharacter(Object o) {
        if (o instanceof Character) {
            return (Character) o;
        }
        if (o instanceof String && ((String) o).length() == 1) {
            return ((String) o).charAt(0);
        }
        return null;
    }

    private static Boolean toBoolean(Object o) {
        if (o instanceof Boolean) {
            return (Boolean) o;
        }
        if (o instanceof String) {
            String s = ((String) o).toLowerCase(java.util.Locale.ROOT);
            if ("true".equals(s) || "false".equals(s)) {
                return Boolean.valueOf(s);
            }
        }
        return null;
    }

    @Override
    public List<Byte> getByteList(String path) {
        return typedList(path, "getByteList", MemorySection::toByte);
    }

    @Override
    public List<Short> getShortList(String path) {
        return typedList(path, "getShortList", MemorySection::toShort);
    }

    @Override
    public List<Long> getLongList(String path) {
        return typedList(path, "getLongList", MemorySection::toLong);
    }

    @Override
    public List<Float> getFloatList(String path) {
        return typedList(path, "getFloatList", MemorySection::toFloat);
    }

    @Override
    public List<Double> getDoubleList(String path) {
        return typedList(path, "getDoubleList", MemorySection::toDouble);
    }

    @Override
    public List<Character> getCharacterList(String path) {
        return typedList(path, "getCharacterList", MemorySection::toCharacter);
    }

    @Override
    public List<Boolean> getBooleanList(String path) {
        return typedList(path, "getBooleanList", MemorySection::toBoolean);
    }

    /** 仅保留 Map 项（真实 Bukkit getMapList 语义；转换失败项跳过）。 */
    @Override
    public List<Map<?, ?>> getMapList(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getMapList", "getMapList(" + path + ")");
        List<Map<?, ?>> out = new ArrayList<>();
        Object v = get(path);
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                if (o instanceof Map) {
                    out.add((Map<?, ?>) o);
                }
            }
        }
        return out;
    }

    // ================= 读：ItemStack（Slimefun/SkinsRestorer XItemStack 面） =================

    @Override
    public ItemStack getItemStack(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getItemStack",
                "getItemStack(" + path + ")");
        Object v = get(path);
        return v instanceof ItemStack ? (ItemStack) v : null;
    }

    @Override
    public ItemStack getItemStack(String path, ItemStack def) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getItemStack",
                "getItemStack(" + path + ", def)");
        ItemStack v = getItemStack(path);
        return v != null ? v : def;
    }

    @Override
    public boolean isItemStack(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isItemStack",
                "isItemStack(" + path + ")");
        return get(path) instanceof ItemStack;
    }

    // ================= 存在性 =================

    /** 值存在（含 defaults 层回退；真实 contains 语义）。 */
    @Override
    public boolean contains(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#contains",
                "contains(" + path + ")");
        return get(path) != null;
    }

    /** 仅本层有值（不查 defaults；bstats isSet("serverUuid") 二次启动语义）。 */
    @Override
    public boolean isSet(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isSet",
                "isSet(" + path + ")");
        return navigateOwn(path) != null;
    }

    // ================= 子节（活节，父子关联） =================

    @Override
    public ConfigurationSection getConfigurationSection(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getConfigurationSection",
                "getConfigurationSection(" + path + ")");
        if (path == null || path.isEmpty()) {
            return this;
        }
        Object own = navigateOwn(path);
        if (isSection(own)) {
            MemorySection container = containerOf(path);
            if (container != null) {
                return container.liveChild(last(path), own);
            }
        }
        // defaults 层回退：defaults 树上的活节（或其原始 Map）直接返回
        if (root instanceof MemoryConfiguration) {
            Configuration defaults = ((MemoryConfiguration) root).defaults;
            if (defaults != null) {
                ConfigurationSection ds = defaults.getConfigurationSection(path);
                if (ds != null) {
                    return ds;
                }
            }
        }
        return null;
    }

    @Override
    public boolean isConfigurationSection(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#isConfigurationSection",
                "isConfigurationSection(" + path + ")");
        return isSection(get(path));
    }

    // ================= 写 =================

    /**
     * void（真实签名）。点分路径逐级下钻：
     *   - value=null → 删除（不新建中间节，真实语义）；
     *   - Map 值 → 转节落地（convertMapsToSections set 路径）；
     *   - 深路径中间为标量 → lenient 替换为节（真实 Bukkit 抛 IllegalArgumentException，
     *     行为级选择不抛——加载器环境不因配置形态打断宿主）。
     */
    @Override
    public void set(String path, Object value) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#set",
                "set(" + path + ", "
                        + (value == null ? "null" : value.getClass().getSimpleName()) + ")");
        if (path == null || path.isEmpty()) {
            BehaviorProbe.record("org.bukkit.configuration.MemorySection#set", "reject empty path");
            return;
        }
        String key = first(path);
        String rest = rest(path);
        if (rest == null || rest.isEmpty()) {
            if (value == null) {
                map.remove(key);
            } else if (value instanceof Map) {
                liveChild(key, value);
            } else {
                map.put(key, value);
            }
            return;
        }
        Object cur = map.get(key);
        if (cur instanceof MemorySection) {
            ((MemorySection) cur).set(rest, value);
            return;
        }
        if (cur instanceof Map) {
            MemorySection live = (MemorySection) liveChild(key, cur);
            live.set(rest, value);
            return;
        }
        if (cur != null) {
            BehaviorProbe.record("org.bukkit.configuration.MemorySection#set",
                    "lenient: override non-section '" + key + "' with section");
        }
        if (value == null) {
            return; // 中间缺失：无值可删（真实语义：不新建中间节）
        }
        MemorySection live = new MemorySection(this, fullPath(key), pathSeparator);
        map.put(key, live);
        live.set(rest, value);
    }

    /** 新建（或取已存在的）活子节：返回可继续 set 的节，父子/root 关联一致（getRoot 一致）。 */
    @Override
    public ConfigurationSection createSection(String path) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#createSection",
                "createSection(" + path + ")");
        if (path == null || path.isEmpty()) {
            return this;
        }
        String key = first(path);
        String rest = rest(path);
        Object cur = map.get(key);
        if (cur instanceof MemorySection) {
            return rest == null ? (ConfigurationSection) cur
                    : ((MemorySection) cur).createSection(rest);
        }
        if (cur instanceof Map) {
            MemorySection live = (MemorySection) liveChild(key, cur);
            return rest == null ? (ConfigurationSection) live : live.createSection(rest);
        }
        if (cur != null) {
            BehaviorProbe.record("org.bukkit.configuration.MemorySection#createSection",
                    "lenient: override non-section '" + key + "' with section");
        }
        MemorySection live = new MemorySection(this, fullPath(key), pathSeparator);
        map.put(key, live);
        return rest == null ? (ConfigurationSection) live : live.createSection(rest);
    }

    /** 新建子节并以 map 填充（真实 Bukkit 重载）。 */
    @Override
    public ConfigurationSection createSection(String path, Map<?, ?> data) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#createSection",
                "createSection(" + path + ", map[" + (data == null ? 0 : data.size()) + "])");
        ConfigurationSection section = createSection(path);
        if (data != null) {
            for (Map.Entry<?, ?> e : data.entrySet()) {
                section.set(String.valueOf(e.getKey()), e.getValue());
            }
        }
        return section;
    }

    // ================= 键集/值集递归收集 =================

    /**
     * deep=true → "a.b.c" 全路径（含深层；真实 mapChildrenKeys 语义）；
     * deep=false → 仅直接子键。含节子键（节也是键）。
     */
    @Override
    public Set<String> getKeys(boolean deep) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getKeys", "getKeys(" + deep + ")");
        Set<String> out = new LinkedHashSet<>();
        collectKeys("", this, deep, out);
        return out;
    }

    private static void collectKeys(String prefix, MemorySection section, boolean deep, Set<String> out) {
        for (Map.Entry<String, Object> e : section.map.entrySet()) {
            String key = prefix.isEmpty() ? e.getKey() : prefix + section.pathSeparator + e.getKey();
            out.add(key);
            if (deep) {
                ConfigurationSection child = section.liveChild(e.getKey(), e.getValue());
                if (child instanceof MemorySection) {
                    collectKeys(key, (MemorySection) child, deep, out);
                }
            }
        }
    }

    /** deep=true → 全路径→值（节值即 MemorySection 实例）；false → 直接子键→值。 */
    @Override
    public Map<String, Object> getValues(boolean deep) {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getValues",
                "getValues(" + deep + ")");
        Map<String, Object> out = new LinkedHashMap<>();
        for (String key : getKeys(deep)) {
            Object v = navigateOwn(key);
            if (v != null) {
                out.put(key, v);
            }
        }
        return out;
    }

    // ================= 结构元信息 =================

    @Override
    public String getCurrentPath() {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getCurrentPath",
                "getCurrentPath() = '" + path + "'");
        return path;
    }

    @Override
    public String getName() {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getName",
                "getName() = '" + name() + "'");
        return name();
    }

    private String name() {
        if (path.isEmpty()) {
            return "root";
        }
        int i = path.lastIndexOf(pathSeparator);
        return i < 0 ? path : path.substring(i + 1);
    }

    @Override
    public Configuration getRoot() {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getRoot",
                "getRoot() self=" + (root == this));
        return root instanceof Configuration ? (Configuration) root : null;
    }

    @Override
    public ConfigurationSection getParent() {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getParent",
                "getParent() = " + (parent == null ? "null" : parent.getCurrentPath()));
        return parent;
    }

    /** 根配置 defaults 层中与本节同路径的节（真实 getDefaultSection 语义）。 */
    @Override
    public ConfigurationSection getDefaultSection() {
        BehaviorProbe.record("org.bukkit.configuration.MemorySection#getDefaultSection",
                "getDefaultSection() path='" + path + "'");
        if (root == this || !(root instanceof MemoryConfiguration)) {
            return null;
        }
        Configuration defaults = ((MemoryConfiguration) root).defaults;
        return defaults == null ? null : defaults.getConfigurationSection(path);
    }

    // ================= 工具 =================

    @Override
    public String toString() {
        return "MemorySection[path='" + path + "', root='" + root.path + "']";
    }
}
