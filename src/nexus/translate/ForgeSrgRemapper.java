package nexus.translate;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;

import nexus.core.NexusLogger;

/**
 * ForgeSrgRemapper（v3 生态补全）：Forge 1.20.1- 生产 mod 的 SRG 命名空间
 * 三段映射链。
 *
 * 真实事实链（全部官方数据源，无一臆造）：
 *   Forge 1.16.5-1.20.1 生产 mod 字节码 = 官方 obf 类名（短名）+ SRG 成员名
 *   （func_XXXX/field_XXXX）。跨版本宿主加载需要：
 *     类：  obf(mod 版) -> [mod 版官方 ProGuard 逆映射] -> mojmap
 *            -> [宿主版官方 ProGuard] -> obf(宿主)
 *     成员： srg -> [mod 版 MCPConfig joined.tsrg：srg -> obf(mod版)+obfDesc]
 *            -> [obfDesc 译为 mojmapDesc 后查 mod 版 ProGuard 逆索引] -> mojmapName
 *            -> [宿主 ProGuard] -> obf(宿主)
 *
 * 数据源（SHA1 校验下载）：
 *   tsrg  : maven.minecraftforge.net de.oceanlabs.mcp:mcp_config 的 config/joined.tsrg
 *           （实测行格式：类行 "obfInternal srgFqcn"；字段行 "obfName srgName"；
 *             方法行 "obfName obfDesc srgName"——列序由真实文件勘验，非猜测）
 *   proguard : Mojang 官方 server_mappings（ProguardMappings 解析）
 */
public final class ForgeSrgRemapper {

    /** obf(mod版) internal -> host obf internal（类链）。 */
    public final Map<String, String> classMap = new HashMap<>();
    /** key = "obfOwner/srgName" -> 宿主 obf 成员名（srg 名在类内唯一）。 */
    public final Map<String, String> memberNameMap = new HashMap<>();
    /** 结构化方法映射（描述符内嵌字符串键在 Round 4 引发 substring 越界——真实教训）。 */
    public final java.util.List<SrgMember> methods = new java.util.ArrayList<>();
    /** 结构化字段映射（owner/srgName -> 宿主名 + obf 描述符）。 */
    public final java.util.List<SrgField> fields = new java.util.ArrayList<>();

    /** 一个方法映射：obfOwner + srg 名 + obf 描述符 -> 宿主 obf 名。 */
    public static final class SrgMember {
        public final String obfOwner;
        public final String srgName;
        public final String obfDesc;
        public final String hostName;

        SrgMember(String obfOwner, String srgName, String obfDesc, String hostName) {
            this.obfOwner = obfOwner;
            this.srgName = srgName;
            this.obfDesc = obfDesc;
            this.hostName = hostName;
        }
    }

    /** 一个字段映射。 */
    public static final class SrgField {
        public final String obfOwner;
        public final String srgName;
        public final String obfDesc;
        public final String hostName;

        SrgField(String obfOwner, String srgName, String obfDesc, String hostName) {
            this.obfOwner = obfOwner;
            this.srgName = srgName;
            this.obfDesc = obfDesc;
            this.hostName = hostName;
        }
    }

    private ForgeSrgRemapper() {
    }

    public static ForgeSrgRemapper build(Path modTsrg, ProguardMappings modMappings,
            ProguardMappings hostMappings) throws Exception {
        ForgeSrgRemapper out = new ForgeSrgRemapper();
        // ---- 类链：srg(=MCP 包名结构，mod 字节码真实命名空间) -> obf(mod) -> mojmap -> obf(host) ----
        int classesMapped = 0;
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
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                if (line.charAt(0) != '\t') {
                    // 类行（热修复 #14：TSRG v2 为 "obf srg id" 三列，v1 为两列——
                    // 统一按前两列解析，多余列忽略；首行 "tsrg2 obf srg id" 头无害跳过）
                    int sp = line.indexOf(' ');
                    if (sp <= 0) {
                        continue;
                    }
                    curObfOwner = line.substring(0, sp);
                    String restOfLine = line.substring(sp + 1);
                    String srgInternal = restOfLine.contains(" ")
                            ? restOfLine.substring(0, restOfLine.indexOf(' ')) : restOfLine;
                    String mojmap = modMappings.obfToClass.get(curObfOwner.replace('.', '/'));
                    curMojmapOwner = mojmap;
                    if (mojmap != null) {
                        String hostObf = hostMappings.obfInternal(mojmap);
                        if (hostObf != null && !hostObf.equals(srgInternal)) {
                            out.classMap.put(srgInternal, hostObf);
                            classesMapped++;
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
                            out.methods.add(new SrgMember(curObfOwner, srgName, obfDesc, hostMember));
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
                            // Round 3 真实案例 NPE）：mod 版 ProGuard 字段类型（mojmap）
                            // 逆译为 obf 命名空间
                            String mojmapFieldDesc = modMappings.fieldDesc.get(
                                    ProguardMappings.memberKey(curMojmapOwner, mojmapName, ""));
                            String obfFieldDesc = mojmapFieldDesc == null ? null
                                    : reverseDesc(mojmapFieldDesc, modMappings);
                            out.fields.add(new SrgField(curObfOwner, srgName, obfFieldDesc, hostMember));
                            fieldsMapped++;
                        } else {
                            unmapped++;
                        }
                    }
                }
            }
        }
        NexusLogger.info("ForgeSrgRemapper: chain built classes=" + classesMapped
                + " methods=" + methodsMapped + " fields=" + fieldsMapped
                + " unmapped=" + unmapped + " (tsrg=" + modTsrg.getFileName() + ")");
        return out;
    }

    /** 描述符取 args-only 部分（"(La/b/C;I)V" -> "(La/b/C;I)"）。 */
    static String argsOnly(String desc) {
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    /** mojmap 描述符 -> obf 描述符（逐 L-名经 classToObf 逆译）。 */
    static String reverseDesc(String mojmapDesc, ProguardMappings modMappings) {
        StringBuilder sb = new StringBuilder(mojmapDesc.length());
        for (int i = 0; i < mojmapDesc.length();) {
            char ch = mojmapDesc.charAt(i);
            if (ch == 'L') {
                int end = mojmapDesc.indexOf(';', i);
                if (end < 0) {
                    return null;
                }
                String mojmap = mojmapDesc.substring(i + 1, end);
                String obf = modMappings.classToObf.get(mojmap);
                sb.append('L').append(obf != null ? obf : mojmap).append(';');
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

    private static String memberKey(String obfOwner, String srgName) {
        return obfOwner.replace('.', '/') + "/" + srgName;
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
}
