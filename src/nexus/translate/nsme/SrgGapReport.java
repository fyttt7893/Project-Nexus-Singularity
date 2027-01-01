package nexus.translate.nsme;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import nexus.translate.ForgeSrgRemapper;
import nexus.translate.ProguardMappings;

/**
 * SrgGapReport（R3-5 名下新文件）：真实模组 SRG 命名空间缺口检测器 + 离线缺口矩阵。
 *
 * 背景数据链（全部静态勘验，无运行期游戏依赖）：
 *  - /tmp/r3_5_scan.py 常量池扫描器产出 /tmp/r3_5_refs.tsv（56k 条 owner/name/desc
 *    成员引用：data/component_pool 66 jar + data/heavy_pool 8 jar，含 jarjar 内嵌）。
 *  - ForgeSrgRemapper 的 SRG 数据源（TinyRemapperIntegration.findTsrg →
 *    data/mappings/{mcp_config_V.zip | forge_tsrg_V.tsrg | joined_V.tsrg} +
 *    V_client_mappings.txt + 宿主 V_server_mappings.txt）。tsrg 仅 1.16.5/1.19.2/
 *    1.20.1 三版在位——其它版本 mod（1.18.2 create、1.12.2 SRParasites 等）链不可构建。
 *  - 产线链语义（NexusKernel 759-783）：仅 Ecosystem.FORGE 且 modVersion < 1.20.2
 *    （sidecar .nexus-meta modVersion）才 remapForgeSrgForHost + attachSrgChain。
 *    FABRIC 生态 jar（含 multiloader jar——EcosystemDetector.detect 优先
 *    fabric.mod.json）即使内含 SRG 成员引用也拿不到链 → NsmeBridgeSrgMember 冷桥。
 *
 * 缺口成因（对每条 resolveMethod/resolveField 返回 null 的引用逐级分类）：
 *  NO_TSRG_FOR_MOD_VERSION  mod 目标版无 tsrg / 无 client mappings（数据源缺口 → REQUESTS）
 *  ID_ABSENT_FROM_TSRG      srg id 不在 mod 版 joined.tsrg（era/patch 错配）
 *  MOD_PROGUARD_MISS        tsrg 有 id，但 mod 版 client.txt 逆索引缺
 *                           (mojmapOwner, obfMember, argsDesc) 键
 *  HOST_CLASS_ABSENT        宿主版映射无该 owner 类（典型：专用服 host 无 client-only
 *                           类——blaze3d/net.minecraft.client.*；此类缺口多数为
 *                           mod 客户端路径，服务端不触达）
 *  HOST_MEMBER_MISS         宿主有类但缺成员（跨版本更名/签名变更——NSME 主线可行动面）
 *  RESOLVER_FORM_MISS       三段数据全在位但运行期解析仍 null（owner/desc 形态变体——
 *                           NsmeBridgeSrgMember L1-L3 桥接扩展面）
 *  FABRIC_ECO_SRG_COLD      FABRIC 生态 jar 内含 SRG 成员引用而产线不挂 SRG 链
 *                           （multiloader jar 真实案例：collective-1.20.1，1012 条）
 *
 * 用法：
 *   java nexus.translate.nsme.SrgGapReport --selftest
 *   java nexus.translate.nsme.SrgGapReport <home> <refs.tsv> [hostVersion]
 *       [matrix.json] [gaps.tsv]
 *
 * 自检（--selftest）：合成微型 TSRG1/TSRG2 tsrg + 双版 ProGuard 映射（临时目录），
 * 断言各成因路径 + 正常解析，离线可复跑（无真实游戏依赖）。
 */
public final class SrgGapReport {

    /** 缺口成因（见类注释）。 */
    public enum GapCause {
        NO_TSRG_FOR_MOD_VERSION, ID_ABSENT_FROM_TSRG, MOD_PROGUARD_MISS,
        HOST_CLASS_ABSENT, HOST_MEMBER_MISS, RESOLVER_FORM_MISS,
        FABRIC_ECO_SRG_COLD
    }

    /** 单条缺口（owner/name/desc + 归属 jar + 成因）。 */
    public static final class Gap {
        public final String jar;
        public final String kind;
        public final String owner;
        public final String name;
        public final String desc;
        public final int count;
        public final GapCause cause;

        Gap(String jar, String kind, String owner, String name, String desc,
                int count, GapCause cause) {
            this.jar = jar;
            this.kind = kind;
            this.owner = owner;
            this.name = name;
            this.desc = desc;
            this.count = count;
            this.cause = cause;
        }

        @Override
        public String toString() {
            return jar + "\t" + cause + "\t" + kind + "\t" + owner + "\t"
                    + name + "\t" + desc + "\t" + count;
        }
    }

