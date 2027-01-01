package nexus.translate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.spongepowered.asm.mixin.extensibility.IRemapper;

import nexus.core.NexusLogger;

/**
 * R1-1（任务 B）：Mixin 运行时 {@link IRemapper} 实现——mojmap 开发名与宿主混淆名
 * 之间的运行时重映射，根冶真实混淆宿主上「mojmap 目标类在 PREPARE 期不可解析」。
 *
 * <p>数据源（优先级）：</p>
 * <ol>
 *   <li>{@code -Dmixin.env.refMapRemappingFile=<外部tiny路径>} 外部表（存在该
 *       属性时覆盖内置表；文件缺失/损坏则回退内置表并告警）；</li>
 *   <li>内置资源 {@code /nexus/obf/runtime_mappings.tiny}（tiny v1：首行
 *       {@code v1\tofficial\tnamed}，类行 {@code c\t<obf>\t<mojmap>}，成员行
 *       {@code m\t<obf>\t<mojmap>\t<desc>}，字段行 {@code f} 同构；成员行归属
 *       其上方最近的类行，owner 作用域消歧；{@code # version <v>} 标记行供
 *       按宿主版本消歧同名 mojmap 类的前向映射）。</li>
 * </ol>
 *
 * <p>方向（与 Fabric MixinService 语义一致：开发名 = mojmap，运行名 = 宿主 obf）：</p>
 * <ul>
 *   <li>{@code map/mapDesc/mapMethodName/mapFieldName}：mojmap → obf（未知一律
 *       原样返回，任何输入都不抛异常）；</li>
 *   <li>{@code unmap/unmapDesc}：obf → mojmap（反向）。</li>
 * </ul>
 *
 * <p>挂载路径：javap 实测（lib/sponge-mixin.jar）
 * {@code org.spongepowered.asm.mixin.extensibility.IRemapper} 为独立接口、
 * <b>不</b> extends {@code org.spongepowered.asm.service.IMixinInternal}，故不经
 * {@code IMixinService.offer(IMixinInternal)} 挂载；标准入口是
 * {@code MixinEnvironment.getCurrentEnvironment().getRemappers().add(this)}
 * （{@code RemapperChain.add(IRemapper)}，与 MixinEnvironment#getRemappers 的
 * javap 面一致）。</p>
 *
 * <p>兜底层：{@link #openAliasResource} 供 NexusMixinService 的
 * {@code getResourceAsStream/getClassBytes} 在 mojmap 资源名原生不可见时透明
 * 返回宿主 obf 类字节码（如 {@code TitleScreen.class → fof.class}），直接消灭
 * PREPARE 期 "target was not found"。</p>
 */
public final class NexusIRemapper implements IRemapper {

    private static final String BUILTIN_RESOURCE = "/nexus/obf/runtime_mappings.tiny";
    private static final String EXT_FILE_PROPERTY = "mixin.env.refMapRemappingFile";

    /** 已挂载实例（null = 未挂载，兜底层直通）。 */
    private static volatile NexusIRemapper active;

    /** 兜底层别名解析日志去重（每个资源名只记一次）。 */
    private static final Set<String> ALIAS_LOGGED = ConcurrentHashMap.newKeySet();

    // ---------------- 表结构 ----------------

    private static final class Member {
        final String obfName;
        final String desc;

        Member(String obfName, String desc) {
            this.obfName = obfName;
            this.desc = desc;
        }
    }

    private static final class ClassRow {
        final String version;
        final String obf;
        final String mojmap;

        ClassRow(String version, String obf, String mojmap) {
            this.version = version;
            this.obf = obf;
            this.mojmap = mojmap;
        }
    }

    private static final class MemberRow {
        final String version;
        final String ownerObf;
        final String ownerMojmap;
        final String obfName;
        final String mojmapName;
        final String desc;
        final boolean method;

        MemberRow(String version, String ownerObf, String ownerMojmap,
                String obfName, String mojmapName, String desc, boolean method) {
            this.version = version;
            this.ownerObf = ownerObf;
            this.ownerMojmap = ownerMojmap;
            this.obfName = obfName;
            this.mojmapName = mojmapName;
            this.desc = desc;
            this.method = method;
        }
    }

