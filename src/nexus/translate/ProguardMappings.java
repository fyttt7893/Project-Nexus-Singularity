package nexus.translate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mojang 官方 ProGuard 映射解析器（服务端 server_mappings.txt，实测格式：
 * 类行 "mojmap.FQCN -> obf:"；成员行可带 "startLine:endLine:" 前缀，
 * 字段 "Type name -> obf"、方法 "Ret name(Args) -> obf"）。
 *
 * 全部数据来自真实下载并 SHA1 校验的官方映射文件（scripts/fetch_mappings.py）。
 */
public final class ProguardMappings {

    /** mojmap FQCN(dots) -> obf internal name(slashes)。 */
    public final Map<String, String> classToObf = new ConcurrentHashMap<>();
    /** obf internal name -> mojmap FQCN。 */
    public final Map<String, String> obfToClass = new ConcurrentHashMap<>();
    /** key = ownerMojap + "/" + name + descriptor(mojmap) -> obf 成员名；字段 descriptor 为空。 */
    public final Map<String, String> memberToObf = new ConcurrentHashMap<>();
    /** key = memberKey(owner, mojmapName, "") -> 字段类型描述符（mojmap；v3 SRG 链字段描述符源）。 */
    public final Map<String, String> fieldDesc = new ConcurrentHashMap<>();

    private static final Map<String, ProguardMappings> CACHE = new HashMap<>();

    public static ProguardMappings loadCached(Path mappingFile) throws IOException {
        synchronized (CACHE) {
            String key = mappingFile.toAbsolutePath().toString();
            ProguardMappings cached = CACHE.get(key);
            if (cached != null) {
                return cached;
            }
            ProguardMappings m = new ProguardMappings();
            m.parse(mappingFile);
            CACHE.put(key, m);
            return m;
        }
    }

    void parse(Path file) throws IOException {
        String currentOwner = null; // mojmap FQCN
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8), 1 << 16)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                if (!line.startsWith(" ")) {
                    // 类行: mojmap.FQCN -> obf:
                    int arrow = line.indexOf("->");
                    if (arrow <= 0 || !line.endsWith(":")) {
                        continue;
                    }
                    String mojmap = line.substring(0, arrow).trim();
                    String obf = line.substring(arrow + 2, line.length() - 1).trim();
                    currentOwner = mojmap;
                    classToObf.put(mojmap, obf.replace('.', '/'));
                    obfToClass.put(obf.replace('.', '/'), mojmap);
                } else {
                    if (currentOwner == null) {
                        continue;
                    }
                    // 成员行（剥掉可选且可重复的 "startLine:endLine:" 行号前缀）
                    String body = line.trim();
                    if (body.isEmpty() || body.startsWith("#") || body.startsWith("{")) {
                        continue;
                    }
                    body = body.replaceFirst("^(?:\\d+:\\d+:)+", "");
                    int arrow = body.indexOf("->");
                    if (arrow <= 0) {
                        continue;
                    }
                    String left = body.substring(0, arrow).trim();
                    String obfMember = body.substring(arrow + 2).trim();
                    if (obfMember.isEmpty() || !isIdentifier(obfMember)) {
                        continue;
                    }
                    int paren = left.indexOf('(');
                    if (paren < 0) {
                        // 字段: "Type name"
                        int sp = left.lastIndexOf(' ');
                        if (sp <= 0) {
                            continue;
                        }
                        String fname = left.substring(sp + 1);
                        memberToObf.put(memberKey(currentOwner, fname, ""), obfMember);
                        try {
                            fieldDesc.put(memberKey(currentOwner, fname, ""),
                                    proguardTypeToDesc(left.substring(0, sp)));
                        } catch (RuntimeException ignored) {
                            // 复杂类型行：跳过描述符
                        }
                    } else {
                        // 方法: "Ret name(Args)"
                        int sp = left.lastIndexOf(' ', paren);
                        if (sp <= 0) {
                            continue;
                        }
                        String mname = left.substring(sp + 1, paren);
                        if (!isIdentifier(mname)) {
                            continue;
                        }
                        memberToObf.put(memberKey(currentOwner, mname,
                                proguardArgsToDescriptor(left.substring(paren))), obfMember);
                    }
                }
            }
        }
    }

    /** memberKey："owner/name+desc"，desc 为 mojmap 类名（点号）+ 原始括号形态。 */
    public static String memberKey(String owner, String name, String proguardArgs) {
        return owner + "/" + name + proguardArgs;
    }

    /** ProGuard 实参 "a.b.C,int,c.d.E[]" -> JVM 描述符 "(La/b/C;I[La/d/E;)"。 */
    public static String proguardArgsToDescriptor(String argsWithParen) {
        String inner = argsWithParen.trim();
        if (inner.startsWith("(")) {
            inner = inner.substring(1, inner.length() - (inner.endsWith(")") ? 1 : 0));
        }
        StringBuilder sb = new StringBuilder("(");
        if (!inner.isEmpty()) {
            for (String arg : splitArgs(inner)) {
                sb.append(proguardTypeToDesc(arg));
            }
        }
        return sb.append(')').toString();
    }

    private static String[] splitArgs(String s) {
        java.util.List<String> out = new java.util.ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<' || c == '(') {
                depth++;
            } else if (c == '>' || c == ')') {
                depth--;
            } else if (c == ',' && depth == 0) {
                out.add(s.substring(start, i).trim());
                start = i + 1;
            }
        }
        out.add(s.substring(start).trim());
        return out.toArray(new String[0]);
    }

    /** "a.b.C[]" -> "[La/b/C;"、"int" -> "I"。 */
    static String proguardTypeToDesc(String type) {
        int dims = 0;
        String t = type.trim();
        while (t.endsWith("[]")) {
            dims++;
            t = t.substring(0, t.length() - 2);
        }
        String base;
        switch (t) {
            case "void": base = "V"; break;
            case "boolean": base = "Z"; break;
            case "byte": base = "B"; break;
            case "short": base = "S"; break;
            case "int": base = "I"; break;
            case "long": base = "J"; break;
            case "float": base = "F"; break;
            case "double": base = "D"; break;
            case "char": base = "C"; break;
            default:
                base = "L" + t.replace('.', '/') + ";";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dims; i++) {
            sb.append('[');
        }
        return sb.append(base).toString();
    }

    private static boolean isIdentifier(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isJavaIdentifierPart(c) || c == '$')) {
                return false;
            }
        }
        return !s.isEmpty();
    }

    /** mojmap 类名（dots）-> 宿主 obf internal name；无则 null。 */
    public String obfInternal(String mojmapFqcn) {
        String obf = classToObf.get(mojmapFqcn);
        return obf;
    }

    /** 校验下载文件的 SHA1。 */
    public static boolean sha1Matches(Path file, String expected) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                }
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString().equalsIgnoreCase(expected);
        } catch (Exception e) {
            return false;
        }
    }

    public int sizeSummary() {
        return classToObf.size();
    }

    @Override
    public String toString() {
        return "ProguardMappings{classes=" + classToObf.size() + ", members=" + memberToObf.size() + "}";
    }

    private static final Map<String, String> DESC_CACHE = new ConcurrentHashMap<>();

    static {
        // 常用 primitive 描述符缓存（避免重复拼接）
        DESC_CACHE.put("int", "I");
        DESC_CACHE.put("boolean", "Z");
        DESC_CACHE.put("void", "V");
        Locale l = Locale.ROOT; // 保持与宿主无关的稳定行为
    }
}