    /** joined.tsrg 成员索引：srgId -> [obfOwner, obfName, obfDesc]。 */
    static final class TsrgIndex {
        final Map<String, String[]> byId = new HashMap<>();
        boolean tsrg2;

        boolean has(String srgId) {
            return byId.containsKey(srgId);
        }

        static TsrgIndex load(Path tsrg) throws Exception {
            TsrgIndex out = parse(readTsrg(tsrg));
            if (out.byId.isEmpty()) {
                throw new IllegalStateException("no member lines parsed from " + tsrg);
            }
            return out;
        }

        static TsrgIndex parse(java.util.stream.Stream<String> lines) {
            TsrgIndex idx = new TsrgIndex();
            String[] obfOwner = {null};
            lines.forEach(line -> {
                if (line.isEmpty()) {
                    return;
                }
                if (line.charAt(0) != '\t') {
                    if (line.startsWith("tsrg2 ")) {
                        idx.tsrg2 = true;
                        return;
                    }
                    int sp = line.indexOf(' ');
                    if (sp > 0) {
                        obfOwner[0] = line.substring(0, sp);
                    }
                    return;
                }
                if (line.startsWith("\t\t") || obfOwner[0] == null) {
                    return; // static/lv 元行、无名类行
                }
                String[] tok = line.trim().split(" ");
                // v1 方法 "obf desc srg"、v2 方法 "obf desc srg id"；
                // v1 字段 "obf srg"、v2 字段 "obf srg id"——统一取前两/三列
                if (tok.length >= 2 && tok[1].startsWith("(")) {
                    if (tok.length >= 3 && isSrgId(tok[2])) {
                        idx.byId.putIfAbsent(tok[2],
                                new String[] {obfOwner[0], tok[0], tok[1]});
                    }
                } else if (isSrgId(tok[1])) {
                    idx.byId.putIfAbsent(tok[1], new String[] {obfOwner[0], tok[0], ""});
                }
            });
            return idx;
        }
    }

    /** 宽松 SRG 前缀判定（镜像 ForgeSrgRemapper.isSrgMemberName 语义）。 */
    static boolean isSrgId(String s) {
        return s.startsWith("func_") || s.startsWith("field_")
                || s.startsWith("m_") || s.startsWith("f_");
    }

    /** 严格 SRG 形态（带尾下划线——区分 Fabric intermediary field_1234）。 */
    static boolean isStrictSrgName(String s) {
        return s != null && s.endsWith("_") && isSrgId(s)
                && (s.startsWith("func_") || s.startsWith("m_")
                        || s.startsWith("field_") || s.startsWith("f_"));
    }

    /** tsrg 可能是 mcp_config zip（config/joined.tsrg）或已解出 .tsrg。 */
    static java.util.stream.Stream<String> readTsrg(Path p) throws Exception {
        if (p.getFileName().toString().endsWith(".zip")) {
            ZipFile zip = new ZipFile(p.toFile());
            ZipEntry found = null;
            for (java.util.Enumeration<? extends ZipEntry> e = zip.entries();
                    e.hasMoreElements();) {
                ZipEntry n = e.nextElement();
                if (n.getName().endsWith("joined.tsrg")) {
                    found = n;
                    break;
                }
            }
            if (found == null) {
                zip.close();
                throw new IllegalStateException("joined.tsrg not in " + p);
            }
            final ZipFile zf = zip;
            return new BufferedReader(new InputStreamReader(zip.getInputStream(found),
                    StandardCharsets.UTF_8)).lines().onClose(() -> {
                try {
                    zf.close();
                } catch (java.io.IOException ignored) {
                    // 静默关闭
                }
            });
        }
        return Files.newBufferedReader(p, StandardCharsets.UTF_8).lines();
    }

    // ============ 链构建（镜像 TinyRemapperIntegration.findTsrg + remapForgeSrgForHost） ============

