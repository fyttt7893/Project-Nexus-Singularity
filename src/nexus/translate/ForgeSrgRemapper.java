package nexus.translate;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import nexus.core.NexusLogger;

/**
 * ForgeSrgRemapper（v3 生态补全）：Forge 1.20.1- 生产 mod 的 SRG 命名空间
 * 三段映射链。
 *
 * 真实事实链（全部官方数据源 + 语料 jar 勘验，无一臆造）：
 *   mod 字节码命名空间随时代不同（语料实证：TConstruct-1.16.5 与
 *   Mekanism-1.20.1 javap 勘验）——
 *     TSRG1 时代（1.16.5，SRG 运行时）：类引用 = SRG 类名
 *       （net/minecraft/block/...，joined.tsrg 第 2 列），成员 = func_/field_，
 *       描述符 = SRG 类名限定
 *     TSRG2 时代（1.17+，official 运行时）：类引用 = mojmap 类名
 *       （net/minecraft/world/...），成员 = m_/f_，描述符 = mojmap 类名限定；
 *       joined.tsrg 第 2 列的 net/minecraft/src/C_XXXXX_ 类名在生产 mod 字节码中
 *       零引用（Mekanism 全 jar 勘验 0 处）。
 *   跨版本宿主加载需要：
 *     类：  obf(mod 版) -> [mod 版官方 ProGuard 逆映射] -> mojmap
 *            -> [宿主版官方 ProGuard] -> obf(宿主)
 *     成员： srg -> [mod 版 MCPConfig joined.tsrg：srg -> obf(mod版)+obfDesc]
 *            -> [obfDesc 译为 mojmapDesc 后查 mod 版 ProGuard 逆索引] -> mojmapName
 *            -> [宿主 ProGuard] -> obf(宿主)
 *   成员键位（T3-O 修复）：tiny-remapper Member(owner, name, desc) 必须以
 *   MOD 字节码命名空间成键，否则三键全不命中、成员重映射 100% 空转。
 *   ——按 tsrg2 头行自适应：TSRG1→SRG 命名空间键，TSRG2→mojmap 命名空间键。
 *
 * 数据源（SHA1 校验下载）：
 *   tsrg  : maven.minecraftforge.net de.oceanlabs.mcp:mcp_config 的 config/joined.tsrg
 *           （实测行格式：类行 "obfInternal srgFqcn"；字段行 "obfName srgName"；
 *             方法行 "obfName obfDesc srgName"——列序由真实文件勘验，非猜测；
 *             TSRG2 变体各行尾多一列 id，另有 "tsrg2 obf srg id" 头行与
 *             "\t\tstatic"/"\t\t<lv> <obf> p_XXX_ <id>" 元行——均无害跳过）
 *   proguard : Mojang 官方 server_mappings（ProguardMappings 解析）
 */
public final class ForgeSrgRemapper {

    /** mod 字节码类引用 -> 宿主 obf internal（类链）。TSRG1 语料键 = SRG 类名
     * （tsrg 第 2 列）；TSRG2 语料键 = mojmap 类名（真实 1.17+ mod 字节码引用形态，
     * tsrg 第 2 列的 C_XXXXXX_ 类名在语料中零引用）。 */
    public final Map<String, String> classMap = new HashMap<>();
    /** 结构化方法映射（描述符内嵌字符串键在 Round 4 引发 substring 越界——真实教训）。 */
    public final java.util.List<SrgMember> methods = new java.util.ArrayList<>();
    /** 结构化字段映射（srcOwner/srgName -> 宿主名 + mod 命名空间描述符）。 */
    public final java.util.List<SrgField> fields = new java.util.ArrayList<>();
    /** 成员平键索引：owner + "/" + name + desc -> 宿主 obf 名（方法 desc 含返回类型；
     * 字段 desc 为字段类型）。与 tiny-remapper methodMap/fieldMap 同构的平键语义，
     * 但不要求 owner 类在类模型中已知——tiny-remapper 0.15.0 的 AsmRemapper.mapMethodName
     * 对未知 owner 类直接返回原名（javap 勘验 TinyRemapper$4/AsmRemapper 字节码坐实），
     * 而 mod 版 MC 类不在输入也不在宿主 classpath → 成员重映射全部被丢弃（T3-O 端到端
     * 回测坐实：TConstruct/Mekanism 成员引用 0 改写）。 */
    public final Map<String, String> methodKeys = new HashMap<>();
    /** 字段平键索引（同 methodKeys）。 */
    public final Map<String, String> fieldKeys = new HashMap<>();
    /** 方法全局部键：srg 名 + desc -> 宿主 obf 名（srg id 全局唯一，与 owner 无关）。
     * 用逾：（1）mod 自有类对 MC 方法的覆写声明（owner=mod 类，平键 owner 维度
     * 查不到，但覆写必须改名才能链接到宿主虚方法）；（2）经由子类 owner 引用的
     * 继承成员（声明在父类，mod 字节码 owner=子类）。 */
    public final Map<String, String> methodGlobalKeys = new HashMap<>();
    /** 字段全局部键（同 methodGlobalKeys）。 */
    public final Map<String, String> fieldGlobalKeys = new HashMap<>();

