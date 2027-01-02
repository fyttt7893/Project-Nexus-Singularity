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
import java.util.HashSet;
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
 *       按宿主版本消歧同名 mojmap 类的前向映射）。SA-1.1 起 {@code 1.21.1}
 *       块为 Mojang 官方 client 映射全量（约 12 万条，由
 *       {@code tools/gen_runtime_mappings.py} 幂等生成），Mixin refmap 目标类/
 *       {@code @Inject} 方法名重映射由此表驱动。</li>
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
    /** obf → mojmap（反向表：完整，宿主版本行优先）。 */
    private final Map<String, String> obfToMojmap = new HashMap<>();
    /** mojmap → obf（前向表：仅宿主版本选中的行，消歧后无歧义）。 */
    private final Map<String, String> mojmapToObf = new HashMap<>();
    /** key = owner + "::" + mojmap成员名 → obf 成员名（owner 双形态键）。 */
    private final Map<String, Member> methodsByMojmap = new HashMap<>();
    private final Map<String, Member> fieldsByMojmap = new HashMap<>();
    /** 同名不同 obf 的重载成员精确表（key = owner::name::desc → obf 名）。 */
    private final Map<String, String> methodsByDesc = new HashMap<>();
    private final Map<String, String> fieldsByDesc = new HashMap<>();
    /** mojmap 成员名 → 唯一 obf 结果（owner 缺省时的保守全局查找预索引）。 */
    private final Map<String, Member> soleMethods = new HashMap<>();
    private final Map<String, Member> soleFields = new HashMap<>();
    /** 全表内有多种 obf 结果的成员名（owner 缺省时拒绝映射）。 */
    private final Set<String> ambiguousMethods = new HashSet<>();
    private final Set<String> ambiguousFields = new HashSet<>();

    private int entryCount;
    private int classEntryCount;
    private int memberEntryCount;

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
        // SA-1.1：全量表（1.21.1 块约 12 万行）下的高速解析——手工 indexOf 扫描，
        // 不用 String.split/正则（8MB 表实测远低于 2s 预算），行格式与旧版完全兼容。
        String currentVersion = null;
        String ownerObf = null;
        String ownerMojmap = null;
        int len = tiny.length();
        int i = 0;
        while (i < len) {
            int eol = tiny.indexOf('\n', i);
            if (eol < 0) {
                eol = len;
            }
            int s = i;
            int e = eol;
            i = eol + 1;
            while (s < e && tiny.charAt(s) <= ' ') {
                s++;
            }
            while (e > s && tiny.charAt(e - 1) <= ' ') {
                e--;
            }
            if (s >= e) {
                continue;
            }
            char c0 = tiny.charAt(s);
            if (c0 == '#') {
                // 「# version <v>」标记行：后续行的宿主版本归属
                if (tiny.startsWith("# version ", s)) {
                    currentVersion = tiny.substring(s + "# version ".length(), e).trim();
                }
                continue;
            }
            int t1 = tiny.indexOf('\t', s);
            if (t1 < 0 || t1 >= e || t1 - s != 1) {
                continue; // 头行 v1/official/named 与未知行静默跳过（容错：绝不抛异常）
            }
            boolean isClass = c0 == 'c';
            boolean isMethod = c0 == 'm';
            if (!isClass && !isMethod && c0 != 'f') {
                continue;
            }
            int t2 = tiny.indexOf('\t', t1 + 1);
            if (t2 < 0 || t2 >= e) {
                continue;
            }
            int t3 = tiny.indexOf('\t', t2 + 1);
            boolean hasDesc = t3 >= 0 && t3 < e;
            String col1 = tiny.substring(t1 + 1, t2);
            String col2 = tiny.substring(t2 + 1, hasDesc ? t3 : e);
            if (isClass) {
                String obf = internal(col1);
                String mojmap = internal(col2);
                classRows.add(new ClassRow(currentVersion, obf, mojmap));
                ownerObf = obf;
                ownerMojmap = mojmap;
                classEntryCount++;
                entryCount++;
            } else {
                if (ownerObf == null) {
                    continue; // 成员行归属其上方最近的类行（owner）
                }
                String desc = hasDesc ? tiny.substring(t3 + 1, e) : null;
                memberRows.add(new MemberRow(currentVersion, ownerObf, ownerMojmap,
                        col1, col2, desc, isMethod));
                memberEntryCount++;
                entryCount++;
            }
        }
    }

    /**
     * 前向映射消歧：同一 mojmap 名在多个版本有不同 obf 名（TitleScreen 五宿主），
     * 优先级 = 宿主版本精确匹配 > obf 类资源可见 > 首行。SA-1.1 全量表下 obf 短名
     * 跨版本会撞名（1.16.5 TitleScreen=doy 与 1.21.1 WallHangingSignBlock=doy），
     * 故成员表/反向表采用两遍写入：非宿主版本行先写，宿主版本行后写覆盖——
     * 运行宿主上 obf 名的事实语义恒以宿主版本行为准。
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
        for (int pass = 0; pass < 2; pass++) {
            for (MemberRow row : memberRows) {
                boolean hostRow = hostVersion != null && hostVersion.equals(row.version);
                if (hostRow != (pass == 1)) {
                    continue;
                }
                // obf-owner 键：全量注册（非宿主版本 owner 的事实映射仍正确，
                // 如 mapMethodName(doy, init) -> b；宿主行后写覆盖撞名行）
                registerMember(row, memberKey(row.ownerObf, row.mojmapName));
                // mojmap-owner 键：同名 mojmap 类多版本多 obf 名，仅注册宿主选中行
                ClassRow owner = chosen.get(row.ownerMojmap);
                if (owner != null && owner.obf.equals(row.ownerObf)) {
                    registerMember(row, memberKey(row.ownerMojmap, row.mojmapName));
                }
            }
        }
        // 反向类表：完整注册，宿主版本行最后写入（宿主优先，其余保持文件序）
        for (int pass = 0; pass < 2; pass++) {
            for (ClassRow row : classRows) {
                boolean hostRow = hostVersion != null && hostVersion.equals(row.version);
                if (hostRow == (pass == 1)) {
                    obfToMojmap.put(row.obf, row.mojmap);
                }
            }
        }
        // owner 缺省时的保守全局查找预索引（全量表下把 O(n) 线扫降为 O(1)）
        for (MemberRow row : memberRows) {
            Map<String, Member> sole = row.method ? soleMethods : soleFields;
            Set<String> ambiguous = row.method ? ambiguousMethods : ambiguousFields;
            Member prev = sole.get(row.mojmapName);
            if (prev != null && !prev.obfName.equals(row.obfName)) {
                ambiguous.add(row.mojmapName);
            }
            sole.put(row.mojmapName, new Member(row.obfName, row.desc));
        }
        // 行列表仅加载期使用，索引建成后释放（全量表下节省约 20MB 常驻内存）
        classRows.clear();
        memberRows.clear();
    }

    /**
     * 成员登记（owner::name 主表 + 重载精确表）。同名同 obf 多 desc（桥接/合成
     * 复制方法）→ desc 置 null 通配（任一 desc 映射到同一 obf 名均正确）；
     * 同名不同 obf（真重载，如 Util.logAndPauseIfInIde 的 b/a）→ 双双登记
     * owner::name::desc 精确表，查询时 desc 精确命中优先、未命中回退主表。
     */
    private void registerMember(MemberRow row, String key) {
        Map<String, Member> table = row.method ? methodsByMojmap : fieldsByMojmap;
        Map<String, String> exact = row.method ? methodsByDesc : fieldsByDesc;
        Member prev = table.get(key);
        if (prev != null && !row.obfName.equals(prev.obfName)) {
            if (prev.desc != null) {
                exact.put(key + "::" + prev.desc, prev.obfName);
            }
            if (row.desc != null) {
                exact.put(key + "::" + row.desc, row.obfName);
            }
            table.put(key, new Member(row.obfName, row.desc));
            return;
        }
        if (prev == null) {
            table.put(key, new Member(row.obfName, row.desc));
        } else if (prev.desc != null && row.desc != null && !prev.desc.equals(row.desc)) {
            table.put(key, new Member(row.obfName, null)); // 同 obf 名多 desc：通配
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
            // V9.7 根修：RemapperChain 是 MixinEnvironment 实例级（每相位一份），
            // 而配置/注入器在 DEFAULT 相位读链——只挂 getCurrentEnvironment()
            // （boot 期 = PREINIT）会导致 DEFAULT 链为空：目标类名与注入成员名
            // 全部不重映射（SA-2.1 自检实证：PREINIT size=1 / INIT size=0 /
            // DEFAULT size=0）。此处对 PREINIT/INIT/DEFAULT 三相位全部挂载（幂等）。
            int mounted = 0;
            java.util.Set<String> seenEnv = new java.util.HashSet<>();
            for (org.spongepowered.asm.mixin.MixinEnvironment.Phase phase
                    : new org.spongepowered.asm.mixin.MixinEnvironment.Phase[] {
                        org.spongepowered.asm.mixin.MixinEnvironment.Phase.PREINIT,
                        org.spongepowered.asm.mixin.MixinEnvironment.Phase.INIT,
                        org.spongepowered.asm.mixin.MixinEnvironment.Phase.DEFAULT }) {
                try {
                    org.spongepowered.asm.mixin.MixinEnvironment env =
                            org.spongepowered.asm.mixin.MixinEnvironment.getEnvironment(phase);
                    if (env == null) {
                        continue;
                    }
                    // 相位环境可能是同一实例（按实例 identity 去重，防重复挂载）
                    if (!seenEnv.add(Integer.toString(System.identityHashCode(env)))) {
                        continue;
                    }
                    env.getRemappers().add(r);
                    mounted++;
                } catch (Throwable phaseFailure) {
                    NexusLogger.warn("NexusIRemapper: mount failed for phase " + phase
                            + ": " + phaseFailure);
                }
            }
            if (mounted == 0) {
                NexusLogger.warn("NexusIRemapper: no phase environment accepted the remapper"
                        + " — runtime remap NOT mounted");
                return false;
            }
        } catch (Throwable t) {
            NexusLogger.warn("NexusIRemapper: environment mount failed: " + t);
            return false;
        }
        active = r;
        NexusLogger.info("[NEXUS] Runtime IRemapper active: " + r.entryCount
                + " mappings (" + r.classEntryCount + " classes, "
                + r.memberEntryCount + " members), host="
                + (hostVersion == null ? "unknown" : hostVersion));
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

    // ---------------- R2-1 任务 C：纯 JVM 自检 ----------------

    /**
     * R2-1 任务 C：纯 JVM 静态自检（不挂载、不触碰 MixinEnvironment，任何类路径可跑）。
     * 断言面：
     * <ul>
     *   <li>内置表可加载（SA-1.1 全量化后 ≥1000 条类+成员，实测约 12 万）；</li>
     *   <li>正向 {@code map(TitleScreen)=fof} 与反向 {@code unmap(fof)=TitleScreen}
     *       双向一致（fof → TitleScreen → fof 往返闭合）；</li>
     *   <li>{@code mapDesc/unmapDesc} 描述符双向（含 1.21.1 服务端 DedicatedServer/apn）；</li>
     *   <li>未知名/未知成员/未知描述符<strong>绝抛不出异常</strong>：一律原名直通
     *       （map/unmap/mapDesc/unmapDesc/mapMethodName/mapFieldName 含 null/空输入）；</li>
     *   <li>owner 作用域成员消歧（fof::init→aT_、doy::init→b、DedicatedServer::initServer→e）
     *       与 desc 不匹配回退。</li>
     * </ul>
     * 打印并返回单行 {@code [NEXUS] IRemapper selftest PASS/FAIL: <详情>}。
     */
    public static String selfTest() {
        java.util.List<String> fails = new ArrayList<>();
        int entries = 0;
        try {
            NexusIRemapper r = load("1.21.1");
            entries = r.entryCount;
            if (entries < 1000) {
                fails.add("entryCount=" + entries + " (<1000, expected SA-1.1 full 1.21.1 table)");
            }
            // fof -> TitleScreen -> fof 往返（反向 unmap + 正向 map，双形态名）。
            // 形态语义：输入无点号的短 obf 名按 internal（斜杠）形态返回 mojmap 名
            // （Mixin 变换器域工作名即 internal 形态；unmapDesc 内部亦按此拼装）。
            String moj = r.unmap("fof");
            if (!"net/minecraft/client/gui/screens/TitleScreen".equals(moj)) {
                fails.add("unmap(fof)=" + moj);
            }
            String back = r.map("net.minecraft.client.gui.screens.TitleScreen");
            if (!"fof".equals(back)) {
                fails.add("map(TitleScreen)=" + back);
            }
            String internalBack = r.map("net/minecraft/client/gui/screens/TitleScreen");
            if (!"fof".equals(internalBack)) {
                fails.add("map(TitleScreen internal-form)=" + internalBack);
            }
            // desc 双向（客户端 TitleScreen + 服务端 DedicatedServer）
            String d1 = r.mapDesc("(Lnet/minecraft/client/gui/screens/TitleScreen;)V");
            if (!"(Lfof;)V".equals(d1)) {
                fails.add("mapDesc=" + d1);
            }
            String d2 = r.unmapDesc("(Lfof;)V");
            if (!"(Lnet/minecraft/client/gui/screens/TitleScreen;)V".equals(d2)) {
                fails.add("unmapDesc(fof)=" + d2);
            }
            String d3 = r.unmapDesc("(Lapn;)V");
            if (!"(Lnet/minecraft/server/dedicated/DedicatedServer;)V".equals(d3)) {
                fails.add("unmapDesc(apn)=" + d3);
            }
            // 未知名直通（绝不抛异常，原名返回）
            if (!"com/example/NoSuchClass".equals(r.map("com/example/NoSuchClass"))) {
                fails.add("map(unknown) not passthrough");
            }
            if (!"zzz_not_a_known_obf".equals(r.unmap("zzz_not_a_known_obf"))) {
                fails.add("unmap(unknown) not passthrough");
            }
            if (!"(Ljava/lang/String;)V".equals(r.mapDesc("(Ljava/lang/String;)V"))) {
                fails.add("mapDesc(unknown) not passthrough");
            }
            if (!"noSuchMethod".equals(r.mapMethodName(
                    "net/minecraft/whatever/Unknown", "noSuchMethod", "()V"))) {
                fails.add("mapMethodName(unknown) not passthrough");
            }
            if (!"noSuchField".equals(r.mapFieldName(
                    "net/minecraft/whatever/Unknown", "noSuchField", "I"))) {
                fails.add("mapFieldName(unknown) not passthrough");
            }
            // null/空输入安全（红线：任何输入不抛异常）
            if (r.map(null) != null || !"".equals(r.unmap("")) || r.mapDesc(null) != null
                    || r.mapMethodName(null, null, null) != null) {
                fails.add("null/empty handling wrong");
            }
            // owner 作用域成员消歧（R1 断言面回归）
            if (!"aT_".equals(r.mapMethodName(
                    "net.minecraft.client.gui.screens.TitleScreen", "init", "()V"))) {
                fails.add("mapMethodName(TitleScreen,init)!=" + r.mapMethodName(
                        "net.minecraft.client.gui.screens.TitleScreen", "init", "()V"));
            }
            if (!"b".equals(r.mapMethodName("doy", "init", "()V"))) {
                fails.add("mapMethodName(doy,init)!=" + r.mapMethodName("doy", "init", "()V"));
            }
            if (!"e".equals(r.mapMethodName(
                    "net.minecraft.server.dedicated.DedicatedServer", "initServer", "()Z"))) {
                fails.add("mapMethodName(DedicatedServer,initServer)!=" + r.mapMethodName(
                        "net.minecraft.server.dedicated.DedicatedServer", "initServer", "()Z"));
            }
            // desc 不匹配：宁可不映射，绝不映射错
            if (!"init".equals(r.mapMethodName("fof", "init", "(I)V"))) {
                fails.add("desc-mismatch should passthrough, got "
                        + r.mapMethodName("fof", "init", "(I)V"));
            }
            // SA-1.1 全量表回归：1.21.1 块非 TitleScreen 家族的任意类/成员也必须可映射
            String wall = r.map("net.minecraft.world.level.block.WallHangingSignBlock");
            if (!"doy".equals(wall)) {
                fails.add("map(WallHangingSignBlock)=" + wall);
            }
            // 宿主版本优先的反向表：host=1.21.1 时 obf 短名 doy 事实上是
            // WallHangingSignBlock（1.16.5 的 doy=TitleScreen 被宿主行覆盖）
            String unmapDoy = r.unmap("doy");
            if (!"net/minecraft/world/level/block/WallHangingSignBlock".equals(unmapDoy)) {
                fails.add("unmap(doy)=" + unmapDoy);
            }
            String tick = r.mapMethodName(
                    "net.minecraft.client.gui.screens.TitleScreen", "tick", "()V");
            if (!"e".equals(tick)) {
                fails.add("mapMethodName(TitleScreen,tick)=" + tick);
            }
            // 同名不同 obf 的真重载：desc 精确表消歧（Util.logAndPauseIfInIde b/a）
            String ov1 = r.mapMethodName(
                    "net.minecraft.Util", "logAndPauseIfInIde", "(Ljava/lang/String;)V");
            if (!"b".equals(ov1)) {
                fails.add("overload-1 mapMethodName=" + ov1);
            }
            String ov2 = r.mapMethodName("net.minecraft.Util", "logAndPauseIfInIde",
                    "(Ljava/lang/String;Ljava/lang/Throwable;)V");
            if (!"a".equals(ov2)) {
                fails.add("overload-2 mapMethodName=" + ov2);
            }
        } catch (Throwable t) {
            fails.add("unexpected exception: " + t);
        }
        String line = fails.isEmpty()
                ? "[NEXUS] IRemapper selftest PASS: entries=" + entries
                        + ", fof<->TitleScreen roundtrip ok, desc map/unmap ok (fof/apn),"
                        + " unknown passthrough ok, owner-scoped members ok (fof.aT_/doy.b/apn.e),"
                        + " full-table ok (WallHangingSignBlock=doy, overload desc disambiguation)"
                : "[NEXUS] IRemapper selftest FAIL: entries=" + entries
                        + "; " + String.join("; ", fails);
        System.out.println(line);
        return line;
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
                String base = memberKey(internal(owner), name);
                if (desc != null) {
                    // 重载精确表：同名不同 obf 的 desc 消歧（如 Util.logAndPauseIfInIde）
                    String exact = methodsByDesc.get(base + "::" + desc);
                    if (exact != null) {
                        return exact;
                    }
                }
                mapped = methodsByMojmap.get(base);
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
                String base = memberKey(internal(owner), name);
                if (desc != null) {
                    String exact = fieldsByDesc.get(base + "::" + desc);
                    if (exact != null) {
                        return exact;
                    }
                }
                mapped = fieldsByMojmap.get(base);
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

    /** owner 缺省时的保守全局查找：该成员名在整表内仅一种 obf 结果才映射（预索引）。 */
    private Member soleMethodByName(String mojmapName) {
        if (ambiguousMethods.contains(mojmapName)) {
            return null;
        }
        return soleMethods.get(mojmapName);
    }

    private Member soleFieldByName(String mojmapName) {
        if (ambiguousFields.contains(mojmapName)) {
            return null;
        }
        return soleFields.get(mojmapName);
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