    static Path findTsrg(Path home, String modVersion) {
        Path mappings = home.resolve("data").resolve("mappings");
        for (String cand : new String[] {
                "mcp_config_" + modVersion + ".zip",
                "forge_tsrg_" + modVersion + ".tsrg",
                "joined_" + modVersion + ".tsrg"}) {
            Path p = mappings.resolve(cand);
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }

    private static final Map<String, ForgeSrgRemapper> CHAIN_CACHE = new HashMap<>();
    private static final Map<String, TsrgIndex> TSRG_INDEX_CACHE = new HashMap<>();
    private static final Map<String, ProguardMappings> PROGUARD_CACHE = new HashMap<>();
    private static final Map<String, Map<String, String>> REVERSE_CACHE = new HashMap<>();

    /** 可构建链的 mod 版本（tsrg + client mappings 双在位）；null = 数据源缺口。 */
    static ForgeSrgRemapper chainFor(Path home, String modVersion, String hostVersion) {
        if (modVersion == null || modVersion.isEmpty()) {
            return null;
        }
        String key = modVersion + "->" + hostVersion;
        ForgeSrgRemapper hit = CHAIN_CACHE.get(key);
        if (hit != null) {
            return hit;
        }
        try {
            Path tsrg = findTsrg(home, modVersion);
            Path modProguard = home.resolve("data").resolve("mappings")
                    .resolve(modVersion + "_client_mappings.txt");
            Path hostProguard = home.resolve("data").resolve("mappings")
                    .resolve(hostVersion + "_server_mappings.txt");
            if (tsrg == null || !Files.isRegularFile(modProguard)
                    || !Files.isRegularFile(hostProguard)) {
                return null; // NO_TSRG_FOR_MOD_VERSION（数据面）
            }
            hit = ForgeSrgRemapper.build(tsrg, ProguardMappings.loadCached(modProguard),
                    ProguardMappings.loadCached(hostProguard));
        } catch (Throwable t) {
            System.err.println("chain build failed " + key + ": " + t);
            return null;
        }
        CHAIN_CACHE.put(key, hit);
        return hit;
    }

    static TsrgIndex tsrgIndexFor(Path home, String modVersion) throws Exception {
        TsrgIndex hit = TSRG_INDEX_CACHE.get(modVersion);
        if (hit != null) {
            return hit;
        }
        Path tsrg = findTsrg(home, modVersion);
        TsrgIndex idx = tsrg == null ? new TsrgIndex() : TsrgIndex.load(tsrg);
        TSRG_INDEX_CACHE.put(modVersion, idx);
        return idx;
    }

    static ProguardMappings proguardFor(Path home, String version) throws Exception {
        ProguardMappings hit = PROGUARD_CACHE.get(version);
        if (hit == null) {
            hit = ProguardMappings.loadCached(home.resolve("data").resolve("mappings")
                    .resolve(version + "_client_mappings.txt"));
            PROGUARD_CACHE.put(version, hit);
        }
        return hit;
    }

    /** mod 版成员逆索引：(mojmapOwnerDots, obfMember, argsDesc) -> mojmapName
     * （语义同 ForgeSrgRemapper.buildUncached 的 modMemberReverse——tsrg 成员行只有
     * obf 名，正向 memberToObf 键是 mojmap 名，必须走逆索引）。 */
    static Map<String, String> reverseFor(Path home, String modVersion) throws Exception {
        Map<String, String> hit = REVERSE_CACHE.get(modVersion);
        if (hit != null) {
            return hit;
        }
        Map<String, String> rev = new HashMap<>();
        ProguardMappings m = proguardFor(home, modVersion);
        for (Map.Entry<String, String> e : m.memberToObf.entrySet()) {
            String k = e.getKey(); // "mojmap.owner.Dots/name(args)"
            int slash = k.indexOf('/');
            int paren = k.indexOf('(');
            if (slash <= 0) {
                continue;
            }
            String owner = k.substring(0, slash);
            String name = paren > 0 ? k.substring(slash + 1, paren) : k.substring(slash + 1);
            String desc = paren > 0 ? k.substring(paren) : "";
            rev.put(owner + "/" + e.getValue() + desc, name);
        }
        REVERSE_CACHE.put(modVersion, rev);
        return rev;
    }

    // ============ 缺口诊断 ============

    static final class Ref {
        final String jar;
        final String pool;
        final String eco;
        final String ver;
        final String verSrc;
        final boolean field;
        final String owner;
        final String name;
        final String desc;
        int count;

        Ref(String jar, String pool, String eco, String ver, String verSrc,
                boolean field, String owner, String name, String desc, int count) {
            this.jar = jar;
            this.pool = pool;
            this.eco = eco;
            this.ver = ver;
            this.verSrc = verSrc;
            this.field = field;
            this.owner = owner;
            this.name = name;
            this.desc = desc;
            this.count = count;
        }
    }

    /** 单 jar 缺口报告（chain = 产线语义链；best = 诊断最优链）。 */
    public static final class JarReport {
        public final String jar;
        public final String eco;
        public final String detectedVer;
        public final String chainVer;
        public final String bestVer;
        public final double bestRate;
        public final int refs;
        public final int resolvedBest;
        public final Map<GapCause, Integer> gaps = new LinkedHashMap<>();
        public final List<Gap> gapList = new ArrayList<>();

        JarReport(String jar, String eco, String detectedVer, String chainVer,
                String bestVer, double bestRate, int refs, int resolvedBest) {
            this.jar = jar;
            this.eco = eco;
            this.detectedVer = detectedVer;
            this.chainVer = chainVer;
            this.bestVer = bestVer;
            this.bestRate = bestRate;
            this.refs = refs;
            this.resolvedBest = resolvedBest;
            for (GapCause c : GapCause.values()) {
                gaps.put(c, 0);
            }
        }
    }

    /** 逐级成因诊断（返回 null = 已解析；chain == null → 全量 NO_TSRG）。 */
    static GapCause diagnose(Path home, String modVersion, String hostVersion,
            ForgeSrgRemapper chain, boolean field, String owner, String name,
            String desc) throws Exception {
        if (chain == null) {
            return GapCause.NO_TSRG_FOR_MOD_VERSION;
        }
        String resolved = field
                ? chain.resolveField(owner, name, desc)
                : chain.resolveMethod(owner, name, desc);
        if (resolved != null) {
            return null;
        }
        TsrgIndex idx = tsrgIndexFor(home, modVersion);
        String[] info = idx.byId.get(name);
        if (info == null) {
            return GapCause.ID_ABSENT_FROM_TSRG;
        }
        // Hop2: tsrg obf 成员 -> mojmap 名（mod 版 client.txt 逆索引）
        ProguardMappings mod = proguardFor(home, modVersion);
        String mojmapOwner = mod.obfToClass.get(info[0]);
        if (mojmapOwner == null) {
            return GapCause.MOD_PROGUARD_MISS;
        }
        String mojmapDesc = translateDesc(info[2], mod);
        String argsOnly = field ? "" : argsOnly(mojmapDesc);
        String mojmapName = reverseFor(home, modVersion).get(
                mojmapOwner + "/" + info[1] + argsOnly);
        if (mojmapName == null) {
            return GapCause.MOD_PROGUARD_MISS;
        }
        // Hop3: mojmap 名 -> obf(宿主)；类缺（client-only on dedicated host）
        // 与成员缺（跨版更名/签名变更）分报
        ProguardMappings host = ProguardMappings.loadCached(home.resolve("data")
                .resolve("mappings").resolve(hostVersion + "_server_mappings.txt"));
        String hostObf = host.memberToObf.get(ProguardMappings.memberKey(
                mojmapOwner, mojmapName, argsOnly));
        if (hostObf == null) {
            return host.classToObf.containsKey(mojmapOwner)
                    ? GapCause.HOST_MEMBER_MISS : GapCause.HOST_CLASS_ABSENT;
        }
        return GapCause.RESOLVER_FORM_MISS; // 三段数据在位而解析 null：桥接形态面
    }

    static String translateDesc(String obfDesc, ProguardMappings mod) {
        if (obfDesc == null || obfDesc.isEmpty() || obfDesc.indexOf('L') < 0) {
            return obfDesc == null ? "" : obfDesc;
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
                String mojmap = mod.obfToClass.get(obf);
                sb.append('L').append(mojmap != null
                        ? mojmap.replace('.', '/') : obf).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    static String argsOnly(String desc) {
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    /** 产线语义链选择（NexusKernel 759-783 语义）：FORGE 生态 + sidecar modVersion。
     * ver/verSrc 来自 refs.tsv（manifest = fetch 清单权威版；其余静态探测）。
     * bestfit 补正：tsrg id 在位率 >= 0.9（era 匹配信号，不受宿主 client-only 缺失
     * 污染）；loaderVersion/plugin.yml（区间下界噪声）与 minor-only 探测放宽；
     * 权威 manifest 版无 bestfit——宁缺毋滥，保持产线真实缺口。 */
    static String chainVerOf(Path home, String eco, String detected, String verSrc,
            String hostVersion, String bestEra, double presence) {
        if (eco != null && !eco.isEmpty() && !"forge".equals(eco)) {
            return null; // 产线只给 FORGE 挂链（fabric/neoforge/bukkit 另有路径）
        }
        if (detected == null || detected.isEmpty()) {
            return null;
        }
        if (chainFor(home, detected, hostVersion) != null) {
            return detected;
        }
        if ("manifest".equals(verSrc) || bestEra == null || presence < 0.9) {
            return null;
        }
        if ("mods.toml loaderVersion".equals(verSrc) || "plugin.yml".equals(verSrc)) {
            return bestEra; // 区间下界探测：目标版本 >= 探测值，bestfit 可信
        }
        String[] dv = detected.split("\\.");
        String[] bv = bestEra.split("\\.");
        if (dv.length <= 2) {
            return bestEra; // minor-only 探测（"1.20"/"1.19"）
        }
        return dv.length == 3 && bv.length == 3 && dv[0].equals(bv[0]) && dv[1].equals(bv[1])
                ? bestEra : null; // 同系 patch 容差（1.16.3/1.16.4 -> 1.16.5）
    }

    /** 全池分析：refs.tsv -> 逐 jar 缺口矩阵。 */
    public static List<JarReport> analyze(Path home, Path refsTsv, String hostVersion)
            throws Exception {
        Map<String, List<Ref>> byJar = new LinkedHashMap<>();
        try (BufferedReader br = Files.newBufferedReader(refsTsv, StandardCharsets.UTF_8)) {
            String line;
            boolean head = true;
            while ((line = br.readLine()) != null) {
                if (head) {
                    head = false;
                    continue;
                }
                String[] f = line.split("\t", -1);
                if (f.length < 10) {
                    continue;
                }
                if (f[5].startsWith("I")) {
                    continue; // intermediary 引用走 fabric 桥（另线）
                }
                if (!isStrictSrgName(f[7])) {
                    continue;
                }
                byJar.computeIfAbsent(f[0], k -> new ArrayList<>()).add(
                        new Ref(f[0], f[1], f[2], f[3], f[4], f[5].startsWith("F"),
                                f[6], f[7], f[8], Integer.parseInt(f[9])));
            }
        }
        String[] chains = {"1.16.5", "1.19.2", "1.20.1"};
        List<JarReport> out = new ArrayList<>();
        for (Map.Entry<String, List<Ref>> e : byJar.entrySet()) {
            List<Ref> refs = e.getValue();
            Map<String, ForgeSrgRemapper> built = new LinkedHashMap<>();
            Map<String, TsrgIndex> idxs = new LinkedHashMap<>();
            for (String v : chains) {
                ForgeSrgRemapper c = chainFor(home, v, hostVersion);
                if (c != null) {
                    built.put(v, c);
                    idxs.put(v, tsrgIndexFor(home, v));
                }
            }
            String detected = refs.get(0).ver;
            String verSrc = refs.get(0).verSrc;
            String eco = refs.get(0).eco;
            // era 信号：tsrg id 在位率（分辨率不受宿主 client-only 缺失污染）
            String bestEra = null;
            double bestPresence = 0;
            for (Map.Entry<String, TsrgIndex> ix : idxs.entrySet()) {
                int hit = 0;
                for (Ref ref : refs) {
                    if (ix.getValue().has(ref.name)) {
                        hit++;
                    }
                }
                double p = refs.isEmpty() ? 0 : (double) hit / refs.size();
                if (p > bestPresence) {
                    bestPresence = p;
                    bestEra = ix.getKey();
                }
            }
            // 解析率（诊断）
            String bestVer = null;
            int bestResolved = -1;
            for (Map.Entry<String, ForgeSrgRemapper> b : built.entrySet()) {
                int r = 0;
                for (Ref ref : refs) {
                    String hit = ref.field
                            ? b.getValue().resolveField(ref.owner, ref.name, ref.desc)
                            : b.getValue().resolveMethod(ref.owner, ref.name, ref.desc);
                    if (hit != null) {
                        r++;
                    }
                }
                if (r > bestResolved) {
                    bestResolved = r;
                    bestVer = b.getKey();
                }
            }
            double rate = refs.isEmpty() ? 0 : (double) Math.max(bestResolved, 0) / refs.size();
            String chainVer = chainVerOf(home, eco, detected, verSrc, hostVersion,
                    bestEra, bestPresence);
            JarReport rep = new JarReport(e.getKey(), eco, detected, chainVer, bestVer,
                    rate, refs.size(), Math.max(bestResolved, 0));
            if (chainVer != null) {
                // 产线链在位：逐条真实缺口
                ForgeSrgRemapper chain = built.get(chainVer);
                for (Ref ref : refs) {
                    GapCause c = diagnose(home, chainVer, hostVersion, chain,
                            ref.field, ref.owner, ref.name, ref.desc);
                    if (c != null) {
                        rep.gaps.merge(c, 1, Integer::sum);
                        rep.gapList.add(new Gap(ref.jar, ref.field ? "F" : "M",
                                ref.owner, ref.name, ref.desc, ref.count, c));
                    }
                }
            } else {
                // 产线链不可建：归因（数据源缺口 / fabric 生态冷桥）+ bestfit 诊断
                GapCause prodCause = "fabric".equals(eco)
                        ? GapCause.FABRIC_ECO_SRG_COLD
                        : GapCause.NO_TSRG_FOR_MOD_VERSION;
                for (Ref ref : refs) {
                    rep.gaps.merge(prodCause, 1, Integer::sum);
                    rep.gapList.add(new Gap(ref.jar, ref.field ? "F" : "M",
                            ref.owner, ref.name, ref.desc, ref.count, prodCause));
                }
                if (bestVer != null && bestPresence >= 0.9) {
                    // 诊断面：bestEra 逐条成因（供 REQUESTS 归因；非产线链）
                    ForgeSrgRemapper chain = built.get(bestVer);
                    for (Ref ref : refs) {
                        GapCause c = diagnose(home, bestVer, hostVersion, chain,
                                ref.field, ref.owner, ref.name, ref.desc);
                        if (c != null) {
                            rep.gapList.add(new Gap(ref.jar, ref.field ? "F" : "M",
                                    ref.owner, ref.name, ref.desc, ref.count, c));
                        }
                    }
                }
            }
            out.add(rep);
        }
        return out;
    }

    // ============ 入口 ============

    public static void main(String[] args) throws Exception {
        if (args.length >= 1 && "--selftest".equals(args[0])) {
            System.out.println(selfTest());
            return;
        }
        if (args.length < 2) {
            System.err.println("usage: SrgGapReport <home> <refs.tsv> [hostVersion]"
                    + " [matrix.json] [gaps.tsv] | --selftest");
            System.exit(2);
        }
        Path home = Path.of(args[0]);
        Path refs = Path.of(args[1]);
        String hostVersion = args.length >= 3 ? args[2] : "1.21.1";
        List<JarReport> reports = analyze(home, refs, hostVersion);
        StringBuilder sb = new StringBuilder();
        sb.append("host=").append(hostVersion)
                .append("  (tsrg data: mcp_config_{1.16.5,1.19.2,1.20.1} + client mappings)\n");
        sb.append(String.format("%-46s %-7s %-8s %-8s %-6s %-6s %-6s%n",
                "jar", "eco", "ver", "chain", "refs", "resolv", "rate"));
        Map<GapCause, Integer> totals = new TreeMap<>();
        for (JarReport r : reports) {
            sb.append(String.format("%-46s %-7s %-8s %-8s %-6d %-6d %-6.1f%%%n",
                    r.jar.length() > 46 ? r.jar.substring(0, 43) + "..." : r.jar,
                    r.eco == null ? "" : r.eco,
                    r.detectedVer, r.chainVer == null ? "NONE" : r.chainVer,
                    r.refs, r.resolvedBest, r.bestRate * 100));
            r.gaps.forEach((k, v) -> totals.merge(k, v, Integer::sum));
        }
        sb.append("\nGap totals by cause (production-chain refs):\n");
        for (Map.Entry<GapCause, Integer> t : totals.entrySet()) {
            if (t.getValue() > 0) {
                sb.append(String.format("  %-26s %d%n", t.getKey(), t.getValue()));
            }
        }
        sb.append("\nTop 10 actionable gaps (owner/name/desc, buildable-chain jars;\n"
                + "HOST_CLASS_ABSENT excluded—dedicated-host client-only):\n");
        Map<String, Integer> agg = new LinkedHashMap<>();
        Map<String, Gap> sample = new LinkedHashMap<>();
        for (JarReport r : reports) {
            if (r.chainVer == null) {
                continue;
            }
            for (Gap g : r.gapList) {
                if (g.cause == GapCause.HOST_CLASS_ABSENT) {
                    continue;
                }
                String k = g.kind + "|" + g.owner + "|" + g.name + "|" + g.desc + "|"
                        + g.cause;
                agg.merge(k, g.count, Integer::sum);
                sample.putIfAbsent(k, g);
            }
        }
        List<String> keys = new ArrayList<>(agg.keySet());
        keys.sort((a, b) -> agg.get(b) - agg.get(a));
        for (int i = 0; i < Math.min(10, keys.size()); i++) {
            sb.append(String.format("  %-3d %s%n", i + 1, sample.get(keys.get(i))));
        }
        System.out.print(sb);
        if (args.length >= 4) {
            StringBuilder json = new StringBuilder("{\n  \"host\": \"" + hostVersion
                    + "\",\n  \"jars\": [\n");
            for (int i = 0; i < reports.size(); i++) {
                JarReport r = reports.get(i);
                json.append("    {\"jar\": \"").append(r.jar)
                        .append("\", \"eco\": \"").append(r.eco)
                        .append("\", \"ver\": \"").append(r.detectedVer)
                        .append("\", \"chain\": ").append(r.chainVer == null
                                ? "null" : "\"" + r.chainVer + "\"")
                        .append(", \"best\": \"").append(r.bestVer)
                        .append("\", \"refs\": ").append(r.refs)
                        .append(", \"resolvedBest\": ").append(r.resolvedBest)
                        .append(", \"gaps\": {");
                boolean first = true;
                for (Map.Entry<GapCause, Integer> g : r.gaps.entrySet()) {
                    if (g.getValue() == 0) {
                        continue;
                    }
                    json.append(first ? "" : ", ").append('"')
                            .append(g.getKey().name()).append("\": ").append(g.getValue());
                    first = false;
                }
                json.append("}}").append(i < reports.size() - 1 ? ",\n" : "\n");
            }
            json.append("  ]\n}\n");
            Files.writeString(Path.of(args[3]), json.toString());
            System.out.println("matrix json -> " + args[3]);
        }
        if (args.length >= 5) {
            StringBuilder tsv = new StringBuilder(
                    "jar\tcause\tkind\towner\tname\tdesc\tcount\tchain\n");
            for (JarReport r : reports) {
                for (Gap g : r.gapList) {
                    tsv.append(g).append('\t').append(r.chainVer).append('\n');
                }
            }
            Files.writeString(Path.of(args[4]), tsv.toString());
            System.out.println("gaps tsv -> " + args[4]);
        }
    }

    // ============ 单元自测 ============

    /**
     * 合成数据自检（无游戏、无真实语料依赖；文件形态 = 勘验过的真实格式）：
     * TSRG2 链覆盖 正常解析 / HOST_MEMBER_MISS（跨版成员更名）/ HOST_CLASS_ABSENT
     * （宿主无类）/ ID_ABSENT / NO_TSRG / MOD_PROGUARD（tsrg 有 id 而 mod
     * client.txt 无该 obf 成员）六路径 + TSRG1 索引 + 严格形态判定。
     */
    public static String selfTest() {
        int[] passFail = {0, 0};
        try {
            Path dir = Files.createTempDirectory("srggap-selftest");
            Path fakeHome = dir.resolve("home");
            Path mappings = fakeHome.resolve("data").resolve("mappings");
            Files.createDirectories(mappings);
            // ---- TSRG2：tsrg2 + mod 版 client.txt + 宿主版 server.txt（成员更名）----
            Files.writeString(mappings.resolve("forge_tsrg_1.20.1.tsrg"),
                    "tsrg2 obf srg id\n"
                    + "a net/minecraft/src/C_1_ 1\n"
                    + "\tb ()V m_100_ 100\n"   // mod: hello() -> b；host 无 hello（更名）
                    + "\tq ()V m_101_ 101\n"   // mod/host 均在位：正常解析
                    + "\tx ()V m_102_ 102\n"    // mod client.txt 无成员 x：MOD_PROGUARD
                    + "\tc f_200_ 200\n"
                    + "d net/minecraft/src/C_2_ 2\n"
                    + "\te (La;)V m_300_ 300\n"
                    + "g net/minecraft/src/C_3_ 3\n"
                    + "\th ()V m_400_ 400\n"); // 宿主无 C_3 对应类：HOST_CLASS_ABSENT
            Files.writeString(mappings.resolve("1.20.1_client_mappings.txt"),
                    "net.minecraft.Example -> a:\n"
                    + "    void hello() -> b\n"
                    + "    void hello2() -> q\n"
                    + "    int flag -> c\n"
                    + "net.minecraft.Helper -> d:\n"
                    + "    void use(net.minecraft.Example) -> e\n"
                    + "net.minecraft.ClientOnly -> g:\n"
                    + "    void tick() -> h\n");
            Files.writeString(mappings.resolve("1.21.1_server_mappings.txt"),
                    "net.minecraft.Example -> z:\n"
                    + "    void renamedHello() -> b\n"   // hello 跨版更名缺席
                    + "    void hello2() -> q\n"
                    + "    int flag -> c\n"
                    + "net.minecraft.Helper -> y:\n"
                    + "    void use(net.minecraft.Example) -> e\n");
            // 宿主无 net.minecraft.ClientOnly 类（server host 无 client-only 类）
            ForgeSrgRemapper chain = chainFor(fakeHome, "1.20.1", "1.21.1");
            check(chain != null, "TSRG2 chain builds", passFail);
            TsrgIndex idx = tsrgIndexFor(fakeHome, "1.20.1");

            // ① 正常解析：m_101_（hello2 宿主在位）
            check(chain.resolveMethod("net/minecraft/Example", "m_101_", "()V") != null,
                    "m_101_ resolves on chain", passFail);
            check(chain.resolveField("net/minecraft/Example", "f_200_", "I") != null,
                    "f_200_ resolves on chain", passFail);
            check(diagnose(fakeHome, "1.20.1", "1.21.1", chain, false,
                    "net/minecraft/Example", "m_101_", "()V") == null,
                    "m_101_ diagnose = resolved(null)", passFail);
            // ② HOST_MEMBER_MISS：m_100_（宿主成员更名缺席，类在位）
            check(diagnose(fakeHome, "1.20.1", "1.21.1", chain, false,
                    "net/minecraft/Example", "m_100_", "()V")
                    == GapCause.HOST_MEMBER_MISS,
                    "m_100_ -> HOST_MEMBER_MISS", passFail);
            // ③ MOD_PROGUARD_MISS：m_102_（tsrg 有 id、mod client.txt 无 obf 成员 x）
            check(diagnose(fakeHome, "1.20.1", "1.21.1", chain, false,
                    "net/minecraft/Example", "m_102_", "()V")
                    == GapCause.MOD_PROGUARD_MISS,
                    "m_102_ -> MOD_PROGUARD_MISS", passFail);
            // ④ ID_ABSENT：m_999_ 不在 tsrg
            check(diagnose(fakeHome, "1.20.1", "1.21.1", chain, false,
                    "net/minecraft/Example", "m_999_", "()V")
                    == GapCause.ID_ABSENT_FROM_TSRG,
                    "m_999_ -> ID_ABSENT_FROM_TSRG", passFail);
            // ⑤ NO_TSRG：1.18.2 无数据源
            check(diagnose(fakeHome, "1.18.2", "1.21.1", null, false,
                    "net/minecraft/Example", "m_100_", "()V")
                    == GapCause.NO_TSRG_FOR_MOD_VERSION,
                    "1.18.2 -> NO_TSRG_FOR_MOD_VERSION", passFail);
            // ⑥ HOST_CLASS_ABSENT：m_400_（宿主无 ClientOnly 类）
            check(diagnose(fakeHome, "1.20.1", "1.21.1", chain, false,
                    "net/minecraft/ClientOnly", "m_400_", "()V")
                    == GapCause.HOST_CLASS_ABSENT,
                    "m_400_ -> HOST_CLASS_ABSENT", passFail);
            // ⑦ 索引形态：obfOwner/obfDesc 保真
            String[] m300 = idx.byId.get("m_300_");
            check(m300 != null && "d".equals(m300[0]) && "(La;)V".equals(m300[2]),
                    "TSRG2 index keeps obfOwner/obfDesc", passFail);
            // ⑧ TSRG1 时代索引（func_ 尾缀字母形态）
            Files.writeString(mappings.resolve("forge_tsrg_1.16.5.tsrg"),
                    "a net/minecraft/util/Example\n"
                    + "\tb ()V func_100_a_\n"
                    + "\tc func_200_a_\n");
            Files.writeString(mappings.resolve("1.16.5_client_mappings.txt"),
                    "net.minecraft.util.Example -> a:\n"
                    + "    void hello() -> b\n"
                    + "    int flag -> c\n");
            TsrgIndex idx16 = tsrgIndexFor(fakeHome, "1.16.5");
            check(idx16.has("func_100_a_") && idx16.has("func_200_a_")
                    && !idx16.has("m_100_"), "TSRG1 index parse", passFail);
            // ⑨ 严格形态：intermediary field_1234 不得判 SRG
            check(isStrictSrgName("m_137492_") && isStrictSrgName("field_226097_a_")
                    && !isStrictSrgName("field_1234") && !isStrictSrgName("method_1234"),
                    "strict SRG form vs intermediary", passFail);
            // ⑩ 链选择：fabric 生态不挂链；loaderVersion 区间下界 bestfit
            check(chainVerOf(fakeHome, "fabric", "1.20.1", "manifest",
                    "1.21.1", "1.20.1", 1.0) == null,
                    "fabric eco -> no chain (cold bridge)", passFail);
            check(chainVerOf(fakeHome, "forge", "1.20", "mods.toml loaderVersion",
                    "1.21.1", "1.20.1", 0.95) != null,
                    "loaderVersion range-min bestfit 1.20 -> 1.20.1", passFail);
            check(chainVerOf(fakeHome, "forge", "1.18.2", "filename(known-mc)",
                    "1.21.1", "1.20.1", 0.8) == null,
                    "cross-series concrete version stays NONE", passFail);
        } catch (Throwable t) {
            return "SrgGapReport self-test: FAIL (exception " + t + ")";
        }
        return "SrgGapReport self-test: " + (passFail[1] == 0
                ? "PASS (" + passFail[0] + " checks)"
                : "FAIL (" + passFail[0] + " pass/" + passFail[1] + " fail)");
    }

    private static void check(boolean ok, String what, int[] passFail) {
        if (ok) {
            passFail[0]++;
        } else {
            passFail[1]++;
            System.err.println("  [check-fail] " + what);
        }
    }

    private SrgGapReport() {
    }
}
