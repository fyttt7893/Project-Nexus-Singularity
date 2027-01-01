package nexus.scan;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import nexus.core.ModArtifact;

/**
 * ASM 静态内省器（承袭 ModLauncher ClassTransformer 的 ClassReader/ClassNode 处理模式，
 * 见 nexus-design-reference.md §3）。
 *
 * 对 jar 内每个 class 以 SKIP_CODE|SKIP_DEBUG 遍历：
 *  - 统计类总数
 *  - 收集引用的 net/minecraft.* 与 com/mojang.* 类（父子名/接口/字段描述符/方法描述符/注解描述符）
 *  - 收集 @cpw.mods.fml.common.Mod / @net.neoforged.fml.common.Mod 标注类（Forge 入口探测依据）
 *
 * <p><b>R8-5（C 簇 aeronautics 槽）：bundled jar-in-jar @Mod 扫描深度段。</b>
 * 真实案例 create-aeronautics-bundled-1.21.1-1.3.3.jar：外层为 lowcodefml 壳
 * （mods.toml 声明 aeronautics_bundled、0 个 class），@Mod 实体位于内层
 * META-INF/jarjar/dev.eriksonn.aeronautics.aeronautics-neoforge-1.21.1-1.3.3.jar
 * 的 dev/eriksonn/aeronautics/neoforge/AeronauticsNeoForge（R01 实栈
 * “no @Mod annotated class found (mods.toml parsed, but no entry class)” 根因）。
 * 本类在外层扫描 0 个 @Mod 时下钻一级 jarjar 内嵌 jar（真实 FML jar-in-jar 语义：
 * 内嵌 jar 即独立 mod）；外层已有 @Mod 的常规 mod 不受影响（外层优先、行为不变）。
 * <p><b>R9-4（C 簇 aeronautics 二阶）：内嵌 mod 依赖声明可见性。</b>
 * 外层壳 toml 仅声明 neoforge/minecraft（lowcodefml 壳不重复内嵌 mod 的依赖），
 * 真实依赖（create/sable/simulated/jei）仅存于内层 jar 的 META-INF/
 * {neoforge.,}mods.toml（chaos2 R01 实栈：AeronauticsNeoForge 构造链
 * NCDFE com/simibubi/create/... —— modDependencies 只读外层 → create 永不挂舱）。
 * 故下钻时同步捕获内层 mods.toml 原始字节（{@link Stats#bundledModTomls}），
 * 由 ModScanner 统一解析合并（本类只读不改——ASM 层不解析 TOML）。
 */
public final class JarIntrospector {

    /** Forge 两代 + 现代包名的 @Mod / @Mod.EventBusSubscriber 注解 JVM 描述符（v3 生态补全：1.12- 为 cpw.mods，1.13+ 为 net.minecraftforge）。
     *  R4-5（R3-8 REQUEST #3）：NeoForge 1.20.5+/1.21 将嵌套 @Mod.EventBusSubscriber 提升
     *  为顶级 FQN {@code net.neoforged.fml.common.EventBusSubscriber}（1.21.1 语料已全部迁移）——
     *  补顶级注解描述符识别，旧 Mod$ 形态保留兼容。 */
    private static final String FORGE_MOD_DESC = "Lcpw/mods/fml/common/Mod;";
    private static final String MODERN_FORGE_MOD_DESC = "Lnet/minecraftforge/fml/common/Mod;";
    private static final String NEOFORGE_MOD_DESC = "Lnet/neoforged/fml/common/Mod;";
    private static final String FORGE_EBUS_DESC = "Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;";
    private static final String NEOFORGE_EBUS_DESC = "Lnet/neoforged/fml/common/Mod$EventBusSubscriber;";
    /** NeoForge 1.20.5+ 顶级形态（不再嵌套于 Mod）。 */
    private static final String NEOFORGE_EBUS_DESC_TOP = "Lnet/neoforged/fml/common/EventBusSubscriber;";

    public static final class Stats {
        public int classCount;
        public final Set<String> minecraftRefs = new LinkedHashSet<>();
        public final List<String> modAnnotatedClasses = new ArrayList<>();
        public final List<String> eventBusSubscriberClasses = new ArrayList<>();
        /** R9-4：内嵌 jar 的 META-INF/{neoforge.,}mods.toml 原始字节（下钻时捕获，
         * 顺序=内嵌 jar 外层条目序；由 ModScanner 解析 dependencies 并入
         * modDependencies——DependencyMount 按此挂载跨槽依赖 jar）。 */
        public final List<byte[]> bundledModTomls = new ArrayList<>();

        void addRef(String internalName) {
            if (internalName != null
                    && (internalName.startsWith("net/minecraft") || internalName.startsWith("com/mojang"))) {
                minecraftRefs.add(internalName.replace('/', '.'));
            }
        }

        void scanDescriptor(String desc) {
            if (desc == null) {
                return;
            }
            int i = 0;
            while (i < desc.length()) {
                char c = desc.charAt(i);
                if (c == 'L') {
                    int end = desc.indexOf(';', i);
                    if (end < 0) {
                        return;
                    }
                    addRef(desc.substring(i + 1, end));
                    i = end + 1;
                } else {
                    i++;
                }
            }
        }
    }

    private JarIntrospector() {
    }

