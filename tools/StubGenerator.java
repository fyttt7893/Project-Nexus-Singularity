import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * StubGenerator v5 —— Bukkit / Forge / NeoForge 全量接口体系生成器。
 *
 * 依据（用户指令：严禁只补报错类，必须系统性生成全量 Stub/代理）：
 * 扫描全部组件 jar 的真实字节码引用面（Class/Method/Field/NEW/CAST 引用），
 * 对内核 src/ 中缺失的类自动生成描述符精确的桩实现：
 *   - 全部 invokeinterface 命中的 owner -> 接口 + default 方法体（null/0/false）
 *   - invokevirtual/NEW 命中的 owner -> 类 + 默认方法体 + 匹配构造器
 *   - GETSTATIC 命中的静态字段 -> public static 字段
 *   - Enum.valueOf/values 命中 -> 枚举（常量 = 观测到的自类型 GETSTATIC 名集合）
 *   - 方法描述符中的类型递归补全
 *   - 已有内核手写类：不覆盖，输出缺口报告（gap report）
 *
 * 输出：src/<包路径>/*.java（带 AUTO-GENERATED 头）+ build/stubgen-gaps.txt
 */
public final class StubGenerator {

    static final List<String> GENERATE_PREFIXES = List.of(
            "org/bukkit/",
            "net/minecraftforge/",
            "net/neoforged/",
            "org/quiltmc/",
            "com/destroystokyo/paper/",
            // v8：iChunUtil 家族库面（PortalGun 1.10.2/1.12.2 + Morph 1.12.2 的
            // me/ichun/mods/ichunutil/common/core/config/ConfigBase 等——旧版
            // iChunUtil 不在 Modrinth，按既有五维扫描机制从 mod 真实字节码
            // 引用面生成桩）
            "me/ichun/",
            // v9.1 修复：语料重拉后暴露的生成闭包缺口（90 编译错误根因）——
            // ① net/md_5/bungee：Bukkit/Paper 生态聊天 API（BookMeta$Spigot、
            //    Title$Builder、PaperBrigadier 等生成类引用），与 org/bukkit 同生态域
            // ② ac/grim：GrimAC 插件自身命名空间（含其 shaded 副本
            //    ac/grim/grimac/shaded/kyori/**——shaded 命名空间宿主不存在，
            //    只能由行为级生成面承接）
            "net/md_5/bungee/",
            // v9.1：Fabric API 是 mod 生态公共 API（fabric mod 的渲染/事件扩展面，
            // 如 class_1087 签名引用 fabric.api.renderer.v1.render）。fabric-loader.jar
            // 只提供 net/fabricmc/{loader,api}（SKIP 保护），fabric/api 由生成面承接
            "net/fabricmc/fabric/");

    /** MC 桥接面（最后手段兜底；宿主优先解析——见 NexusClassLoader 解析顺序）。 */
    static final List<String> BRIDGE_PREFIXES = List.of(
            "net/minecraft/",
            "com/mojang/blaze3d/",
            // v9.1 修复：Render Pearl 是 Mojang 新渲染库（1.21.5+/24w14a+ 快照引入），
            // 语料中现代 mod 的 TextureSetup/SamplerCache/RenderPipeline 引用面需要；
            // 通用 "com/mojang/" 前缀在 SKIP_PREFIXES 全族跳过，此处按 blaze3d 同级桥接豁免
            "com/mojang/renderpearl/",
            "com/mojang/math/",
            "com/mojang/bridge/",
            "cpw/mods/",
            "io/papermc/paper/");

    /** 非生成目标（宿主提供 / 真实 jar 提供 / JDK）：跳过。 */
    static final List<String> SKIP_PREFIXES = List.of(
            "java/", "javax/", "jdk/", "sun/", "com/sun/", "io/netty/", "org/slf4j/",
            "org/apache/", "com/google/", "org/jetbrains/", "org/objectweb/",
            "net/fabricmc/loader/", "net/fabricmc/api/", "com/mojang/",
            // v9.1：shaded adventure 的 platform 子域（viaversion/bukkit 适配层）——
            // 只被 GrimAC 自身引用（其 io.papermc 桥接类仅需要 adventure.text.Component），
            // 生成它只会拖进 viaversion/mongodb 等 mod 自供的可选依赖闭包
            "ac/grim/grimac/shaded/kyori/adventure/platform/", "com/mojang/", "io/papermc/lib/",
            "org/spongepowered/", "it/unimi/", "oshi/", "com/sun/jna/", "org/intellij/",
            "org/jetbrains/");

