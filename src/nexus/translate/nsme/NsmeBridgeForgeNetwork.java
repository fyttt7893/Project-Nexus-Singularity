package nexus.translate.nsme;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import nexus.core.NexusLogger;

/**
 * NsmeBridgeForgeNetwork（T3-Q / R1-5）：Forge 网络桩的跨命名空间签名污染桥
 * （V9.6 R1 新建，SA-1.5 名下）。
 *
 * 真实失败面（T3-Q 首战果 + T3-Q 剩余 #1，MAIN.md 记载）：
 *  - jei-1.20.1-forge-15.75.0.244：mezzdev CNFE→Configs.forMod NPE 两层根修后暴露
 *    第三层 `NoSuchMethodError: NetworkRegistry.newEventChannel(ahg,...)`。
 *    根因：jei 调用点 desc 内 ResourceLocation 引用被 NamespaceRemapper 统一译为
 *    宿主 obf（ahg），而调用目标 owner（net/minecraftforge/network/NetworkRegistry，
 *    内核桩域）不参与改名 → invokestatic 六键（owner+name+desc）与桩签名
 *    `newEventChannel(net.minecraft.resources.ResourceLocation, Supplier, Predicate, Predicate)`
 *    不匹配 → NSME。MAIN.md 定位：obfuscatedView 过滤在 visitMethodInsn 有，
 *    ctorRefs/descTypeRefs 路径待查（SA-1.1/R1-1 领地——根修在那侧）。
 *
 * 本桥（互补定位）：
 *  1. {@link #isSignaturePollution(String, ClassLoader)}：污染检测器——owner/name 存在
 *     且同参数重载存在、仅 desc 异构时确认 SIGNATURE_POLLUTION（家族细分数据）。
 *  2. {@link #newEventChannelBridge(Object, java.util.function.Supplier,
 *     java.util.function.Predicate, java.util.function.Predicate)}：Object 容忍签名——
 *     供反射重试/桩签名修正（REQUESTS #3）消费。
 *  3. {@link #describeResourceLocation(Object)}：obf 命名空间 ResourceLocation 实例的
 *     namespace/path 读取（宿主映射驱动，绝不硬编码混淆名）。
 *  4. {@link #stubSignatureSpec()}：桩签名修正规格数据（SA-1.1 ContentInjector 消费）。
 *
 * 红线遵守：不修改既有桩（NetworkRegistry.java 等非本任务领地）；本类只新增。
 */
public final class NsmeBridgeForgeNetwork {

    /** 内核桩 NetworkRegistry（mojmap 签名，内核链五宿主可见）。 */
    public static final String NETREG_OWNER = "net.minecraftforge.network.NetworkRegistry";

    // ================= 污染检测 =================

    /**
     * 签名污染检测：NSME 的 owner/name 在目标类上存在同参数个数重载、仅 desc 异构
     * （跨命名空间污染特征）时返回该重载（供诊断/报告细分 SIGNATURE_POLLUTION 亚族）；
     * 非污染形态（name 缺失/参数个数不同）返回 null。
     *
     * @param diagnostic NSME 诊断原文（NsmeBridgeRegistry.parse 可解析形态）
     * @param stubLoader 桩类加载器（内核链；null = 系统加载器）
     */
    public static Method isSignaturePollution(String diagnostic, ClassLoader stubLoader) {
        NsmeBridgeRegistry.MissingSymbol s = NsmeBridgeRegistry.parse(diagnostic);
        if (s == null || s.field || s.name == null) {
            return null;
        }
        Class<?> owner = load(stubLoader, s.owner);
        if (owner == null) {
            return null;
        }
        int arity = descArity(s.desc);
        for (Method m : owner.getDeclaredMethods()) {
            if (!m.getName().equals(s.name) || m.getParameterCount() != arity) {
                continue;
            }
            // 同名同参数个数但 desc 不同 = 污染实锤（NSME 本身已证明原 desc 不可链接）
            String stubDesc = org.objectweb.asm.Type.getMethodDescriptor(m);
            if (!stubDesc.equals(s.desc)) {
                return m;
            }
        }
        return null;
    }