    /** 内省一个 jar；非致命：任何解析异常只影响统计，不抛出（统计缺失不影响分流决策）。 */
    public static Stats introspect(Path jar) {
        Stats stats = new Stats();
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) {
                    continue;
                }
                byte[] bytes = readAll(jf.getInputStream(entry));
                if (bytes == null) {
                    continue;
                }
                scanClassBytes(bytes, stats);
            }
            // R8-5：外层 0 个 @Mod → 下钻 bundled jar-in-jar 内嵌 jar（深度 1）。
            // 真实 FML 语义：内嵌 jar 是独立 mod（aeronautics_bundled 壳内
            // aeronautics/offroad/simulated 三 mod）；扫描顺序=外层条目序，首个
            // @Mod 即外层 mods.toml 语义下最自然的主 entry（aeronautics 内
            // AeronauticsNeoForge 先于 *Client——zip 条目序实证）。
            if (stats.modAnnotatedClasses.isEmpty()) {
                scanBundledJarJar(jf, stats);
            }
        } catch (IOException ignored) {
            // 打不开的 jar：返回空统计，ModScanner 侧会标 UNREADABLE
        }
        return stats;
    }

    /**
     * R8-5：扫描外层 jar 内 META-INF/jarjar/ 下全部内嵌 jar（深度 1，不再递归——
     * 真实 jarjar 语料无二层嵌套；JarJarExtractor 负责装载期提取入 bay，本段只
     * 负责扫描期 @Mod entry 定位）。类数/mc 引用/@Mod/@EventBusSubscriber 同并入
     * 同一 Stats（SCAN 行 classes/mcrefs 反映 bundled 真实体量）。
     */
    private static void scanBundledJarJar(JarFile jf, Stats stats) {
        Enumeration<JarEntry> entries = jf.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!name.startsWith("META-INF/jarjar/") || !name.endsWith(".jar")) {
                continue;
            }
            try (java.util.jar.JarInputStream inner =
                    new java.util.jar.JarInputStream(jf.getInputStream(entry))) {
                java.util.jar.JarEntry innerEntry;
                while ((innerEntry = inner.getNextJarEntry()) != null) {
                    if (innerEntry.isDirectory()) {
                        continue;
                    }
                    // R9-4：内嵌 mod 依赖声明捕获（字节原样——解析归 ModScanner）。
                    if ("META-INF/neoforge.mods.toml".equals(innerEntry.getName())
                            || "META-INF/mods.toml".equals(innerEntry.getName())) {
                        byte[] toml = readAll(inner);
                        if (toml != null) {
                            stats.bundledModTomls.add(toml);
                        }
                        continue;
                    }
                    if (!innerEntry.getName().endsWith(".class")) {
                        continue;
                    }
                    byte[] bytes = readAll(inner);
                    if (bytes == null) {
                        continue;
                    }
                    scanClassBytes(bytes, stats);
                }
            } catch (IOException | RuntimeException ignored) {
                // 单个内嵌 jar 损坏：跳过（不阻断其余内嵌 jar 与外层统计）
            }
        }
    }

    /** 单个 class 的 ASM 内省（R8-5 从外层循环体提炼；外层/内嵌 jar 共用同一路径）。 */
    private static void scanClassBytes(byte[] bytes, Stats stats) {
        try {
            ClassReader reader = new ClassReader(bytes);
            final String className = reader.getClassName();
            stats.classCount++;
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String signature,
                        String superName, String[] interfaces) {
                    stats.addRef(superName);
                    if (interfaces != null) {
                        for (String i : interfaces) {
                            stats.addRef(i);
                        }
                    }
                }

                @Override
                public org.objectweb.asm.AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (FORGE_MOD_DESC.equals(descriptor) || MODERN_FORGE_MOD_DESC.equals(descriptor)
                            || NEOFORGE_MOD_DESC.equals(descriptor)) {
                        stats.modAnnotatedClasses.add(className.replace('/', '.'));
                    }
                    if (FORGE_EBUS_DESC.equals(descriptor) || NEOFORGE_EBUS_DESC.equals(descriptor)
                            || NEOFORGE_EBUS_DESC_TOP.equals(descriptor)) {
                        stats.eventBusSubscriberClasses.add(className.replace('/', '.'));
                    }
                    stats.scanDescriptor(descriptor);
                    return null;
                }

                @Override
                public FieldVisitor visitField(int access, String name, String descriptor,
                        String signature, Object value) {
                    stats.scanDescriptor(descriptor);
                    stats.scanDescriptor(signature);
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                        String signature, String[] exceptions) {
                    stats.scanDescriptor(descriptor);
                    stats.scanDescriptor(signature);
                    if (exceptions != null) {
                        for (String ex : exceptions) {
                            stats.addRef(ex);
                        }
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
        } catch (RuntimeException ignored) {
            // 个别畸形类（或过新 class 版本）跳过，不影响整体统计
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** 将内省结果合并进 artifact 构建器。 */
    static void mergeInto(ModArtifact.Builder builder, Stats stats) {
        builder.classCount = stats.classCount;
        builder.minecraftRefs = new ArrayList<>(stats.minecraftRefs);
        builder.modAnnotatedClasses = new ArrayList<>(stats.modAnnotatedClasses);
        builder.eventBusSubscriberClasses = new ArrayList<>(stats.eventBusSubscriberClasses);
    }
}
