package nexus.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 单个 Mod/Plugin jar 的解析结果（元数据 + ASM 内省统计）。
 * 字段全部不可变；构建器模式避免多构造器爆炸。
 */
public final class ModArtifact {

    /** jar 文件当前路径（分流后会被移动到隔离舱路径，quarantineFile 记录新位置）。 */
    public final Path file;
    public final Ecosystem ecosystem;
    /** 元数据来源描述，如 "fabric.mod.json" / "META-INF/mods.toml" / "plugin.yml" / "mcmod.info" / "ASM heuristic"。 */
    public final String source;
    public final String modId;
    public final String name;
    public final String version;
    /** 声明支持的精确 MC 版本（fabric depends.minecraft 精确项 / bukkit api-version）。 */
    public final List<String> declaredMcVersions;
    /** 声明支持的 MC 版本区间（forge versionRange，如 "[1.16,1.17)"）。 */
    public final List<String> versionRanges;
    /** 入口点（fabric entrypoints.main 的类名；bukkit plugin.yml main；forge 无静态入口仅注解）。 */
    public final List<String> entrypoints;
    /** fabric.mod.json 中声明的 mixin 配置文件名。 */
    public final List<String> mixinConfigs;
    /** ASM 内省：jar 内 class 总数。 */
    public final int classCount;
    /** ASM 内省：引用的 net.minecraft.* / com.mojang.* 类（去重）。 */
    public final List<String> minecraftRefs;
    /** ASM 内省：被 @Mod / @Mod.EventBusSubscriber（Forge/NeoForge 两代）标注的类。 */
    public final List<String> modAnnotatedClasses;
    /** ASM 内省：被 @Mod.EventBusSubscriber 标注的类（静态订阅自动注册，v3）。 */
    public final List<String> eventBusSubscriberClasses;
    /** v4 F7：client 入口点（fabric entrypoints.client；服务端环境跳过、客户端环境生效）。 */
    public final List<String> clientEntrypoints;
    /** v4 F7：server 入口点（fabric entrypoints.server；客户端环境跳过、服务端环境生效）。 */
    public final List<String> serverEntrypoints;
    /** v4 F6：drop-in（文件替换类远古 mod）沙箱标记。 */
    private volatile boolean dropIn;
    /** 分流后落位（null = 仍在原生 mods/ 目录）。 */
    private volatile Path quarantineFile;
    /** v6 F5：声明的同生态 mod 依赖（mods.toml dependencies.<modId> 非 minecraft 项；waystones->balm 真实案例）。 */
    public final List<String> modDependencies;

    /** v6 F5：modId 索引（依赖 jar 挂载解析用；同 modId 多生态时列表保序）。 */
    public static final java.util.Map<String, List<ModArtifact>> BY_MODID =
            java.util.Collections.synchronizedMap(new LinkedHashMap<>());

    private ModArtifact(Builder b) {
        this.file = b.file;
        this.ecosystem = b.ecosystem;
        this.source = b.source;
        this.modId = b.modId;
        this.name = b.name;
        this.version = b.version;
        this.declaredMcVersions = Collections.unmodifiableList(new ArrayList<>(b.declaredMcVersions));
        this.versionRanges = Collections.unmodifiableList(new ArrayList<>(b.versionRanges));
        this.entrypoints = Collections.unmodifiableList(new ArrayList<>(b.entrypoints));
        this.mixinConfigs = Collections.unmodifiableList(new ArrayList<>(b.mixinConfigs));
        this.classCount = b.classCount;
        this.minecraftRefs = Collections.unmodifiableList(new ArrayList<>(b.minecraftRefs));
        this.modAnnotatedClasses = Collections.unmodifiableList(new ArrayList<>(b.modAnnotatedClasses));
        this.modDependencies = Collections.unmodifiableList(new ArrayList<>(b.modDependencies));
        this.eventBusSubscriberClasses = Collections.unmodifiableList(new ArrayList<>(b.eventBusSubscriberClasses));
        this.clientEntrypoints = Collections.unmodifiableList(new ArrayList<>(b.clientEntrypoints));
        this.serverEntrypoints = Collections.unmodifiableList(new ArrayList<>(b.serverEntrypoints));
        // v6 F5：modId 索引登记（依赖 jar 挂载解析用）
        if (this.modId != null && !this.modId.isEmpty()) {
            synchronized (BY_MODID) {
                BY_MODID.computeIfAbsent(this.modId, k -> new ArrayList<>()).add(this);
            }
        }
    }

    public Path quarantineFile() {
        return quarantineFile;
    }

    public void setQuarantineFile(Path p) {
        this.quarantineFile = p;
    }