    private final List<ClassRow> classRows = new ArrayList<>();
    private final List<MemberRow> memberRows = new ArrayList<>();
    /** obf → mojmap（反向表：完整，无歧义）。 */
    private final Map<String, String> obfToMojmap = new HashMap<>();
    /** mojmap → obf（前向表：仅宿主版本选中的行，消歧后无歧义）。 */
    private final Map<String, String> mojmapToObf = new HashMap<>();
    /** key = owner + "::" + mojmap成员名 → obf 成员名（owner 双形态键）。 */
    private final Map<String, Member> methodsByMojmap = new HashMap<>();
    private final Map<String, Member> fieldsByMojmap = new HashMap<>();

    private int entryCount;

    private NexusIRemapper() {
    }

    // ---------------- 加载 ----------------

    /**
     * 解析 tiny 表（内置或外部覆盖）并按宿主版本消歧前向映射。
     * 空表安全：entryCount == 0 时不挂载（调用方 {@link #activate} 处理）。
     */
    static NexusIRemapper load(String hostVersion) {
        NexusIRemapper r = new NexusIRemapper();
        String ext = System.getProperty(EXT_FILE_PROPERTY);
        boolean loaded = false;
        if (ext != null && !ext.isEmpty()) {
            try {
                Path p = Paths.get(ext);
                if (Files.isRegularFile(p)) {
                    r.parse(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
                    loaded = true;
                    NexusLogger.info("NexusIRemapper: external table loaded from "
                            + EXT_FILE_PROPERTY + "=" + ext + " (" + r.entryCount + " entries)");
                } else {
                    NexusLogger.warn("NexusIRemapper: -D" + EXT_FILE_PROPERTY + "=" + ext
                            + " is not a regular file, falling back to builtin table");
                }
            } catch (Throwable t) {
                NexusLogger.warn("NexusIRemapper: external table load failed: " + t);
            }
        }
        if (!loaded) {
            try (InputStream in = NexusIRemapper.class.getResourceAsStream(BUILTIN_RESOURCE)) {
                if (in != null) {
                    r.parse(new String(readAll(in), StandardCharsets.UTF_8));
                }
            } catch (Throwable t) {
                NexusLogger.warn("NexusIRemapper: builtin table load failed: " + t);
            }
        }
        r.resolveForward(hostVersion);
        return r;
    }

    private void parse(String tiny) {
        String currentVersion = null;
        String ownerObf = null;
        String ownerMojmap = null;
        for (String raw : tiny.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("#")) {
                // 「# version <v>」标记行：后续行的宿主版本归属
                if (line.startsWith("# version ")) {
                    currentVersion = line.substring("# version ".length()).trim();
                }
                continue;
            }
            String[] cols = line.split("\t");
            if (cols.length >= 3 && "c".equals(cols[0])) {
                String obf = internal(cols[1]);
                String mojmap = internal(cols[2]);
                classRows.add(new ClassRow(currentVersion, obf, mojmap));
                ownerObf = obf;
                ownerMojmap = mojmap;
                entryCount++;
            } else if ((cols.length >= 3 && ("m".equals(cols[0]) || "f".equals(cols[0])))
                    && ownerObf != null) {
                boolean method = "m".equals(cols[0]);
                String obfName = cols[1];
                String mojmapName = cols[2];
                String desc = cols.length >= 4 ? cols[3] : null;
                memberRows.add(new MemberRow(currentVersion, ownerObf, ownerMojmap,
                        obfName, mojmapName, desc, method));
                entryCount++;
            }
            // 头行 v1/official/named 与未知行静默跳过（容错：绝不抛异常）
        }
    }

    /**
     * 前向映射消歧：同一 mojmap 名在多个版本有不同 obf 名（TitleScreen 五宿主），
     * 优先级 = 宿主版本精确匹配 > obf 类资源可见 > 首行。
     */
    private void resolveForward(String hostVersion) {
        Map<String, ClassRow> chosen = new HashMap<>();
        for (ClassRow row : classRows) {
            ClassRow prev = chosen.get(row.mojmap);
            if (prev == null || better(row, prev, hostVersion)) {
                chosen.put(row.mojmap, row);
            }
        }
        for (ClassRow row : chosen.values()) {
            mojmapToObf.put(row.mojmap, row.obf);
        }
        for (MemberRow row : memberRows) {
            Map<String, Member> table = row.method ? methodsByMojmap : fieldsByMojmap;
            Member m = new Member(row.obfName, row.desc);
            // obf-owner 键：obf 短名跨版本全局唯一，全量注册（非宿主版本 owner
            // 的事实映射仍正确，如 mapMethodName(doy, init) -> b）
            table.put(memberKey(row.ownerObf, row.mojmapName), m);
            // mojmap-owner 键：同名 mojmap 类多版本多 obf 名，仅注册宿主选中行
            ClassRow owner = chosen.get(row.ownerMojmap);
            if (owner != null && owner.obf.equals(row.ownerObf)) {
                table.put(memberKey(row.ownerMojmap, row.mojmapName), m);
            }
        }
        // 反向类表：完整注册（obf 短名全局唯一，无歧义）
        for (ClassRow row : classRows) {
            obfToMojmap.put(row.obf, row.mojmap);
        }
    }

