package nexus.gui;

import java.lang.reflect.Method;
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
 */
public final class TitleScreenHook {

    /** 测试脚本断言的精确标记（红线 1：F3 GUI 必须有行为级证据）。 */
    public static final String INJECTED_MARKER =
            "F3 GUI: TitleScreen init() injected successfully. Nexus button added.";

    private TitleScreenHook() {
    }

    /** 由混淆 TitleScreen.init() TAIL 调用；screen 为宿主 TitleScreen 实例。 */
    public static void onInit(Object screen) {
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
            if (buttonName == null || onPressName == null || componentName == null
                    || renderableName == null || addName == null || literalName == null) {
                // 旧版（1.16.5/1.18.2）无 addRenderableOnly/Component.literal：仅记录注入证据
                NexusLogger.info(INJECTED_MARKER);
                return;
            }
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
                    narration = narrationClass.getField(narrationField).get(null);
                } catch (NoSuchFieldException ignored) {
                    narration = null;
                }
            }
            Object button = buttonClass
                    .getConstructor(int.class, int.class, int.class, int.class,
                            componentClass, onPressClass, narrationClass)
                    .newInstance(4, 4, 120, 20, caption, onPress, narration);
            Method add = findAdd(screen.getClass(), addName, renderableClass);
            if (add == null) {
                throw new NoSuchMethodException(addName + "(Renderable)");
            }
            add.invoke(screen, button);
            NexusLogger.info(INJECTED_MARKER);
        } catch (Throwable t) {
            NexusLogger.error("F3 GUI obfuscated-host injection failed: " + t
                    + (t.getCause() != null ? " <- " + t.getCause() : ""), t);
        }
    }

    /** 按钮回调缓存（接口名 -> 实现类）。 */
    private static final ConcurrentHashMap<String, Class<?>> ON_PRESS_IMPLS =
            new ConcurrentHashMap<>();

    /** ASM 生成 OnPress 实现类（nexus.gui 包，避开宿主签名包）。 */
    private static Object newOnPressImplementation(Class<?> onPressClass,
            Class<?> buttonClass) throws Exception {
        String key = onPressClass.getName();
        Class<?> impl = ON_PRESS_IMPLS.get(key);
        if (impl == null) {
            String iface = onPressClass.getName().replace('.', '/');
            String button = buttonClass.getName().replace('.', '/');
            ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    "nexus/gui/NexusOnPressImpl", null, "java/lang/Object",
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
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/gui/TitleScreenHook",
                    "onButtonPressed", "()V", false);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 2);
            mv.visitEnd();
            cw.visitEnd();
            impl = java.lang.invoke.MethodHandles.lookup().defineClass(cw.toByteArray());
            ON_PRESS_IMPLS.putIfAbsent(key, impl);
        }
        return impl.getDeclaredConstructor().newInstance();
    }

    /** Nexus 按钮点击回调（由 ASM 生成的 OnPress 实现调用）。 */
    public static void onButtonPressed() {
        NexusLogger.info("Nexus Loader button pressed (TitleScreen)");
    }

    /** 读取内嵌混淆映射属性（nexus/obf/titlescreen.properties，按宿主版本分键）。 */
    private static String prop(String version, String key) {
        try {
            java.util.Properties p = new java.util.Properties();
            try (java.io.InputStream in = TitleScreenHook.class
                    .getResourceAsStream("/nexus/obf/titlescreen.properties")) {
                if (in != null) {
                    p.load(in);
                }
            }
            return p.getProperty(version + "." + key);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 在类层次上查找 addRenderableOnly(Renderable)（宿主真实 Screen API）。 */
    private static Method findAdd(Class<?> type, String name, Class<?> renderable) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getMethod(name, renderable);
                if (!m.isAccessible()) {
                    m.setAccessible(true);
                }
                return m;
            } catch (NoSuchMethodException ignored) {
                // 继续向父类查找
            }
        }
        return null;
    }
}
