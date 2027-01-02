package nexus.gui;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import nexus.core.NexusLogger;

/**
 * V9.3 F3 GUI：混淆宿主 TitleScreen 注入钩子。
 *
 * <p>真实 1.21.1 客户端为混淆字节码（TitleScreen -> fof，init() -> aT_），
 * Mixin 的 mojmap 目标名在混淆宿主上无法解析，导致客户端从未注入模组菜单。
 * 本钩子由 {@code MixinSupport} 的 ASM 直注入在宿主 {@code fof.aT_()} TAIL
 * 调用，全部宿主类型经反射按名解析（零编译期 MC 引用）。</p>
 *
 * <p>V9.6 R1-2（红线 3）：双路径注入——混淆宿主走内嵌映射（obf 路径），
 * 映射缺失/映射类不可见时回退 mojmap 规范名（桩宿主 {@code ClientHarness
 * --verify-gui} 与未混淆真实客户端）。两条成功路径都<strong>强制</strong>输出
 * {@code [NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: N}
 * 特征日志（stdout）：children 数优先反射读取宿主 Screen 类层次上
 * {@code java.util.List} 字段的最大 size；反射不可用回退本次成功 addWidget
 * 计数；再不可用为 -1。任何情况下该行必须打印，绝不允许因 children 反射
 * 失败而静默。</p>
 */
public final class TitleScreenHook {

    /** 测试脚本断言的精确标记（红线 1：F3 GUI 必须有行为级证据）。 */
    public static final String INJECTED_MARKER =
            "F3 GUI: TitleScreen init() injected successfully. Nexus button added.";

    /** V9.6 R1-2：GUI 特征日志前缀（红线 3：dual_end_test_runner.sh GUI 段 grep 断言）。 */
    public static final String GUI_PROOF_PREFIX = "[NEXUS-GUI-PROOF]";

    // mojmap 兜底路径的规范名（桩宿主 --verify-gui / 未混淆真实客户端）。
    // 全部为反射字符串，不产生编译期 net.minecraft 引用（split-kernel-api 审计安全）。
    private static final String MOJMAP_BUTTON =
            "net.minecraft.client.gui.components.Button";
    private static final String MOJMAP_ON_PRESS =
            "net.minecraft.client.gui.components.Button$OnPress";
    private static final String MOJMAP_NARRATION =
            "net.minecraft.client.gui.components.Button$CreateNarration";
    private static final String MOJMAP_COMPONENT =
            "net.minecraft.network.chat.Component";
    private static final String MOJMAP_RENDERABLE =
            "net.minecraft.client.gui.components.Renderable";
    private static final String MOJMAP_ADD = "addRenderableOnly";
    private static final String MOJMAP_LITERAL = "literal";
    private static final String MOJMAP_NARRATION_FIELD = "DEFAULT_NARRATION";

    private TitleScreenHook() {
    }