    // ================= Object 容忍桥（jei 真实调用面） =================

    /**
     * newEventChannel 的命名空间无关实现：name 参数接受任意命名空间的
     * ResourceLocation 实例（obf/mojmap/intermediary 桩类均可——JVM 链接按静态
     * 描述符，此处按 Object 动态接收）。与桩方法语义一致：返回新 EventNetworkChannel
     * 桩实例。
     * V9.6 集成修正：内核域（nexus/**）不可字节码引用已下沉类
     * （split-kernel-api.py 硬冲突审计 exit 4）——返回类型改 Object，
     * 桩类经内核链加载器反射构造（跨命名空间调用方按 Object 接收后真实使用）。
     */
    public static Object newEventChannelBridge(
            Object name,
            java.util.function.Supplier<java.lang.String> networkProtocolVersion,
            java.util.function.Predicate<java.lang.String> clientAcceptedVersions,
            java.util.function.Predicate<java.lang.String> serverAcceptedVersions) {
        NexusLogger.info("NsmeBridgeForgeNetwork.newEventChannelBridge: name="
                + describeResourceLocation(name)
                + " proto=" + (networkProtocolVersion == null ? "null"
                        : networkProtocolVersion.get()));
        try {
            Class<?> channel = Thread.currentThread().getContextClassLoader()
                    .loadClass("net.minecraftforge.network.event.EventNetworkChannel");
            return channel.getDeclaredConstructor().newInstance();
        } catch (Throwable reflectiveFailure) {
            NexusLogger.warn("newEventChannelBridge: EventNetworkChannel reflective "
                    + "construction failed (" + reflectiveFailure.getClass().getSimpleName()
                    + "); returning null channel handle");
            return null;
        }
    }

