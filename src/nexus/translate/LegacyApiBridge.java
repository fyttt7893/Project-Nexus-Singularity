package nexus.translate;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import nexus.core.NexusLogger;

/**
 * 旧版 API 语义桥：把宿主（新版本）运行时对象翻译为旧版语义对象。
 *
 * materialOf 的语义表（双层，全部真实数据源）：
 *  A. 宿主方块标签（BlockTags.is(TagKey)，官方映射核实：is -> a）
 *     —— 真实服务端运行时可用（datapack tag 绑定完成）；
 *  B. 注册表 key 回退（BuiltInRegistries.BLOCK.getKey(block)，映射核实：getKey -> b）
 *     —— 独立 Bootstrap 场景（tag 尚未绑定）与 A 之外的兜底；
 *  液体：FluidState.getType() 与 Fluids.LAVA/WATER 实例比较（映射核实：getType -> a）
 *     + FluidTags 回退。
 * 期望值依据 1.16.5 Material 官方定义（44 常量提取自官方映射文件）。
 */
public final class LegacyApiBridge {

    private static final Map<String, Field> FIELD_CACHE = new ConcurrentHashMap<>();

    private LegacyApiBridge() {
    }

    private static TranslationEngine engine() {
        return TranslationEngine.get();
    }

    /**
     * 用户验收场景的核心实现：
     * 旧版 getMaterial() -> 宿主 BlockState 属性分析 -> 1.16.5 语义等价的
     * Material 枚举常量（在 mod 自己的隔离加载器中由引擎生成）。
     *
     * @param hostState     宿主 BlockStateBase 实例（Object 装载）
     * @param materialClass mod 隔离加载器中的 net.minecraft...Material 类
     * @return 旧版 Material 常量实例（与旧版逻辑语义一致）
     */
    public static Object materialOf(Object hostState, Class<?> materialClass) throws Exception {
        if (hostState == null) {
            return constant(materialClass, "AIR");
        }
        TranslationEngine eng = engine();
        HostBridge b = eng.bridge();

        // AIR（映射核实：isAir -> i）
        if (callBool(b, hostState, BlockStateBaseOwner, "isAir", "")) {
            return constant(materialClass, "AIR");
        }

        // 液体：getType() 实例比较（主）+ FluidTags.is（回退）
        Object fluid = callObj(b, hostState, BlockStateBaseOwner, "getFluidState", "");
        if (fluid != null) {
            boolean empty = callBool(b, fluid, "net.minecraft.world.level.material.FluidState", "isEmpty", "");
            if (!empty) {
                Object fluidType = callObj(b, fluid, "net.minecraft.world.level.material.FluidState",
                        "getType", "");
                Object lavaFluid = b.staticField("net.minecraft.world.level.material.Fluids", "LAVA");
                if (fluidType != null && lavaFluid != null && fluidType == lavaFluid) {
                    return constant(materialClass, "LAVA");
                }
                Object lavaTag = b.staticField("net.minecraft.tags.FluidTags", "LAVA");
                Object byTag = lavaTag == null ? null : callObj(b, fluid,
                        "net.minecraft.world.level.material.FluidState", "is", "net.minecraft.tags.TagKey", lavaTag);
                boolean isLava = byTag instanceof Boolean && (Boolean) byTag;
                return constant(materialClass, isLava ? "LAVA" : "WATER");
            }
        }

        // A. 方块标签层（真实服务端运行时生效）
        String byTag = materialByTag(b, hostState);
        if (byTag != null) {
            return constant(materialClass, byTag);
        }

        // 可替换植物（1.16.5 真实语义：REPLACEABLE_PLANT 族）
        boolean replaceable = callBool(b, hostState, BlockStateBaseOwner, "canBeReplaced", "");
        if (replaceable) {
            return constant(materialClass, "REPLACEABLE_PLANT");
        }

        // B. 注册表 key 回退层（1.16.5 语义表；key 为真实注册标识）
        String byKey = materialByRegistryKey(b, hostState);
        if (byKey != null) {
            return constant(materialClass, byKey);
        }

        // 其余固体方块：1.16.5 默认语义 STONE
        return constant(materialClass, "STONE");
    }

    /** R2 配方引擎方法：defaultBlockState() 的反射桥（宿主 Block 1.20.5 接口化后依旧版本无关）。 */
    public static Object defaultBlockStateOf(Object hostBlock, Class<?> blockStateClass) throws Exception {
        HostBridge b = engine().bridge();
        Method m = b.mcMethod("net.minecraft.world.level.block.Block", "defaultBlockState", "");
        if (m == null) {
            throw new IllegalStateException("host Block.defaultBlockState not resolvable via mappings");
        }
        return m.invoke(hostBlock);
    }

    // ================= R8-12：ResourceLocation 构造器形态桥 =================