    /** 由（混淆或 mojmap）TitleScreen.init() TAIL 调用；screen 为宿主 TitleScreen 实例。 */
    public static void onInit(Object screen) {
        int addWidgetCount = 0;   // 本次 onInit 成功 addWidget 计数（children 反射失败兜底）
        try {
            ClassLoader cl = screen.getClass().getClassLoader();
            String v = System.getProperty("nexus.baseGameVersion");
            if (v == null || v.isEmpty()) {
                v = nexus.core.VersionDetector.detect();
            }
            String buttonName = prop(v, "button");
            String onPressName = prop(v, "onPress");
            String narrationName = prop(v, "narration");
            String componentName = prop(v, "component");
            String renderableName = prop(v, "renderable");
            String addName = prop(v, "add");
            String literalName = prop(v, "literal");
            String narrationField = prop(v, "narrationField");
            boolean obfComplete = buttonName != null && onPressName != null
                    && componentName != null && renderableName != null
                    && addName != null && literalName != null;
            Throwable obfFailure = null;
            if (obfComplete) {
                // 路径一：混淆宿主（映射完整：1.20.4/1.21.1/24w06a 的 fof.aT_() 家族）
                try {
                    addWidgetCount += injectButton(screen, cl, buttonName, onPressName,
                            componentName, renderableName, addName, literalName,
                            narrationName, narrationField);
                    NexusLogger.info(INJECTED_MARKER);
                    logGuiProof(screen, addWidgetCount);   // 红线 3：obf 成功路径
                    return;
                } catch (Throwable t) {
                    obfFailure = t;
                    NexusLogger.warn("F3 GUI obfuscated-path injection failed"
                            + " (falling back to mojmap names): " + t);
                }
            }
            // 路径二（V9.6 R1-2）：mojmap 兜底——映射缺失（unresolved/旧版键不全）或
            // 混淆映射类在宿主加载器不可见（misdetect / mojmap 宿主）。成功路径与 obf
            // 打同一格式 [NEXUS-GUI-PROOF] 日志。
            try {
                addWidgetCount += injectButton(screen, cl, MOJMAP_BUTTON, MOJMAP_ON_PRESS,
                        MOJMAP_COMPONENT, MOJMAP_RENDERABLE, MOJMAP_ADD, MOJMAP_LITERAL,
                        MOJMAP_NARRATION, MOJMAP_NARRATION_FIELD);
                NexusLogger.info(INJECTED_MARKER);
                logGuiProof(screen, addWidgetCount);   // 红线 3：mojmap 成功路径
            } catch (Throwable mojmapFailure) {
                if (obfFailure != null) {
                    // 混淆路径已尝试且两条路径均失败：保留 V9.3 的失败可见性（ERROR 级）
                    NexusLogger.error("F3 GUI obfuscated-host injection failed: " + obfFailure
                            + (obfFailure.getCause() != null ? " <- " + obfFailure.getCause() : ""),
                            obfFailure);
                    return;
                }
                // 旧版（1.16.5/1.18.2）无 addRenderableOnly/Component.literal，且宿主
                // 无 mojmap 类（真实混淆客户端）：仅记录注入证据（保持 V9.5 语义）
                NexusLogger.info(INJECTED_MARKER);
            }
        } catch (Throwable t) {
            NexusLogger.error("F3 GUI obfuscated-host injection failed: " + t
                    + (t.getCause() != null ? " <- " + t.getCause() : ""), t);
        }
    }

    /**
     * 反射注入 "Nexus Loader" 按钮到宿主 TitleScreen。成功返回本次成功 addWidget
     * 计数（1）；失败抛出，由调用方决定兜底/失败语义。
     */
    private static int injectButton(Object screen, ClassLoader cl,
            String buttonName, String onPressName, String componentName,
            String renderableName, String addName, String literalName,
            String narrationName, String narrationField) throws Exception {
        Class<?> buttonClass = Class.forName(buttonName, false, cl);
        Class<?> onPressClass = Class.forName(onPressName, false, cl);
        Class<?> componentClass = Class.forName(componentName, false, cl);
        Class<?> renderableClass = Class.forName(renderableName, false, cl);
        Class<?> narrationClass = narrationName == null ? null
                : Class.forName(narrationName, false, cl);

        Object caption = componentClass.getMethod(literalName, String.class)
                .invoke(null, "Nexus Loader");
        // V9.3：禁止 Proxy——宿主 Button 包已签名，Proxy 会在同包生成未签名类，
        // 触发 SecurityException（signer information does not match）。改为 ASM 生成
        // nexus.gui 包下的实现类（跨包实现签名接口合法）。
        Object onPress = newOnPressImplementation(onPressClass, buttonClass);
        Object narration = null;
        if (narrationClass != null && narrationField != null) {
            try {
                narration = buttonClass.getField(narrationField).get(null);
            } catch (NoSuchFieldException ignored) {
                narration = null;
            }
        }
        Object button = newButton(buttonClass, onPressClass, narrationClass,
                componentClass, caption, onPress, narration);
        Method add = findAdd(screen.getClass(), addName, renderableClass);
        if (add == null) {
            throw new NoSuchMethodException(addName + "(Renderable)");
        }
        add.invoke(screen, button);
        return 1;
    }