    private static boolean better(ClassRow candidate, ClassRow prev, String hostVersion) {
        boolean candMatch = hostVersion != null && hostVersion.equals(candidate.version);
        boolean prevMatch = hostVersion != null && hostVersion.equals(prev.version);
        if (candMatch != prevMatch) {
            return candMatch;
        }
        return resourceVisible(candidate.obf + ".class") && !resourceVisible(prev.obf + ".class");
    }

    // ---------------- 挂载 ----------------

    /**
     * 挂载到当前 MixinEnvironment 的 RemapperChain（幂等）。
     * 成功时打印 {@code [NEXUS] Runtime IRemapper active: <N> mappings, host=<版本>}。
     */
    public static synchronized boolean activate(String hostVersion) {
        if (active != null) {
            return true;
        }
        NexusIRemapper r = load(hostVersion);
        if (r.entryCount == 0) {
            NexusLogger.warn("NexusIRemapper: no mappings available (builtin table "
                    + "missing/empty) — runtime remapper NOT mounted");
            return false;
        }
        try {
            org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment()
                    .getRemappers().add(r);
        } catch (Throwable t) {
            NexusLogger.warn("NexusIRemapper: environment mount failed: " + t);
            return false;
        }
        active = r;
        NexusLogger.info("[NEXUS] Runtime IRemapper active: " + r.entryCount
                + " mappings, host=" + (hostVersion == null ? "unknown" : hostVersion));
        return true;
    }

    /** 当前挂载实例（未挂载返回 null；兜底层据此直通）。 */
    public static NexusIRemapper active() {
        return active;
    }

    /** 表条目数（类 + 成员）。 */
    public int mappingCount() {
        return entryCount;
    }

    // ---------------- IRemapper（方向：map* = mojmap→obf；unmap* = obf→mojmap） ----------------

    @Override
    public String mapMethodName(String owner, String name, String desc) {
        try {
            if (name == null || name.isEmpty()) {
                return name;
            }
            Member mapped = null;
            if (owner != null && !owner.isEmpty()) {
                String o = internal(owner);
                mapped = methodsByMojmap.get(memberKey(o, name));
            }
            if (mapped == null) {
                // owner 缺省/未知：仅当该成员名全局无歧义时才映射
                mapped = soleMethodByName(name);
            }
            if (mapped == null) {
                return name;
            }
            if (desc != null && mapped.desc != null && !desc.equals(mapped.desc)) {
                return name; // 描述符不匹配：宁可不映射，绝不映射错
            }
            return mapped.obfName;
        } catch (Throwable t) {
            return name; // 红线：绝不抛异常
        }
    }

    @Override
    public String mapFieldName(String owner, String name, String desc) {
        try {
            if (name == null || name.isEmpty()) {
                return name;
            }
            Member mapped = null;
            if (owner != null && !owner.isEmpty()) {
                String o = internal(owner);
                mapped = fieldsByMojmap.get(memberKey(o, name));
            }
            if (mapped == null) {
                mapped = soleFieldByName(name);
            }
            if (mapped == null) {
                return name;
            }
            if (desc != null && mapped.desc != null && !desc.equals(mapped.desc)) {
                return name;
            }
            return mapped.obfName;
        } catch (Throwable t) {
            return name;
        }
    }

    @Override
    public String map(String name) {
        try {
            if (name == null || name.isEmpty()) {
                return name;
            }
            String mapped = mojmapToObf.get(internal(name));
            if (mapped == null) {
                return name; // 未知类：原名返回
            }
            return name.indexOf('.') >= 0 ? mapped.replace('/', '.') : mapped;
        } catch (Throwable t) {
            return name;
        }
    }

    @Override
    public String unmap(String name) {
        try {
            if (name == null || name.isEmpty()) {
                return name;
            }
            String mapped = obfToMojmap.get(internal(name));
            if (mapped == null) {
                return name;
            }
            return name.indexOf('.') >= 0 ? mapped.replace('/', '.') : mapped;
        } catch (Throwable t) {
            return name;
        }
    }