    static final String SRC = Paths.get("").toAbsolutePath().resolve("src").toString();

    /** 工具启动时已存在的手写源（内部类引用形式判定：手写外层 -> 点分内部类；生成外层 -> X$Y 顶层）。 */
    static final Set<String> PREEXISTING = new TreeSet<>();

    /** owner -> 方法签名（name+desc）集合。 */
    static final Map<String, Set<String>> methodRefs = new TreeMap<>();
    /** owner -> 接口/类判定（1=interface-only 引用，2=class 引用，3=both）。 */
    static final Map<String, Integer> kind = new TreeMap<>();
    /** owner -> 字段名 -> desc。 */
    static final Map<String, Map<String, String>> fieldRefs = new TreeMap<>();
    /** owner -> <init> 描述符集合。 */
    static final Map<String, Set<String>> ctorRefs = new TreeMap<>();
    /** owner -> 自类型静态字段名（枚举常量候选）。 */
    static final Map<String, Set<String>> selfTypedStatics = new TreeMap<>();
    /** 描述符内引用的类型（非 owner——签名递归补全用）。 */
    static final Set<String> descTypeRefs = new TreeSet<>();

    public static void main(String[] args) throws Exception {
        List<Path> jars = new ArrayList<>();
        Path comps = Paths.get(args.length > 0 ? args[0] : "data/components");
        Path fixtures = Paths.get(args.length > 1 ? args[1] : "dist/fixtures");
        addJars(comps, jars);
        addJars(fixtures, jars);
        // v6：Bukkit 插件池（LuckPerms/WorldEdit 等插件的引用面由此补全）
        addJars(Paths.get("data/plugin_recon"), jars);
        System.out.println("StubGenerator: scanning " + jars.size() + " jars");

        for (Path jar : jars) {
            scan(jar);
        }
        snapshotPreexisting();

        int generatedClasses = 0;
        int generatedInterfaces = 0;
        int generatedEnums = 0;
        int skippedExisting = 0;
        Set<String> processed = new TreeSet<>();

        // 迭代到不动点（生成签名引入新类型 -> 递归补全）
        // v9.1 修复：pass 上限 8 -> 32。语料扩到 144 jar / 92584 method-ref owner 后，
        // 深链类型（如 WorldGenContext 构造器参数 LevelChunk$UnsavedListener、
        // BindGroupLayouts 字段类型 BindGroupLayout）在 pass 8 截断未生成 -> 90+ 编译错误。
        // 循环在 todo 空时提前 break，上限提高不增加已收敛时的成本。
        for (int pass = 0; pass < 32; pass++) {
            Set<String> todo = new TreeSet<>();
            todo.addAll(methodRefs.keySet());
            todo.addAll(fieldRefs.keySet());
            todo.addAll(ctorRefs.keySet());
            todo.addAll(descTypeRefs);
            todo.addAll(forcedInterface); // v6：实现列表命中的接口（BiomeModifier 等）
            todo.removeAll(processed);
            if (todo.isEmpty()) {
                break;
            }
            for (String owner : todo) {
                processed.add(owner);
                if (!shouldGenerate(owner)) {
                    continue;
                }
                if (existsInSrc(owner)) {
                    skippedExisting++;
                    continue;
                }
                GenResult r = generate(owner);
                if (r != null) {
                    writeSource(owner, r.src);
                    switch (r.shape) {
                        case "interface" -> generatedInterfaces++;
                        case "enum" -> generatedEnums++;
                        default -> generatedClasses++;
                    }
                }
            }
        }

        System.out.println("StubGenerator: generated " + generatedClasses + " classes + "
                + generatedInterfaces + " interfaces + " + generatedEnums + " enums; "
                + skippedExisting + " already in src (kept hand-written)");
        System.out.println("StubGenerator: method-ref owners total="
                + methodRefs.size() + " field-ref owners=" + fieldRefs.size());
    }