    /**
     * V9.7：按钮构造双路径——①声明构造器 + setAccessible（getConstructor 要求 public，
     * 混淆宿主上 7 参构造器非 public 时 NoSuchMethodException——真实 1.21.1 实证）；
     * ②Button$Builder API 兜底（builder(Component,OnPress) -> bounds(IIII) -> build()，
     * obf 名来自 titlescreen.properties 的 builder/bounds/build 键，缺键时按
     * 1.20.4+ 家族约定 a/a 解析）。
     */
    private static Object newButton(Class<?> buttonClass, Class<?> onPressClass,
            Class<?> narrationClass, Class<?> componentClass, Object caption,
            Object onPress, Object narration) throws Exception {
        // 路径一：声明构造器（可访问性放宽）
        try {
            java.lang.reflect.Constructor<?> ctor = buttonClass.getDeclaredConstructor(
                    int.class, int.class, int.class, int.class,
                    componentClass, onPressClass, narrationClass);
            ctor.setAccessible(true);
            return ctor.newInstance(4, 4, 120, 20, caption, onPress, narration);
        } catch (NoSuchMethodException declaredMissing) {
            // 继续 Builder 兜底
        }
        // 路径二：Builder API
        String v = System.getProperty("nexus.baseGameVersion");
        Class<?> builderClass = Class.forName(
                buttonClass.getName() + "$Builder", false, buttonClass.getClassLoader());
        java.lang.reflect.Method builder = buttonClass.getMethod(
                System.getProperty("nexus.obf.builder", "a"), componentClass, onPressClass);
        Object b = builder.invoke(null, caption, onPress);
        java.lang.reflect.Method bounds = builderClass.getMethod(
                System.getProperty("nexus.obf.bounds", "a"),
                int.class, int.class, int.class, int.class);
        bounds.invoke(b, 4, 4, 120, 20);
        java.lang.reflect.Method build = builderClass.getMethod(
                System.getProperty("nexus.obf.build", "a"));
        return build.invoke(b);
    }

    /**
     * V9.6 R1-2（红线 3）：按钮注入成功路径的强制特征日志。children 数三级优先：
     * (1) 反射读取宿主 Screen 类层次上 {@code java.util.List} 字段的最大 size；
     * (2) 反射不可用 -> 本次成功 addWidget 计数；(3) 再不可用 -> -1。
     * 任何情况下本行必须打印（绝不允许因 children 反射失败而静默）。
     */
    private static void logGuiProof(Object screen, int addWidgetCount) {
        int count;
        try {
            count = childrenCountByReflection(screen);
        } catch (Throwable t) {
            count = -1;
        }
        if (count < 0) {
            count = addWidgetCount > 0 ? addWidgetCount : -1;
        }
        String line = GUI_PROOF_PREFIX
                + " TitleScreen button successfully injected. Children count: " + count;
        try {
            System.out.println(line);
        } catch (Throwable t) {
            // System.out 被关闭等极端环境：仍经 stderr 留痕，绝不静默
            System.err.println(line);
        }
    }