    @Override
    public String mapDesc(String desc) {
        try {
            return remapDesc(desc, true);
        } catch (Throwable t) {
            return desc;
        }
    }

    @Override
    public String unmapDesc(String desc) {
        try {
            return remapDesc(desc, false);
        } catch (Throwable t) {
            return desc;
        }
    }

    private String remapDesc(String desc, boolean forward) {
        if (desc == null || desc.isEmpty() || desc.indexOf('L') < 0) {
            return desc;
        }
        StringBuilder out = new StringBuilder(desc.length() + 16);
        int i = 0;
        while (i < desc.length()) {
            char c = desc.charAt(i);
            if (c == 'L') {
                int semi = desc.indexOf(';', i);
                if (semi < 0) {
                    out.append(desc, i, desc.length());
                    break;
                }
                String cls = desc.substring(i + 1, semi);
                String mapped = forward ? map(cls) : unmap(cls);
                out.append('L').append(internal(mapped)).append(';');
                i = semi + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    // ---------------- 兜底层（NexusMixinService 使用） ----------------

    /**
     * mojmap 资源名原生不可见时透明映射到宿主 obf 类字节码：
     * {@code net/minecraft/client/gui/screens/TitleScreen.class → fof.class}
     * （反向 {@code fof.class → TitleScreen.class} 仅在 obf 名存在且 mojmap 类
     * 不可见时生效）。无可用别名返回 null（调用方按原生缺失处理）。
     */
    public static InputStream openAliasResource(String resourceName) {
        NexusIRemapper r = active;
        if (r == null || resourceName == null || !resourceName.endsWith(".class")) {
            return null;
        }
        String cls = resourceName.substring(0, resourceName.length() - ".class".length());
        String forward = r.map(cls);
        String reverse = r.unmap(cls);
        InputStream viaForward = openAlias(r, cls, forward);
        if (viaForward != null) {
            return viaForward;
        }
        return openAlias(r, cls, reverse);
    }

    private static InputStream openAlias(NexusIRemapper r, String fromClass, String toClass) {
        if (toClass == null || toClass.equals(fromClass)) {
            return null;
        }
        String resource = internal(toClass) + ".class";
        InputStream in = openDirect(resource);
        if (in != null) {
            if (ALIAS_LOGGED.add(fromClass)) {
                NexusLogger.info("[NEXUS] Runtime IRemapper alias: "
                        + internal(fromClass) + ".class -> " + resource
                        + " (mojmap name transparently resolved to obf host class)");
            }
            return in;
        }
        return null;
    }

    private static InputStream openDirect(String resource) {
        ClassLoader app = NexusIRemapper.class.getClassLoader();
        InputStream in = app.getResourceAsStream(resource);
        if (in != null) {
            return in;
        }
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        if (ctx != null && ctx != app) {
            in = ctx.getResourceAsStream(resource);
            if (in != null) {
                return in;
            }
        }
        ClassLoader sys = ClassLoader.getSystemClassLoader();
        return sys == null || sys == app ? null : sys.getResourceAsStream(resource);
    }

    private static boolean resourceVisible(String resource) {
        return openDirect(resource) != null;
    }

    // ---------------- 工具 ----------------

    private static String internal(String name) {
        return name == null ? "" : name.replace('.', '/');
    }

    private static String memberKey(String owner, String member) {
        return internal(owner) + "::" + member;
    }

    /** owner 缺省时的保守全局查找：该成员名在整表内仅一种 obf 结果才映射。 */
    private Member soleMethodByName(String mojmapName) {
        Member found = null;
        for (MemberRow row : memberRows) {
            if (!row.method || !row.mojmapName.equals(mojmapName)) {
                continue;
            }
            if (found != null && !found.obfName.equals(row.obfName)) {
                return null; // 歧义（如多版本同名）：不映射
            }
            found = new Member(row.obfName, row.desc);
        }
        return found;
    }

    private Member soleFieldByName(String mojmapName) {
        Member found = null;
        for (MemberRow row : memberRows) {
            if (row.method || !row.mojmapName.equals(mojmapName)) {
                continue;
            }
            if (found != null && !found.obfName.equals(row.obfName)) {
                return null;
            }
            found = new Member(row.obfName, row.desc);
        }
        return found;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