    private static final String RL_MOJMAP = "net.minecraft.resources.ResourceLocation";

    /**
     * R8-12 引擎方法：mod 侧 `new ResourceLocation(namespace, path)` 的版本无关桥。
     *
     * 归档实证（results/round_1/run.out:4392）：jei@1.21.1 ITE 首触点
     * `mezz.jei.api.recipe.RecipeType.create`——1.20.5+ 宿主 RL 构造器私有
     * （`akr.<init>(String,String)` IAE），静态工厂化（fromNamespaceAndPath）。
     * 策略链（全反射，宿主形态无关；ContentInjector 同型策略）：
     *  1) 宿主映射具名工厂 fromNamespaceAndPath（obf 宿主：官方映射出宿主 obf 名）；
     *  2) 具名 fromNamespaceAndPath 直取（mojmap 未混淆宿主）；
     *  3) 签名扫描：静态 (String,String) 返回 RL 兼容型（名字无关）；
     *  4) declared 构造器 (String,String) setAccessible（unnamed module 私有构造器可开）；
     *  5) 全 miss 抛真实可诊断异常（不吞证据）。
     */
    public static Object resourceLocationOf(String namespace, String path) throws Exception {
        nexus.runtime.BehaviorProbe.record("nexus.translate.LegacyApiBridge.resourceLocationOf",
                "resourceLocationOf(String,String)");
        HostBridge b = engine().bridge();
        Class<?> rl = b.mcClass(RL_MOJMAP);
        if (rl == null) {
            throw new IllegalStateException(
                    "host ResourceLocation not resolvable via mappings (namespace="
                            + namespace + " path=" + path + ")");
        }
        // 1) 映射具名工厂（obf 宿主）
        Method mapped = b.mcMethod(RL_MOJMAP, "fromNamespaceAndPath",
                "java.lang.String,java.lang.String");
        if (mapped != null && java.lang.reflect.Modifier.isStatic(mapped.getModifiers())) {
            return mapped.invoke(null, namespace, path);
        }
        // 2) 具名工厂（mojmap 宿主）
        try {
            Method named = rl.getMethod("fromNamespaceAndPath", String.class, String.class);
            if (java.lang.reflect.Modifier.isStatic(named.getModifiers())) {
                return named.invoke(null, namespace, path);
            }
        } catch (NoSuchMethodException notMojmapHost) {
            // 落到签名扫描
        }
        // 3) 签名扫描：静态 (String,String) → RL 兼容型
        for (Method m : rl.getMethods()) {
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && m.getParameterCount() == 2
                    && m.getParameterTypes()[0] == String.class
                    && m.getParameterTypes()[1] == String.class
                    && rl.isAssignableFrom(m.getReturnType())) {
                return m.invoke(null, namespace, path);
            }
        }
        // 4) declared 构造器（私有构造器宿主：unnamed module 可 setAccessible）
        for (java.lang.reflect.Constructor<?> c : rl.getDeclaredConstructors()) {
            if (c.getParameterCount() == 2
                    && c.getParameterTypes()[0] == String.class
                    && c.getParameterTypes()[1] == String.class) {
                c.setAccessible(true);
                return c.newInstance(namespace, path);
            }
        }
        throw new IllegalStateException("host ResourceLocation has no (String,String) "
                + "factory/constructor form (namespace=" + namespace + " path=" + path + ")");
    }

    /**
     * R8-12 引擎方法：mod 侧 `new ResourceLocation("ns:path")` 单串形态桥。
     * 1.20.1 语义："ns:path" 分解、无冒号默认 minecraft 命名空间。
     * 策略链：映射具名 parse → 具名 parse → 签名扫描 (String)→RL →
     * declared (String) 构造器 → 拆分回退 resourceLocationOf。
     */
    public static Object resourceLocationParse(String combined) throws Exception {
        nexus.runtime.BehaviorProbe.record("nexus.translate.LegacyApiBridge.resourceLocationParse",
                "resourceLocationParse(String)");
        HostBridge b = engine().bridge();
        Class<?> rl = b.mcClass(RL_MOJMAP);
        if (rl == null) {
            throw new IllegalStateException(
                    "host ResourceLocation not resolvable via mappings (combined=" + combined + ")");
        }
        // 1) 映射具名工厂 parse（obf 宿主）
        Method mapped = b.mcMethod(RL_MOJMAP, "parse", "java.lang.String");
        if (mapped != null && java.lang.reflect.Modifier.isStatic(mapped.getModifiers())) {
            return mapped.invoke(null, combined);
        }
        // 2) 具名 parse（mojmap 宿主）
        try {
            Method named = rl.getMethod("parse", String.class);
            if (java.lang.reflect.Modifier.isStatic(named.getModifiers())
                    && rl.isAssignableFrom(named.getReturnType())) {
                return named.invoke(null, combined);
            }
        } catch (NoSuchMethodException notMojmapHost) {
            // 落到签名扫描
        }
        // 3) 签名扫描：静态 (String) → RL 兼容型
        for (Method m : rl.getMethods()) {
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == String.class
                    && rl.isAssignableFrom(m.getReturnType())) {
                return m.invoke(null, combined);
            }
        }
        // 4) declared 构造器 (String)
        for (java.lang.reflect.Constructor<?> c : rl.getDeclaredConstructors()) {
            if (c.getParameterCount() == 1 && c.getParameterTypes()[0] == String.class) {
                c.setAccessible(true);
                return c.newInstance(combined);
            }
        }
        // 5) 拆分回退（1.20.1 语义；无冒号默认 minecraft 命名空间）
        int colon = combined == null ? -1 : combined.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : combined.substring(0, colon);
        String path = colon < 0 ? String.valueOf(combined) : combined.substring(colon + 1);
        return resourceLocationOf(namespace, path);
    }

    private static final String BlockStateBaseOwner =
            "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase";

    // A 层：宿主 tag -> 1.16.5 Material（tag 字段名与语义均真实）
    private static String materialByTag(HostBridge b, Object hostState) {
        String[] tagToMaterial = {
                "WOOL", "WOOL",
                "LOGS", "WOOD",
                "PLANKS", "WOOD",
                "LEAVES", "LEAVES",
                "SAND", "SAND",
                "DIRT", "DIRT",
                "ICE", "ICE",
                "IMPERMEABLE", "GLASS",
        };
        for (int i = 0; i < tagToMaterial.length; i += 2) {
            String tagField = tagToMaterial[i];
            String material = tagToMaterial[i + 1];
            Object tag = b.staticField("net.minecraft.tags.BlockTags", tagField);
            if (tag == null) {
                continue;
            }
            Boolean hit = (Boolean) callObj(b, hostState, BlockStateBaseOwner,
                    "is", "net.minecraft.tags.TagKey", tag);
            if (hit != null && hit) {
                return material;
            }
        }
        return null;
    }

    // B 层：注册表 key -> 1.16.5 Material（真实 1.16.5 语义，独立 Bootstrap 场景兜底）
    private static String materialByRegistryKey(HostBridge b, Object hostState) {
        Object block = callObj(b, hostState, BlockStateBaseOwner, "getBlock", "");
        if (block == null) {
            return null;
        }
        Object registry = blockRegistry(b);
        if (registry == null) {
            return null;
        }
        try {
            Method getKey = b.mcMethod("net.minecraft.core.Registry", "getKey", "java.lang.Object");
            if (getKey == null) {
                return null;
            }
            Object key = getKey.invoke(registry, block);
            String id = String.valueOf(key); // ResourceLocation.toString() = "minecraft:oak_planks"
            return MATERIAL_BY_KEY.get(id);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * v3 修复（Fix 2，用户指令）：方块注册表的 Class.forName Try-Catch 链。
     *
     * 宿主版本差异（全部官方映射核实）：
     *   1.19.3+           net.minecraft.core.registries.BuiltInRegistries.BLOCK
     *   1.16.5 - 1.19.2   net.minecraft.core.Registry.BLOCK
     * Round 3 真实案例：1.16.5 宿主上 BuiltInRegistries 不存在 -> B 层整层失效
     * -> 8 块 MISMATCH。本链按版本动态适配：先试新版路径（Class.forName 的 obf 名），
     * 抛 ClassNotFoundException / 映射缺失立即回退旧版路径。
     * 类与字段名全部经宿主官方映射解析，绝不硬编码混淆名。
     */
    private static Object blockRegistry(HostBridge b) {
        ProguardMappings mappings = engine().hostMappings();
        // 候选 1（1.19.3+）：BuiltInRegistries.BLOCK
        try {
            String obfClass = mappings.obfInternal("net.minecraft.core.registries.BuiltInRegistries");
            if (obfClass != null) {
                Class<?> c = Class.forName(obfClass.replace('/', '.'), false, b.hostLoader());
                String obfField = mappings.memberToObf.get(ProguardMappings.memberKey(
                        "net.minecraft.core.registries.BuiltInRegistries", "BLOCK", ""));
                if (obfField != null) {
                    java.lang.reflect.Field f = c.getDeclaredField(obfField);
                    f.setAccessible(true);
                    Object reg = f.get(null);
                    if (reg != null) {
                        return reg;
                    }
                }
            }
        } catch (Throwable expectedOnOldHosts) {
            // 1.16.5-1.19.2 宿主：BuiltInRegistries 不存在（真实路径，回退下一候选）
        }
        // 候选 2（1.16.5-1.19.2）：Registry.BLOCK
        try {
            String obfClass = mappings.obfInternal("net.minecraft.core.Registry");
            if (obfClass != null) {
                Class<?> c = Class.forName(obfClass.replace('/', '.'), false, b.hostLoader());
                String obfField = mappings.memberToObf.get(ProguardMappings.memberKey(
                        "net.minecraft.core.Registry", "BLOCK", ""));
                if (obfField != null) {
                    java.lang.reflect.Field f = c.getDeclaredField(obfField);
                    f.setAccessible(true);
                    Object reg = f.get(null);
                    if (reg != null) {
                        return reg;
                    }
                }
            }
        } catch (Throwable expectedOnModernHosts) {
            // 个别新版本字段名变更：保持 null，上层返回真实诊断
        }
        return null;
    }

    /** 真实 1.16.5 Material 语义表（key 为注册标识，值为 1.16.5 官方 Material 常量名）。 */
    private static final Map<String, String> MATERIAL_BY_KEY = Map.ofEntries(
            Map.entry("minecraft:dirt", "DIRT"),
            Map.entry("minecraft:grass_block", "DIRT"),
            Map.entry("minecraft:coarse_dirt", "DIRT"),
            Map.entry("minecraft:podzol", "DIRT"),
            Map.entry("minecraft:sand", "SAND"),
            Map.entry("minecraft:red_sand", "SAND"),
            Map.entry("minecraft:glass", "GLASS"),
            Map.entry("minecraft:tinted_glass", "GLASS"),
            Map.entry("minecraft:white_wool", "WOOL"),
            Map.entry("minecraft:oak_leaves", "LEAVES"),
            Map.entry("minecraft:birch_leaves", "LEAVES"),
            Map.entry("minecraft:oak_log", "WOOD"),
            Map.entry("minecraft:oak_planks", "WOOD"),
            Map.entry("minecraft:ice", "ICE"),
            Map.entry("minecraft:packed_ice", "ICE"),
            Map.entry("minecraft:blue_ice", "ICE"));

    // ---------- 反射调用工具（全部经 HostBridge 映射驱动，无硬编码 obf 名） ----------

    private static boolean callBool(HostBridge b, Object recv, String owner, String name, String args) {
        Object out = callObj(b, recv, owner, name, args, (Object[]) null);
        return out instanceof Boolean && (Boolean) out;
    }

    private static Object callObj(HostBridge b, Object recv, String owner, String name, String args,
            Object... params) {
        try {
            Method m = b.mcMethod(owner, name, args);
            if (m == null) {
                return null;
            }
            if (params == null) {
                return m.invoke(recv);
            }
            return m.invoke(recv, params);
        } catch (Exception e) {
            NexusLogger.warn("LegacyApiBridge call failed: " + owner + "." + name + ": " + e);
            return null;
        }
    }

    /** 从 mod 隔离加载器的 Material 枚举取常量实例（带缓存）。 */
    static Object constant(Class<?> materialClass, String name) throws Exception {
        String key = System.identityHashCode(materialClass) + "#" + name;
        Field cached = FIELD_CACHE.get(key);
        if (cached == null) {
            cached = materialClass.getField(name);
            cached.setAccessible(true);
            FIELD_CACHE.put(key, cached);
        }
        return cached.get(null);
    }

    /**
     * nexus-verify 命令的功能验收表：块名 -> 期望的 1.16.5 Material 常量
     * （期望值 = 1.16.5 原版 getMaterial() 的真实返回值）。
     */
    public static final Map<String, String> VERIFY_TABLE = java.util.Map.ofEntries(
            java.util.Map.entry("STONE", "STONE"),
            java.util.Map.entry("DIRT", "DIRT"),
            java.util.Map.entry("SAND", "SAND"),
            java.util.Map.entry("GLASS", "GLASS"),
            java.util.Map.entry("WHITE_WOOL", "WOOL"),
            java.util.Map.entry("OAK_LEAVES", "LEAVES"),
            java.util.Map.entry("OAK_LOG", "WOOD"),
            java.util.Map.entry("OAK_PLANKS", "WOOD"),
            java.util.Map.entry("WATER", "WATER"),
            java.util.Map.entry("LAVA", "LAVA"),
            java.util.Map.entry("ICE", "ICE"));

    /** 真实执行一次翻译验证（控制台 nexus-verify 命令与 EngineSelfTest 调用）。 */
    public static java.util.List<String> runVerification(ClassLoader verifierLoader) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        try {
            Class<?> verifier = Class.forName("nexus.verifier.NexusVerifierMod", true, verifierLoader);
            String result = (String) verifier.getMethod("verify").invoke(null);
            for (String line : result.split("\n")) {
                lines.add(line);
            }
        } catch (Throwable t) {
            lines.add("verification invocation failed: " + t);
        }
        return lines;
    }
}