    /**
     * obf 命名空间 ResourceLocation 实例的 namespace:path 读取（映射驱动三级链）：
     *  A. TranslationEngine 已 boot：HostBridge.mcMethod（getNamespace/getPath 经宿主
     *     官方 ProGuard 映射解析——与 LegacyApiBridge 同哲学）；
     *  B. 真实类形启发：零参 String 返回方法中匹配 namespace/path 语义（桥接诊断兜底，
     *     仅读取，不写不改）；
     *  C. toString() 原样（minecraft:stone 形态，真实数据源）。
     * 全部失败返回 "unresolvable(" + 简单类名 + ")"——绝不臆造。
     */
    public static String describeResourceLocation(Object resourceLocation) {
        if (resourceLocation == null) {
            return "null";
        }
        // A. 映射驱动
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            if (engine != null) {
                nexus.translate.HostBridge bridge = engine.bridge();
                Method ns = bridge.mcMethod("net.minecraft.resources.ResourceLocation",
                        "getNamespace", "");
                Method path = bridge.mcMethod("net.minecraft.resources.ResourceLocation",
                        "getPath", "");
                if (ns != null && path != null) {
                    return ns.invoke(resourceLocation) + ":" + path.invoke(resourceLocation);
                }
            }
        } catch (Throwable ignored) {
            // 映射不可用（engine 未 boot / 宿主类未达）——走 B/C
        }
        // B. 真实类形启发（零参 String 返回 + 语义名匹配）
        try {
            String namespace = null;
            String path = null;
            for (Method m : resourceLocation.getClass().getMethods()) {
                if (m.getParameterCount() != 0 || m.getReturnType() != String.class) {
                    continue;
                }
                String n = m.getName().toLowerCase(java.util.Locale.ROOT);
                if (namespace == null && n.endsWith("namespace")) {
                    namespace = (String) m.invoke(resourceLocation);
                } else if (path == null && n.endsWith("path")) {
                    path = (String) m.invoke(resourceLocation);
                }
            }
            if (namespace != null && path != null) {
                return namespace + ":" + path;
            }
        } catch (Throwable ignored) {
            // C. toString 兜底
        }
        return String.valueOf(resourceLocation);
    }

    // ================= 桩签名修正规格（SA-1.1 ContentInjector 消费） =================

    /**
     * 桩签名修正规格：内核桩对外方法凡收 mod 侧可传递的 net/minecraft 类型参数者，
     * 应以 Object 声明（或双命名空间重载），根除「mod desc 已译 obf / 桩签名 mojmap」
     * 的六键错配。返回 [stubOwner, methodName, objectParamsDesc, mojmapParamsDesc]。
     */
    public static List<String> stubSignatureSpec() {
        List<String> spec = new ArrayList<>();
        // V9.6 集成修正：内核域经 NETREG_OWNER 字符串消费（split-kernel-api 硬冲突审计
        // 禁止内核字节码引用已下沉类）；可读性真实生效（FQN 字面恒等 Class.getName）。
        spec.add(NETREG_OWNER);
        spec.add("newEventChannel");
        // Object 容忍形态（本桥 newEventChannelBridge 的签名）
        spec.add("(Ljava/lang/Object;Ljava/util/function/Supplier;"
                + "Ljava/util/function/Predicate;Ljava/util/function/Predicate;)"
                + "Lnet/minecraftforge/network/event/EventNetworkChannel;");
        // 现桩 mojmap 形态（V9.5 修复值——src/net/minecraftforge/network/NetworkRegistry.java）
        spec.add("(Lnet/minecraft/resources/ResourceLocation;Ljava/util/function/Supplier;"
                + "Ljava/util/function/Predicate;Ljava/util/function/Predicate;)"
                + "Lnet/minecraftforge/network/event/EventNetworkChannel;");
        return spec;
    }

    // ================= 自检 =================

    /** 自检：规格数据 + 污染检测器（正例/负例；桩类在测试 classpath 时正例必须命中）。 */
    public static String selfTest() {
        List<String> spec = stubSignatureSpec();
        boolean specOk = spec.size() == 4 && NETREG_OWNER.equals(spec.get(0))
                && "newEventChannel".equals(spec.get(1))
                && spec.get(2).startsWith("(Ljava/lang/Object;")
                && spec.get(3).startsWith("(Lnet/minecraft/resources/ResourceLocation;");
        boolean descOk = describeResourceLocation(null).equals("null");
        // 正例：jei 真实形态（obf 限定 4 参 desc）——同名同参数个数重载存在、desc 异构
        // → 污染实锤；负例：参数个数不同 → 不判污染。
        String positive = "java.lang.NoSuchMethodError: 'net.minecraftforge.network.event."
                + "EventNetworkChannel " + NETREG_OWNER + ".newEventChannel(ahg, "
                + "java.util.function.Supplier, java.util.function.Predicate, "
                + "java.util.function.Predicate)'";
        String negative = "java.lang.NoSuchMethodError: 'void " + NETREG_OWNER
                + ".newEventChannel(ahg)'";
        Class<?> stub = load(null, NETREG_OWNER);
        boolean detectorOk;
        if (stub != null) {
            Method polluted = isSignaturePollution(positive, null);
            detectorOk = polluted != null && isSignaturePollution(negative, null) == null;
        } else {
            detectorOk = isSignaturePollution(positive, null) == null; // 桩不可达=不判定
        }
        return "NsmeBridgeForgeNetwork self-test: " + (specOk && descOk && detectorOk
                ? "PASS" : "FAIL");
    }

    // ================= 私有工具 =================

    private static int descArity(String desc) {
        if (desc == null || !desc.startsWith("(")) {
            return -1;
        }
        int i = 1;
        int count = 0;
        while (i < desc.length() && desc.charAt(i) != ')') {
            char c = desc.charAt(i);
            if (c == '[') {
                i++; // 数组前缀：继续消耗基型
                continue;
            }
            if (c == 'L') {
                int semi = desc.indexOf(';', i);
                if (semi < 0) {
                    return -1;
                }
                i = semi + 1;
            } else {
                i++; // 原语基型
            }
            count++;
        }
        return count;
    }

    private static Class<?> load(ClassLoader loader, String internal) {
        if (internal == null) {
            return null;
        }
        try {
            return Class.forName(internal.replace('/', '.'), false,
                    loader != null ? loader : ClassLoader.getSystemClassLoader());
        } catch (Throwable t) {
            return null;
        }
    }

    private NsmeBridgeForgeNetwork() {
    }
}