    /** v4 F6：drop-in 标记（DropInDetector 判定后由内核写入）。 */
    public void markDropIn() {
        this.dropIn = true;
    }

    public boolean isDropIn() {
        return dropIn;
    }

    /** 基准版本是否被该 Mod 声明支持（精确匹配或区间覆盖）。 */
    public boolean supports(String baseVersion) {
        if (baseVersion == null) {
            return false;
        }
        for (String v : declaredMcVersions) {
            if (matchesVersion(v, baseVersion)) {
                return true;
            }
        }
        for (String range : versionRanges) {
            if (rangeCovers(range, baseVersion)) {
                return true;
            }
        }
        return false;
    }

    /** fabric 版本串匹配：精确相等，或 "1.20.x" 形式的通配。 */
    private static boolean matchesVersion(String declared, String base) {
        if (declared == null) {
            return false;
        }
        if (declared.equalsIgnoreCase(base)) {
            return true;
        }
        if (declared.endsWith(".x")) {
            String prefix = declared.substring(0, declared.length() - 2);
            // "1.20.x" 匹配 "1.20.1"/"1.20.4"；快照(如 24w06a)按前缀比较
            return base.startsWith(prefix + ".");
        }
        return false;
    }

    /**
     * Forge 区间匹配（最佳努力，非完整 semver 代数）：
     * 支持 "[a,b)"、"[a,b]"、"[a,)"、"a" 四种真实出现的形态。
     */
    static boolean rangeCovers(String range, String base) {
        String r = range.trim();
        if (r.isEmpty()) {
            return false;
        }
        char first = r.charAt(0);
        if (first != '[' && first != '(') {
            return matchesVersion(r, base);
        }
        boolean incLow = first == '[';
        boolean incHigh = r.endsWith("]");
        int comma = r.indexOf(',');
        if (comma < 0) {
            return false;
        }
        String low = r.substring(1, comma).trim();
        String high = r.substring(comma + 1, r.length() - 1).trim();
        int cmpLow = low.isEmpty() ? -1 : compareMc(base, low);
        int cmpHigh = high.isEmpty() ? -1 : compareMc(base, high);
        boolean lowOk = low.isEmpty() || cmpLow > 0 || (incLow && cmpLow == 0);
        boolean highOk = high.isEmpty() || cmpHigh < 0 || (incHigh && cmpHigh == 0);
        return lowOk && highOk;
    }

    /** MC 版本比较：按点分数字段逐段比较；非数字段（快照号）按字典序。 */
    static int compareMc(String a, String b) {
        String[] pa = a.split("[._+-]");
        String[] pb = b.split("[._+-]");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? val(pa[i]) : -1;
            int vb = i < pb.length ? val(pb[i]) : -1;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    private static int val(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("file", file == null ? null : file.getFileName().toString());
        m.put("ecosystem", ecosystem.modrinthId);
        m.put("source", source);
        m.put("modId", modId);
        m.put("name", name);
        m.put("version", version);
        m.put("declaredMcVersions", declaredMcVersions);
        m.put("versionRanges", versionRanges);
        m.put("entrypoints", entrypoints);
        m.put("mixinConfigs", mixinConfigs);
        m.put("classCount", classCount);
        m.put("minecraftRefCount", minecraftRefs.size());
        m.put("minecraftRefSample", minecraftRefs.subList(0, Math.min(6, minecraftRefs.size())));
        m.put("modAnnotatedClasses", modAnnotatedClasses);
        m.put("eventBusSubscriberClasses", eventBusSubscriberClasses);
        return m;
    }

    public static Builder builder(Path file) {
        return new Builder(file);
    }

    /** 跨包使用（nexus.scan 构建 artifact），字段公开直接赋值。 */
    public static final class Builder {
        public final Path file;
        public Ecosystem ecosystem = Ecosystem.UNKNOWN;
        public String source = "ASM heuristic";
        public String modId = "";
        public String name = "";
        public String version = "";
        public List<String> declaredMcVersions = new ArrayList<>();
        public List<String> versionRanges = new ArrayList<>();
        public List<String> entrypoints = new ArrayList<>();
        public List<String> mixinConfigs = new ArrayList<>();
        public int classCount;
        public List<String> minecraftRefs = new ArrayList<>();
        /** v6 F5：同生态 mod 依赖（mods.toml 声明）。 */
        public List<String> modDependencies = new ArrayList<>();
        public List<String> modAnnotatedClasses = new ArrayList<>();
        public List<String> eventBusSubscriberClasses = new ArrayList<>();
        public List<String> clientEntrypoints = new ArrayList<>();
        public List<String> serverEntrypoints = new ArrayList<>();

        private Builder(Path file) {
            this.file = file;
        }

        public ModArtifact build() {
            return new ModArtifact(this);
        }
    }
}
