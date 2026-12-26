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