    /** 一个方法映射：srcOwner + srg 名 + mod 命名空间描述符 -> 宿主 obf 名。
     * srcOwner/srcDesc 必须是 MOD 字节码引用形态（tiny-remapper 匹配键），
     * 不是 tsrg 的 obf 列（T3-O 修复：原 obfOwner/obfDesc 键三键全不命中）。 */
    public static final class SrgMember {
        public final String srcOwner;
        public final String srgName;
        public final String srcDesc;
        public final String hostName;

        SrgMember(String srcOwner, String srgName, String srcDesc, String hostName) {
            this.srcOwner = srcOwner;
            this.srgName = srgName;
            this.srcDesc = srcDesc;
            this.hostName = hostName;
        }
    }

    /** 一个字段映射（键位语义同 SrgMember）。 */
    public static final class SrgField {
        public final String srcOwner;
        public final String srgName;
        public final String srcDesc;
        public final String hostName;

        SrgField(String srcOwner, String srgName, String srcDesc, String hostName) {
            this.srcOwner = srcOwner;
            this.srgName = srgName;
            this.srcDesc = srcDesc;
            this.hostName = hostName;
        }
    }

    private ForgeSrgRemapper() {
    }

    public static ForgeSrgRemapper build(Path modTsrg, ProguardMappings modMappings,
            ProguardMappings hostMappings) throws Exception {
        ForgeSrgRemapper out = new ForgeSrgRemapper();
        // ---- 类链：mod 字节码类引用 -> obf(mod) -> mojmap -> obf(host) ----
        int classesMapped = 0;
        // ---- Pass 1：tsrg 版本探测 + obf->srg 类名表（v1 描述符译名与键位需要全表，
        //      而类行按 obf 字典序排列，成员行可能引用后文类——两遍扫描必须）----
        Map<String, String> obfToSrg = new HashMap<>(8192);
        boolean tsrg2 = false;
        try (BufferedReader br = openTsrg(modTsrg)) {
            String line;
            boolean first = true;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                if (first) {
                    first = false;
                    // TSRG2 头行："tsrg2 obf srg id"（实测 1.19.2/1.20.1 MCPConfig）。
                    // TSRG2 = 1.17+ official 运行时 → mod 类引用为 mojmap 形态；
                    // TSRG1（无头）= 1.16.5 SRG 运行时 → mod 类引用为 SRG 形态。
                    tsrg2 = line.startsWith("tsrg2 ");
                }
                if (line.charAt(0) != '\t') {
                    int sp = line.indexOf(' ');
                    if (sp <= 0) {
                        continue;
                    }
                    String obf = line.substring(0, sp);
                    String rest = line.substring(sp + 1);
                    String srg = rest.contains(" ")
                            ? rest.substring(0, rest.indexOf(' ')) : rest;
                    obfToSrg.put(obf, srg);
                }
            }
        }
        // ---- 成员链逆索引：(mojmapOwner, obfMember, mojmapDesc) -> mojmapName ----
        Map<String, String> modMemberReverse = new HashMap<>(modMappings.memberToObf.size() + 16);
        for (Map.Entry<String, String> e : modMappings.memberToObf.entrySet()) {
            String key = e.getKey(); // "mojmapOwner/name(argsDesc)"
            int slash = key.indexOf('/');
            int paren = key.indexOf('(');
            if (slash <= 0) {
                continue;
            }
            String owner = key.substring(0, slash);
            String name = paren > 0 ? key.substring(slash + 1, paren) : key.substring(slash + 1);
            String desc = paren > 0 ? key.substring(paren) : "";
            modMemberReverse.put(owner + "/" + e.getValue() + desc, name);
        }
        int methodsMapped = 0;
        int fieldsMapped = 0;
        int unmapped = 0;
        try (BufferedReader br = openTsrg(modTsrg)) {
            String line;
            String curMojmapOwner = null;
            String curObfOwner = null;
            String curSrgOwner = null;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                if (line.charAt(0) != '\t') {
                    // 类行（热修复 #14：TSRG v2 为 "obf srg id" 三列，v1 为两列——
                    // 统一按前两列解析，多余列忽略；首行 "tsrg2 obf srg id" 头无害跳过）
                    if (line.startsWith("tsrg2 ")) {
                        continue;
                    }
                    int sp = line.indexOf(' ');
                    if (sp <= 0) {
                        continue;
                    }
                    curObfOwner = line.substring(0, sp);
                    String restOfLine = line.substring(sp + 1);
                    curSrgOwner = restOfLine.contains(" ")
                            ? restOfLine.substring(0, restOfLine.indexOf(' ')) : restOfLine;
                    String mojmap = modMappings.obfToClass.get(curObfOwner.replace('.', '/'));
                    curMojmapOwner = mojmap;
                    if (mojmap != null) {
                        String hostObf = hostMappings.obfInternal(mojmap);
                        if (hostObf != null) {
                            // 键位（T3-O）：类链键 = mod 字节码真实引用形态。
                            // TSRG1 时代 mod 引用 SRG 类名；TSRG2 时代引用 mojmap 类名
                            //（tsrg 第 2 列 C_XXXXXX_ 在生产 mod 字节码零引用，勘验实证）。
                            String modKey = tsrg2 ? mojmap.replace('.', '/') : curSrgOwner;
                            if (!hostObf.equals(modKey)
                                    && !hostObf.equals(out.classMap.get(modKey))) {
                                out.classMap.put(modKey, hostObf);
                                classesMapped++;
                            }
                        }
                    }
                } else if (curMojmapOwner != null) {
                    String body = line.trim();
                    int sp1 = body.indexOf(' ');
                    if (sp1 <= 0) {
                        continue;
                    }
                    String first = body.substring(0, sp1);
                    String rest = body.substring(sp1 + 1);
                    if (rest.startsWith("(")) {
                        // 方法行: v1 "obf obfDesc srg"、v2 "obf obfDesc srg id"（多余列忽略）
                        int sp2 = rest.indexOf(' ');
                        if (sp2 < 0) {
                            continue;
                        }
                        String obfDesc = rest.substring(0, sp2);
                        String srgRest = rest.substring(sp2 + 1);
                        String srgName = srgRest.contains(" ")
                                ? srgRest.substring(0, srgRest.indexOf(' ')) : srgRest;
                        // v6 修复：TSRG2（MCPConfig 1.19.2+）SRG 方法前缀是 m_（非 func_）——
                        // v5 前缀守卫导致 1.19.2+ 链 methods=0（create-1.20.1 f_256750_
                        // NoSuchFieldError 真实根因）。
                        if (!srgName.startsWith("func_") && !srgName.startsWith("m_")) {
                            continue;
                        }
                        // 热修复 #9（Round 3 离线复算坐实）：tsrg 描述符含返回类型（"(F)V"），
                        // ProguardMappings 键为 args-only（"(F)"）——查找键一律 argsOnly。
                        String mojmapDesc = translateDesc(obfDesc, modMappings);
                        String argsOnlyMojmap = argsOnly(mojmapDesc);
                        String mojmapName = modMemberReverse.get(
                                curMojmapOwner + "/" + first + argsOnlyMojmap);
                        String hostMember = null;
                        if (mojmapName != null) {
                            hostMember = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                                    curMojmapOwner, mojmapName, argsOnlyMojmap));
                        }
                        if (hostMember != null) {
                            // 键位（T3-O 修复）：成员键必须以 mod 字节码命名空间成键——
                            // TSRG1 时代 owner=SRG 类名、desc=SRG 类名限定（tsrg 全类表
                            // obf->srg 译出）；TSRG2 时代 owner=mojmap 类名、desc=mojmap
                            // 限定（translateDesc 已译出）。原 obfOwner/obfDesc 键在
                            // 真实模组字节码上零命中（TConstruct/Mekanism 回测坐实）。
                            String keyOwner = tsrg2
                                    ? curMojmapOwner.replace('.', '/') : curSrgOwner;
                            String keyDesc = tsrg2
                                    ? mojmapDesc : translateDesc(obfDesc, obfToSrg);
                            out.methods.add(new SrgMember(keyOwner, srgName, keyDesc, hostMember));
                            out.methodKeys.put(keyOwner + "/" + srgName + keyDesc, hostMember);
                            // srg id 全局唯一：同名同 desc 跨 owner 仅在映射数据异常时出现，保留首个
                            out.methodGlobalKeys.putIfAbsent(srgName + keyDesc, hostMember);
                            methodsMapped++;
                        } else {
                            unmapped++;
                        }
                    } else {
                        // 字段行: v1 "obf srg"、v2 "obf srg id"（多余列忽略）
                        String srgName = rest.contains(" ")
                                ? rest.substring(0, rest.indexOf(' ')) : rest;
                        // v6 修复：TSRG2 SRG 字段前缀是 f_（非 field_）。
                        if (!srgName.startsWith("field_") && !srgName.startsWith("f_")) {
                            continue;
                        }
                        String mojmapName = modMemberReverse.get(curMojmapOwner + "/" + first);
                        String hostMember = mojmapName == null ? null
                                : hostMappings.memberToObf.get(ProguardMappings.memberKey(
                                        curMojmapOwner, mojmapName, ""));
                        if (hostMember != null) {
                            // 字段描述符（tiny-remapper acceptField 需要非 null 描述符，
                            // Round 3 真实案例 NPE）：mod 版 ProGuard 字段类型（mojmap）。
                            // 键位（T3-O）：TSRG1 时代译为 SRG 类名限定（mojmap->obf->srg
                            // 两跳）；TSRG2 时代 mod 描述符本就是 mojmap 限定，直接使用。
                            String mojmapFieldDesc = modMappings.fieldDesc.get(
                                    ProguardMappings.memberKey(curMojmapOwner, mojmapName, ""));
                            String keyDesc = tsrg2 ? mojmapFieldDesc
                                    : mojmapDescToSrg(mojmapFieldDesc, modMappings, obfToSrg);
                            String keyOwner = tsrg2
                                    ? curMojmapOwner.replace('.', '/') : curSrgOwner;
                            out.fields.add(new SrgField(keyOwner, srgName, keyDesc, hostMember));
                            if (keyDesc != null) {
                                out.fieldKeys.put(keyOwner + "/" + srgName + keyDesc, hostMember);
                                out.fieldGlobalKeys.putIfAbsent(srgName + keyDesc, hostMember);
                            }
                            fieldsMapped++;
                        } else {
                            unmapped++;
                        }
                    }
                }
            }
        }
        NexusLogger.info("ForgeSrgRemapper: chain built tsrg=" + (tsrg2 ? "v2" : "v1")
                + " classes=" + classesMapped
                + " methods=" + methodsMapped + " fields=" + fieldsMapped
                + " unmapped=" + unmapped + " (tsrg=" + modTsrg.getFileName() + ")");
        return out;
    }

    /** 描述符取 args-only 部分（"(La/b/C;I)V" -> "(La/b/C;I)"）。 */
    static String argsOnly(String desc) {
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    /** mojmap 描述符 -> SRG 描述符（TSRG1 时代 mod 字节码 desc 为 SRG 类名限定）。
     * mojmap L-名 -> [mod 版 ProGuard classToObf（点号键）] -> obf ->
     * [tsrg obf->srg 类名表] -> srg；任一跳缺失保留原名（未混淆类两侧同名，安全）。 */
    static String mojmapDescToSrg(String mojmapDesc, ProguardMappings modMappings,
            Map<String, String> obfToSrg) {
        if (mojmapDesc == null || mojmapDesc.indexOf('L') < 0) {
            return mojmapDesc;
        }
        StringBuilder sb = new StringBuilder(mojmapDesc.length());
        for (int i = 0; i < mojmapDesc.length();) {
            char ch = mojmapDesc.charAt(i);
            if (ch == 'L') {
                int end = mojmapDesc.indexOf(';', i);
                if (end < 0) {
                    return mojmapDesc;
                }
                String mojmap = mojmapDesc.substring(i + 1, end);
                String obf = modMappings.classToObf.get(mojmap.replace('/', '.'));
                String srg = obf != null ? obfToSrg.get(obf) : null;
                sb.append('L').append(srg != null ? srg : mojmap).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** obf 描述符 -> mojmap 描述符（逐 L-名经 obfToClass 翻译）。 */
    private static String translateDesc(String obfDesc, ProguardMappings modMappings) {
        if (obfDesc.indexOf('L') < 0) {
            return obfDesc;
        }
        StringBuilder sb = new StringBuilder(obfDesc.length());
        for (int i = 0; i < obfDesc.length();) {
            char ch = obfDesc.charAt(i);
            if (ch == 'L') {
                int end = obfDesc.indexOf(';', i);
                if (end < 0) {
                    return obfDesc;
                }
                String obf = obfDesc.substring(i + 1, end);
                String mojmap = modMappings.obfToClass.getOrDefault(obf, obf);
                sb.append('L').append(mojmap.replace('.', '/')).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** obf 描述符 -> SRG 描述符（TSRG1 时代成员键 desc：逐 L-名经 tsrg obf->srg 类名表）。
     * obf 名不在 tsrg（未混淆类，如 java/lang、org/joml）时两侧同名，保留安全。 */
    private static String translateDesc(String obfDesc, Map<String, String> obfToSrg) {
        if (obfDesc.indexOf('L') < 0) {
            return obfDesc;
        }
        StringBuilder sb = new StringBuilder(obfDesc.length());
        for (int i = 0; i < obfDesc.length();) {
            char ch = obfDesc.charAt(i);
            if (ch == 'L') {
                int end = obfDesc.indexOf(';', i);
                if (end < 0) {
                    return obfDesc;
                }
                String obf = obfDesc.substring(i + 1, end);
                String srg = obfToSrg.get(obf);
                sb.append('L').append(srg != null ? srg : obf).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** tsrg 可能是 zip（MCPConfig 原始包）或已解出的 .tsrg。 */
    private static BufferedReader openTsrg(Path p) throws Exception {
        String name = p.getFileName().toString();
        if (name.endsWith(".zip")) {
            ZipFile zip = new ZipFile(p.toFile());
            String found = null;
            for (java.util.Enumeration<? extends java.util.zip.ZipEntry> e = zip.entries();
                    e.hasMoreElements();) {
                String n = e.nextElement().getName();
                if (n.endsWith("joined.tsrg")) {
                    found = n;
                    break;
                }
            }
            if (found == null) {
                zip.close();
                throw new IllegalStateException("joined.tsrg not in " + name);
            }
            return new BufferedReader(new InputStreamReader(zip.getInputStream(zip.getEntry(found)),
                    StandardCharsets.UTF_8)) {
                @Override
                public void close() throws java.io.IOException {
                    super.close();
                    zip.close();
                }
            };
        }
        return Files.newBufferedReader(p, StandardCharsets.UTF_8);
    }

    public int sizeSummary() {
        return classMap.size();
    }

    /** ASM Remapper：类/方法/字段三维平键直查（无类模型依赖，纯改名语义）。
     * 成员查找两级：owner 精确键优先；未命中且名为 srg 形（func_/m_）时按全局部键
     * （srg 名 + desc）解析——覆盖 mod 自有类上的 MC 覆写声明与子类 owner 的继承引用
     * （srg id 全局唯一，与声明 owner 无关）。 */
    public Remapper asmRemapper() {
        return new Remapper() {
            @Override
            public String map(String internalName) {
                String mapped = classMap.get(internalName);
                return mapped != null ? mapped : internalName;
            }

            @Override
            public String mapMethodName(String owner, String name, String desc) {
                String mapped = methodKeys.get(owner + "/" + name + desc);
                if (mapped == null && isSrgMemberName(name)) {
                    mapped = methodGlobalKeys.get(name + desc);
                }
                return mapped != null ? mapped : name;
            }

            @Override
            public String mapFieldName(String owner, String name, String desc) {
                String mapped = fieldKeys.get(owner + "/" + name + desc);
                if (mapped == null && isSrgMemberName(name)) {
                    mapped = fieldGlobalKeys.get(name + desc);
                }
                return mapped != null ? mapped : name;
            }
        };
    }

    /** srg 成员名形态（TSRG1 func_/field_，TSRG2 m_/f_）。 */
    static boolean isSrgMemberName(String name) {
        return name.startsWith("func_") || name.startsWith("field_")
                || name.startsWith("m_") || name.startsWith("f_");
    }

    /** 用本链重映射单个 class 字节（ASM ClassRemapper 纯改名：类名/成员名/描述符/
     * 栈帧类型/泛型签名一致换名，帧结构保持原样——改名是双射，语义等价安全）。 */
    public byte[] remapClass(byte[] classBytes) {
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassRemapper(writer, asmRemapper()), 0);
        return writer.toByteArray();
    }
}