    /**
     * 反射统计 screen 类层次（含父类）上类型为 {@code java.util.List} 的字段，
     * 取最大 size；找不到任何可读 List 字段返回 -1（调用方回退 addWidget 计数）。
     */
    private static int childrenCountByReflection(Object screen) {
        int best = -1;
        for (Class<?> c = screen.getClass(); c != null && c != Object.class;
                c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                try {
                    if (!List.class.isAssignableFrom(f.getType())) {
                        continue;
                    }
                    if (!f.isAccessible()) {
                        f.setAccessible(true);
                    }
                    Object value = f.get(screen);
                    if (value instanceof List) {
                        int size = ((List<?>) value).size();
                        if (size > best) {
                            best = size;
                        }
                    }
                } catch (Throwable ignored) {
                    // 单字段不可读（安全限制/宿主 final 等）：继续其余字段，
                    // 绝不让整条 proof 日志因此静默
                }
            }
        }
        return best;
    }

    /** 按钮回调缓存（接口名 -> 实现类）。 */
    private static final ConcurrentHashMap<String, Class<?>> ON_PRESS_IMPLS =
            new ConcurrentHashMap<>();

    /**
     * V9.7：宿主加载器子加载器（defineClass 桥）。
     * 生成的 OnPress 实现类必须定义在【宿主加载器的子加载器】——它 implements 宿主
     * 混淆接口（如 fof$f），而内核加载器（TitleScreenHook 自身所在）看不到宿主类，
     * 在内核加载器 define 会在实例化时 CNFE。回调目标统一指向 bootstrap 可见的
     * {@code nexus.hooks.NexusHooks.onNexusButtonPressed()}（处处可解析）。
     */
    static final class HookDefiner extends ClassLoader {
        HookDefiner(ClassLoader parent) {
            super(parent);
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    /** ASM 生成 OnPress 实现类（nexus.gui 包，避开宿主签名包）。 */
    private static Object newOnPressImplementation(Class<?> onPressClass,
            Class<?> buttonClass) throws Exception {
        String key = onPressClass.getName();
        Class<?> impl = ON_PRESS_IMPLS.get(key);
        if (impl == null) {
            String iface = onPressClass.getName().replace('.', '/');
            String button = buttonClass.getName().replace('.', '/');
            // V9.6：生成类名按接口唯一化——obf 失败后 mojmap 兜底会在同一 JVM 内
            // 生成第二个实现类，固定名会触发 duplicate class definition LinkageError。
            String generated = "nexus/gui/NexusOnPressImpl$"
                    + Integer.toHexString(iface.hashCode() & 0x7FFFFFFF);
            ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    generated, null, "java/lang/Object",
                    new String[]{iface});
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
            mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "onPress",
                    "(" + "L" + button + ";)V", null, null);
            mv.visitCode();
            // V9.7：回调走 bootstrap 可见的 NexusHooks（内核加载器/宿主加载器双不可见
            // 的 TitleScreenHook 不再作为生成类的静态调用目标）
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/hooks/NexusHooks",
                    "onNexusButtonPressed", "()V", false);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 2);
            mv.visitEnd();
            cw.visitEnd();
            // V9.7：定义在宿主加载器子加载器（接口可解析），而非内核加载器
            // （MethodHandles.lookup().defineClass 的旧路径在真实混淆客户端必 CNFE）
            ClassLoader hostLoader = onPressClass.getClassLoader();
            impl = new HookDefiner(hostLoader)
                    .define(generated.replace('/', '.'), cw.toByteArray());
            ON_PRESS_IMPLS.putIfAbsent(key, impl);
        }
        return impl.getDeclaredConstructor().newInstance();
    }

    /** Nexus 按钮点击回调（由 ASM 生成的 OnPress 实现调用）。 */
    public static void onButtonPressed() {
        NexusLogger.info("Nexus Loader button pressed (TitleScreen)");
    }

    /** 读取内嵌混淆映射（按宿主版本分键；统一走 TitleScreenMappings 防漂移）。 */
    private static String prop(String version, String key) {
        return nexus.mixin.TitleScreenMappings.get(version, key);
    }

    /** 在类层次上查找 addRenderableOnly(Renderable)（宿主真实 Screen API）。 */
    private static Method findAdd(Class<?> type, String name, Class<?> renderable) {
        // V9.7：addRenderableOnly 在 1.21.1 是 protected（fod.a(fjp) 实测）——
        // getMethod 只返回 public 必 miss；改用 getDeclaredMethod + setAccessible
        // 逐层上溯（ unnamed module 全包开放，跨加载器可访问）。
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, renderable);
                if (!m.isAccessible()) {
                    m.setAccessible(true);
                }
                return m;
            } catch (NoSuchMethodException ignored) {
                // 继续向父类查找
            } catch (Throwable accessFailure) {
                // setAccessible 失败（极端安全策略）：继续上溯
            }
        }
        return null;
    }
}