    // ==================== 扫描 ====================

    static void snapshotPreexisting() {
        try (var walk = Files.walk(Paths.get(SRC))) {
            walk.filter(p -> p.toString().endsWith(".java")).forEach(p ->
                    PREEXISTING.add(Paths.get(SRC).relativize(p).toString()
                            .replace("\\", "/").substring(0, 0)
                            + Paths.get(SRC).relativize(p).toString().replace("\\", "/")
                            .replaceAll("\\.java$", "")));
        } catch (IOException e) {
            System.err.println("preexisting snapshot failed: " + e);
        }
    }

    static void addJars(Path dir, List<Path> out) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (var s = Files.list(dir)) {
            s.filter(p -> p.toString().endsWith(".jar")).forEach(out::add);
        } catch (IOException e) {
            System.err.println("list fail " + dir);
        }
    }

    static void scan(Path jar) {
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> es = jf.entries();
            while (es.hasMoreElements()) {
                JarEntry je = es.nextElement();
                if (!je.getName().endsWith(".class")
                        || je.getName().endsWith("module-info.class")) {
                    continue;
                }
                try (InputStream in = jf.getInputStream(je)) {
                    new ClassReader(in).accept(new RefVisitor(),
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                } catch (Exception badClass) {
                    // 单个坏类不阻断全量扫描
                }
            }
        } catch (Exception e) {
            System.err.println("scan fail " + jar.getFileName() + ": " + e);
        }
    }

    static final class RefVisitor extends ClassVisitor {
        RefVisitor() {
            super(org.objectweb.asm.Opcodes.ASM9);
        }

        /**
         * v9.1 连字符包名规范化：字节码内部名允许 '-'（如 GrimAC shade 的
         * ac/grim/grimac/shaded/packetevents-impl/**），但 Java 源码包名非法
         * （javac: ';' expected）。引用收集层单点规范化 '-' -> '_'：
         * owner / desc / 签名在入口统一映射，下游生成、描述符解析、落盘全部
         * 自洽。运行时该域类由 mod jar 自供（shade 副本随 mod 分发），桩仅为
         * 签名闭包存在，规范化不影响运行时解析。
         */
        static String norm(String s) {
            return (s == null || s.indexOf('-') < 0) ? s : s.replace('-', '_');
        }

        /**
         * v9.1 阴影命名空间过滤（污染根治）：现代插件（SkinsRestorer/Geyser 等）
         * 携带改包 API 副本，其 shaded 签名会混入 canonical 域（如 ItemMeta 的
         * hasDisplayName(Lnet/skinsrestorer/shadow/...Component;)Z），并把插件
         * 内部机器（shadow hikari→prometheus、mongodb、viaversion）无界拖进闭包。
         * 这些方法在 canonical 域内必存在干净变体（真实 API 签名），污染变体
         * 的调用方自带副本自供。规则：owner/desc/签名命中阴影标记一律不收集。
         * ca/spottedleaf/ 是 Paper fork 补丁域，同理（fork 内部，非公共 API）。
         */
        static boolean foreignInternal(String s) {
            return s != null && (s.contains("shadow/") || s.contains("shaded/")
                    || s.contains("ca/spottedleaf/"));
        }

        /**
         * v9.1 混淆视图过滤：老版本 mod（1.8-1.12 混淆名时代）按 aa/ab/q 等
         * 默认包单字母类编译，其方法描述符（Laa; 无斜杠类型）混入 canonical 域
         * （MinecraftServer.E()Laa; 等真实案例）导致生成的桩引用不存在的
         * 默认包类 aa。与 shadow 污染同理：混淆变体丢弃，mojmap/intermediary
         * 干净变体保留，调用方自带副本自供。
         */
        static final java.util.regex.Pattern OBF_TYPE =
                java.util.regex.Pattern.compile("L[\\w$]+;");

        static boolean obfuscatedView(String desc) {
            if (desc == null || desc.indexOf('L') < 0) {
                return false;
            }
            java.util.regex.Matcher m = OBF_TYPE.matcher(desc);
            while (m.find()) {
                String t = m.group();
                if (t.indexOf('/') < 0) {
                    return true;   // Lxx; 无包名类型 = 混淆视图
                }
            }
            return false;
        }

        /**
         * v6 接口形态推断修复：扫描类声明 implements X / extends X 时记录——
         * implements 列表中的类型必为接口（v5 只靠 invokeinterface 推断，
         * Patchouli BookModel implements BakedModel / architectury ExtendedSpriteSet
         * implements SpriteSet 均未命中 invokeinterface 面 -> 生成为 class ->
         * IncompatibleClassChangeError "can not implement ... it is not an interface"）。
         * v6 扫描维度补全：超类也入生成集（继承链上从未被调用的类型由此补齐）。
         */
        @Override
        public void visit(int version, int access, String name, String signature,
                String superName, String[] interfaces) {
            if (interfaces != null) {
                for (String i : interfaces) {
                    i = norm(i);
                    if (!"java/lang/Object".equals(i) && !i.startsWith("[")
                            && !foreignInternal(i)) {
                        forcedInterface.add(i);
                    }
                }
            }
            superName = norm(superName);
            if (superName != null && !"java/lang/Object".equals(superName)
                    && !superName.startsWith("java/") && !foreignInternal(superName)) {
                markKind(superName, 2);
            }
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String d, String sig,
                String[] exceptions) {
            // v6 扫描维度补全：扫描类自身方法的参数/返回类型入生成集（方法签名引用但
            // 从未被调用的类型—— FMLLoadCompleteEvent/PlayerLoginEvent 等事件面）。
            d = norm(d);
            sig = norm(sig);
            if (d != null && !foreignInternal(d) && !obfuscatedView(d)) {
                collectDescTypes(d);
            }
            if (sig != null && !foreignInternal(sig)) {
                // v6 修复：泛型签名只取 L...; 形式（类型变量 TT;/通配符 * 不入引用面——
                // 朴素 replace 产生过 "TT"/"*" 垃圾名）
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("L[\\w/$]+;").matcher(sig);
                while (m.find()) {
                    String t = m.group();
                    descTypeRefs.add(t.substring(1, t.length() - 1));
                }
            }
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitMethodInsn(int opcode, String owner, String mname,
                        String desc, boolean itf) {
                    owner = norm(owner);
                    desc = norm(desc);
                    if (foreignInternal(owner) || foreignInternal(desc) || obfuscatedView(desc)) {
                        return;
                    }
                    if ("java/lang/Object".equals(owner) || owner.startsWith("[")) {
                        return;
                    }
                    if (mname.equals("<init>")) {
                        ctorRefs.computeIfAbsent(owner, k -> new TreeSet<>()).add(desc);
                        markKind(owner, 2);
                        return;
                    }
                    methodRefs.computeIfAbsent(owner, k -> new TreeSet<>())
                            .add(mname + desc);
                    markKind(owner, opcode == Opcodes.INVOKEINTERFACE ? 1 : 2);
                }

                @Override
                public void visitLdcInsn(Object value) {
                    // v6 扫描维度补全：类字面量（X.class LDC——LuckPerms
                    // registerEvent(PlayerLoginEvent.class, ...) 引用由此捕获）
                    if (value instanceof org.objectweb.asm.Type) {
                        org.objectweb.asm.Type t = (org.objectweb.asm.Type) value;
                        if (t.getSort() == org.objectweb.asm.Type.OBJECT) {
                            String in = norm(t.getInternalName());
                            if (in.indexOf('/') > 0 && !foreignInternal(in)) {
                                descTypeRefs.add(in);
                                markKind(in, 2);
                            }
                        }
                    }
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String fname,
                        String desc) {
                    owner = norm(owner);
                    desc = norm(desc);
                    if (foreignInternal(owner) || foreignInternal(desc) || obfuscatedView(desc)) {
                        return;
                    }
                    if (opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC) {
                        fieldRefs.computeIfAbsent(owner, k -> new LinkedHashMap<>())
                                .putIfAbsent(fname, desc);
                        if (desc.equals("L" + owner + ";")) {
                            selfTypedStatics.computeIfAbsent(owner, k -> new TreeSet<>())
                                    .add(fname);
                        }
                    }
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    type = norm(type);
                    if (!foreignInternal(type)) {
                        markKind(type, 2);
                    }
                }
            };
        }
    }

    static void markKind(String owner, int code) {
        kind.merge(owner, code, (a, b) -> a.equals(b) ? a : 3);
    }

    /** v6：扫描类 implements 列表命中的类型（必为接口）。 */
    static final java.util.Set<String> forcedInterface =
            java.util.Collections.synchronizedSortedSet(new java.util.TreeSet<>());

    // ==================== 判定 ====================

    static boolean shouldGenerate(String internalName) {
        if (internalName.indexOf('/') < 0) {
            return false;
        }
        // 桥接面（net/minecraft / blaze3d）：生成面签名引用的 MC 兜底类
        for (String bp : BRIDGE_PREFIXES) {
            if (internalName.startsWith(bp)) {
                return true;
            }
        }
        for (String skip : SKIP_PREFIXES) {
            if (internalName.startsWith(skip)) {
                return false;
            }
        }
        for (String p : GENERATE_PREFIXES) {
            if (internalName.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    static final java.util.Set<String> JAVA_KEYWORDS = java.util.Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch",
            "char", "class", "const", "continue", "default", "do", "double",
            "else", "enum", "extends", "final", "finally", "float", "for", "goto",
            "if", "implements", "import", "instanceof", "int", "interface", "long",
            "native", "new", "package", "private", "protected", "public", "return",
            "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while",
            "true", "false", "null", "record", "var", "yield", "sealed", "permits");

    /** Object final 方法（生成会与 javac 冲突：无法覆盖/隐藏）。 */
    static final java.util.Set<String> OBJECT_FINAL = java.util.Set.of(
            "getClass", "wait", "notify", "notifyAll", "clone", "finalize", "registerNatives",
            // Enum final 方法（枚举形态生成时不可显式声明）
            "name", "ordinal", "equals", "hashCode", "compareTo");

    /** Object 公共（非 final）方法：接口形态下只能出抽象声明（JLS 9.4.4：default
     *  方法覆写 Object 公共成员是编译错误；抽象声明合法——类实现时自然继承或覆写）。 */
    static final java.util.Set<String> OBJECT_PUBLIC = java.util.Set.of(
            "toString", "hashCode", "equals");

    static boolean existsInSrc(String internalName) {
        if (Files.isRegularFile(Paths.get(SRC, internalName + ".java").normalize())) {
            return true;
        }
        // v9.1 修复（PREEXISTING 污染）：旧逻辑"外层在 PREEXISTING 即视为已提供"——
        // 但 snapshotPreexisting 在工具启动时快照 src 全部 .java（含此前运行生成的
        // 文件），迭代重生成时生成外层混入 PREEXISTING，其 X$Y 伴生被误判已提供
        // （IFluidHandler$FluidAction / CustomPacketPayload$TypeAndCodec 真实案例：
        // 外层存在但不声明嵌套 -> 点分引用无解析 -> 26 个 cannot find symbol）。
        // 改为按外层文件【实际内容】判定：真实声明嵌套成员 -> 点分形式可解析 ->
        // 视为已提供；未声明（无论手写还是生成外层）-> 必须生成顶层 X$Y 伴生。
        int dollar = internalName.indexOf('$');
        while (dollar > 0) {
            if (StubGeneratorHelper.hasNestedDeclaration(internalName)) {
                return true;
            }
            dollar = internalName.indexOf('$', dollar + 1);
        }
        return false;
    }

    // ==================== 生成 ====================

    record GenResult(String src, String shape) {
    }

    static GenResult generate(String internalName) {
        Set<String> methods = methodRefs.getOrDefault(internalName, Set.of());
        Map<String, String> fields = fieldRefs.getOrDefault(internalName, Map.of());
        Set<String> ctors = ctorRefs.getOrDefault(internalName, Set.of());
        Set<String> enumCands = selfTypedStatics.getOrDefault(internalName, Set.of());

        boolean enumSigns = methods.stream().anyMatch(k ->
                k.startsWith("values()") || k.startsWith("valueOf(Ljava/lang/String;)"));
        boolean isEnum = enumSigns && !enumCands.isEmpty();

        Integer k = kind.get(internalName);
        // v6：implements 列表命中优先于 opcode 推断（接口形态不可降级）
        boolean forced = forcedInterface.contains(internalName);
        boolean asInterface = !isEnum && (forced || (k != null && k == 1))
                && ctors.isEmpty();

        String fqcn = internalName.replace('/', '.');
        String pkg = fqcn.contains(".") ? fqcn.substring(0, fqcn.lastIndexOf('.')) : "";
        String simple = fqcn.substring(fqcn.lastIndexOf('.') + 1);

        StringBuilder sb = new StringBuilder();
        sb.append("// v5 AUTO-GENERATED by StubGenerator —— 全量接口体系（生成自 64 组件真实字节码引用面）\n");
        sb.append("// 判定: ").append(isEnum ? "enum" : asInterface ? "interface" : "class")
                .append(" (kind=").append(k).append(", ctors=").append(ctors.size())
                .append(", methods=").append(methods.size()).append(", fields=")
                .append(fields.size()).append(")\n");
        if (!pkg.isEmpty()) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        if (isEnum) {
            sb.append("public enum ").append(simple).append(" {\n");
            List<String> consts = new ArrayList<>(enumCands);
            for (int i = 0; i < consts.size(); i++) {
                sb.append("    ").append(javaIdentifier(consts.get(i)))
                        .append(i < consts.size() - 1 ? ",\n" : ";\n");
            }
            sb.append('\n');
        } else if (asInterface) {
            sb.append("public interface ").append(simple).append(" {\n");
        } else {
            sb.append("public class ").append(simple).append(" {\n");
        }

        // 静态字段（非枚举；接口字段隐式 final 必须显式初始化）
        if (!isEnum && !fields.isEmpty()) {
            sb.append('\n');
            for (Map.Entry<String, String> f : new TreeMap<>(fields).entrySet()) {
                collectDescTypes(f.getValue());
                String fname = javaIdentifier(f.getKey());
                String type = javaType(f.getValue());
                if (type == null) {
                    continue;
                }
                if (f.getValue().length() == 1) {
                    sb.append("    public static ").append(type).append(' ').append(fname)
                            .append(defaultPrimitive(f.getValue())).append(";\n");
                } else {
                    sb.append("    public static ").append(type).append(' ').append(fname)
                            .append(" = null;\n");
                }
            }
        }

        // 构造器（类形态）
        if (!isEnum && !asInterface) {
            boolean hasNoArg = ctors.contains("()V");
            for (String d : ctors) {
                collectDescTypes(d);
                List<String> params = paramsOf(d);
                if (params == null) {
                    continue;
                }
                sb.append("\n    public ").append(simple).append('(')
                        .append(String.join(", ", params)).append(") {\n");
                sb.append("        // generated ctor（宿主对象不透明持有）\n    }\n");
            }
            if (!hasNoArg && !ctors.isEmpty()) {
                // 补无参构造（字段初始化等内部用途）
                sb.append("\n    public ").append(simple).append("() {\n    }\n");
            }
        }

        // 方法（名称 + 参数擦除去重：不同 desc 映射到相同 Java 签名时取首个）
        Set<String> seenSignatures = new TreeSet<>();
        for (String key : new TreeSet<>(methods)) {
            int paren = key.indexOf('(');
            if (paren < 0) {
                continue;
            }
            String name = key.substring(0, paren);
            String desc = key.substring(paren);
            collectDescTypes(desc);
            String ret = retOf(desc);
            List<String> params = paramsOf(desc);
            if (ret == null || params == null) {
                continue;
            }
            StringBuilder erasureKey = new StringBuilder(javaMethodName(name)).append('(');
            for (String p : params) {
                int sp = p.lastIndexOf(' ');
                erasureKey.append(sp > 0 ? p.substring(0, sp) : p).append(',');
            }
            erasureKey.append(')');
            if (!seenSignatures.add(erasureKey.toString())) {
                continue;
            }
            if (isEnum && (name.equals("values") || name.equals("valueOf"))) {
                continue;
            }
            if (OBJECT_FINAL.contains(name)) {
                continue;
            }
            // v9.1 修复：接口 default 方法不得覆写 Object 公共方法（JLS 9.4.4——
            // javac: "default method toString in interface Key overrides a member
            // of java.lang.Object"）。toString/hashCode/equals 在接口形态下出抽象声明。
            boolean abstractObjMethod = asInterface && OBJECT_PUBLIC.contains(name);
            sb.append('\n');
            if (abstractObjMethod) {
                sb.append("    ").append(ret).append(' ').append(javaMethodName(name))
                        .append('(').append(String.join(", ", params)).append(");\n");
                continue;
            }
            sb.append(asInterface ? "    default " : "    public ");
            sb.append(ret).append(' ').append(javaMethodName(name)).append('(')
                    .append(String.join(", ", params)).append(") {\n");
            if (!"void".equals(ret)) {
                sb.append("        return ").append(defaultReturn(ret)).append(";\n");
            }
            sb.append("    }\n");
        }

        sb.append("}\n");
        String shape = isEnum ? "enum" : asInterface ? "interface" : "class";
        return new GenResult(sb.toString(), shape);
    }

    static void writeSource(String internalName, String src) {
        Path p = Paths.get(SRC, internalName + ".java").normalize();
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, src, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("write fail " + p + ": " + e);
        }
    }

    // ==================== 描述符工具 ====================

    static String defaultReturn(String type) {
        switch (type) {
            case "void": return "";
            case "boolean": return "false";
            case "int": case "short": case "byte": return "0";
            case "long": return "0L";
            case "float": return "0.0f";
            case "double": return "0.0d";
            case "char": return "(char) 0";
            default: return "null";
        }
    }

    static String defaultPrimitive(String d) {
        switch (d) {
            case "Z": return " = false";
            case "B": case "C": case "S": case "I": return " = 0";
            case "J": return " = 0L";
            case "F": return " = 0.0f";
            case "D": return " = 0.0d";
            default: return "";
        }
    }

    static void collectDescTypes(String desc) {
        // 全部 L 类型（参数 + 返回）收进 descTypeRefs（签名递归补全）
        int i = 0;
        while (i < desc.length()) {
            char c = desc.charAt(i);
            if (c == 'L') {
                int semi = desc.indexOf(';', i);
                if (semi < 0) {
                    return;
                }
                descTypeRefs.add(desc.substring(i + 1, semi));
                i = semi + 1;
            } else {
                i++;
            }
        }
    }

    static List<String> paramsOf(String desc) {
        try {
            List<String> out = new ArrayList<>();
            int i = 1;
            int idx = 0;
            while (i < desc.length() && desc.charAt(i) != ')') {
                int[] end = {i};
                String t = parseType(desc, end);
                if (t == null) {
                    return null;
                }
                out.add(t + " p" + (idx++));
                i = end[0];
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    static String retOf(String desc) {
        int close = desc.lastIndexOf(')');
        if (close < 0) {
            return null;
        }
        int[] end = {0};
        return parseType(desc.substring(close + 1), end);
    }

    /** 真实库包（外层在编译 classpath 的真实 jar 上：内部类用点分形式）。
     * 注意：org/bukkit / forge / neoforge 的外层多为生成面——不在此列（X$Y 顶层形式）。 */
    static final List<String> KNOWN_LIB_PACKAGES = List.of(
            "com/mojang/datafixers/",
            "com/mojang/brigadier/",
            "com/mojang/authlib/",
            "org/joml/",
            "io/netty/",
            "com/google/",
            "it/unimi/");

    static String parseType(String d, int[] pos) {
        char c = d.charAt(pos[0]);
        switch (c) {
            case 'V': pos[0]++; return "void";
            case 'Z': pos[0]++; return "boolean";
            case 'B': pos[0]++; return "byte";
            case 'C': pos[0]++; return "char";
            case 'S': pos[0]++; return "short";
            case 'I': pos[0]++; return "int";
            case 'J': pos[0]++; return "long";
            case 'F': pos[0]++; return "float";
            case 'D': pos[0]++; return "double";
            case '[': pos[0]++; String comp = parseType(d, pos);
                return comp == null ? null : comp + "[]";
            case 'L':
                int semi = d.indexOf(';', pos[0]);
                if (semi < 0) {
                    return null;
                }
                String internal = d.substring(pos[0] + 1, semi);
                pos[0] = semi + 1;
                String out0 = internal.replace('/', '.');
                int dollar = internal.indexOf('$');
                if (dollar > 0) {
                    // v8 修复：外层源文件【真实声明了】该嵌套成员 -> 点分形式
                    // （javac 按成员解析；git 原版 Event.Result / IRenderTypeBuffer.Impl
                    //  等真实嵌套由此成立）；外层不存在该嵌套（生成外层的伴生 $ 类）
                    // -> 保持二进制名 $ 形式（顶层 X$Y 类）。
                    // 旧逻辑按 PREEXISTING 文件存在性判定 -> 对"文件存在但无该嵌套"
                    // 的外层误用点分形式（MatrixStack$Entry 14 文件真实案例）。
                    //
                    // v9.1 修复（第三形态）：外层不在生成域（JDK/真实 jar 类——
                    // java.util.Map$Entry、guava ImmutableList$Builder 等）-> 点分形式。
                    // 嵌套类是真实字节码成员，不存在伴生 $ 文件；旧逻辑按文件存在性
                    // 判定外层文件不在 src -> 误保 $ 二进制名 -> javac cannot find symbol。
                    // 判据改为域前缀：GENERATE ∪ BRIDGE 域内的外层才可能出伴生 $ 类，
                    // 域外一律真实类 -> 点分。前缀判定与 pass 时序无关（确定性）。
                    String outerInternal = internal.substring(0, dollar);
                    boolean outerInGenDomain = false;
                    for (String p : GENERATE_PREFIXES) {
                        if (outerInternal.startsWith(p)) { outerInGenDomain = true; break; }
                    }
                    if (!outerInGenDomain) {
                        for (String p : BRIDGE_PREFIXES) {
                            if (outerInternal.startsWith(p)) { outerInGenDomain = true; break; }
                        }
                    }
                    if (!outerInGenDomain) {
                        return out0.replace('$', '.');
                    }
                    return StubGeneratorHelper.hasNestedDeclaration(internal)
                            ? out0.replace('$', '.') : out0;
                }
                return out0;
            default:
                return null;
        }
    }

    static String javaType(String desc) {
        int[] end = {0};
        return parseType(desc, end);
    }

    static String javaIdentifier(String raw) {
        StringBuilder sb = new StringBuilder();
        for (char c : raw.toCharArray()) {
            if (Character.isJavaIdentifierPart(c)) {
                sb.append(c);
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '_') {
                sb.append('_');
            }
        }
        if (sb.isEmpty() || !Character.isJavaIdentifierStart(sb.charAt(0))) {
            sb.insert(0, 'f');
        }
        if (JAVA_KEYWORDS.contains(sb.toString())) {
            sb.append('_');
        }
        return sb.toString();
    }

    static String javaMethodName(String raw) {
        String id = javaIdentifier(raw);
        return id.isEmpty() ? "invoked" : id;
    }

    private StubGenerator() {
    }
}

class StubGeneratorHelper {
    /** v8：外层源文件是否真实声明了 internal 的嵌套成员（按简单名文本判定）。 */
    static boolean hasNestedDeclaration(String internal) {
        int dollar = internal.indexOf('$');
        if (dollar <= 0) {
            return false;
        }
        String outerInternal = internal.substring(0, dollar);
        String rest = internal.substring(dollar + 1);
        String firstInner = rest.contains("$") ? rest.substring(0, rest.indexOf('$')) : rest;
        java.nio.file.Path outerSrc = java.nio.file.Paths.get("src",
                (outerInternal + ".java").split("/"));
        if (!java.nio.file.Files.isRegularFile(outerSrc)) {
            return false;
        }
        try {
            String body = new String(java.nio.file.Files.readAllBytes(outerSrc),
                    java.nio.charset.StandardCharsets.UTF_8);
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                    "(class|interface|enum)\\s+" + java.util.regex.Pattern.quote(firstInner)
                            + "\\W");
            return p.matcher(body).find();
        } catch (Exception e) {
            return false;
        }
    }
}
