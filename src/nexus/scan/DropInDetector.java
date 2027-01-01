package nexus.scan;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import nexus.core.ModArtifact;
import nexus.core.NexusLogger;
import nexus.load.LegacyRedirectTable;

/**
 * F6 文件替换类模组的安全沙箱化（Drop-in / Jar-modding）。
 *
 * 判定（真实勘验，无启发式臆造）：
 *   - 无任何元数据（fabric.mod.json / quilt.mod.json / mods.toml / mcmod.info /
 *     plugin.yml / paper-plugin.yml 全部缺失 -> ModArtifact.source == null）
 *   - 原版替换证据：R2-8（R1-9 REQUEST #3）升级——主判据并入
 *     {@link LegacyRedirectTable#scanBayJar} 的 this_class 级原版替换证据
 *     （vanillaReplacements 非空即 drop-in 证据 +1 权重）：常量池解析 this_class，
 *     判读不受安装包内部条目布局影响（原始 zip 如 BTW 的 MINECRAFT-JAR/、MITE 的
 *     "…Installation Files/…/class/" 前缀目录，条目路径前缀计数恒 0——R1-9 实证
 *     +1 检出 net/minecraft/client/Minecraft）
 *   - 回退判据（既有语料兼容，不回退）：①条目路径前缀计数（转换后 jar 的
 *     net/minecraft/** 条目）；②大量默认包类（obf 时代 jar-mod 替换类形态）
 *
 * 沙箱策略（NexusClassLoader dropInSandbox=true 路径）：
 *   - 替换类（net.minecraft.*）：绝不在隔离舱 define（保持宿主原版类完整性），
 *     加载请求重定向到宿主加载器，每次重定向落日志（SANDBOX-REDIRECT）
 *   - 附加类（mod 自己的新类）：正常隔离加载 + ExitGuard 织入
 *   - 结果：宿主字节码零污染，mod 的替换意图被安全隔离（不应用其补丁 delta）
 */
public final class DropInDetector {

    private DropInDetector() {
    }

    /** 无元数据 + 原版替换证据 = drop-in。
     * 判据用 jar 实体清单而非引用（minecraftRefs 收集的是"被引用的类"，drop-in
     * 的替换类是"包含的类"——Round 1 复盘首因）。证据层级（R2-8，R1-9
     * REQUEST #3）：
     * <ol>
     *   <li>主判据：this_class 级原版替换（LegacyRedirectTable.scanBayJar 常量池
     *       解析，vanillaReplacements 非空即 +1 权重）——条目路径布局无关；</li>
     *   <li>回退判据 1（既有）：条目路径前缀计数（patchedVanillaClasses）；</li>
     *   <li>回退判据 2（既有 V9.4）：大量默认包类（1.7.2 前 obf 时代 jar-mod
     *       替换类全默认包形态）。</li>
     * </ol>
     * 回退判据逐字保持——既有语料（转换后 drop-in jar / 默认包 obf 形态）判定
     * 不回退。 */
    public static boolean isDropIn(ModArtifact artifact) {
        if (artifact == null) {
            return false;
        }
        if (artifact.source != null && !artifact.source.isEmpty()
                && !artifact.source.startsWith("ASM heuristic")) {
            return false; // 有真实元数据 = 有生态归属
        }
        // R2-8 主判据：this_class 级原版替换证据（+1 权重即真）——原始安装 zip
        // （BTW MINECRAFT-JAR/、MITE class/ 前缀布局）无需转换即可判 drop-in。
        if (!LegacyRedirectTable.scanBayJar(artifact.file).vanillaReplacements.isEmpty()) {
            return true;
        }
        // 回退判据 1（既有）：条目路径前缀计数（转换后 jar 的根级 net/minecraft 条目）。
        if (!patchedVanillaClasses(artifact.file).isEmpty()) {
            return true;
        }
        // 回退判据 2（既有 V9.4）：1.7.2 之前 obf 时代 jar-mod（BTW/MITE）替换类
        // 全部位于默认包，不含 net/minecraft/** 条目；以“大量默认包类”作为补充判据。
        return defaultPackageClassCount(artifact.file) >= 32;
    }

    /** 原版替换证据并集（内部名，去重保序）：this_class 级（主）+ 条目路径前缀（回退）。
     * 报告/沙箱留痕用单一真值清单——this_class 证据先入列，路径前缀仅补差集。 */
    public static List<String> replacementEvidence(Path jar) {
        List<String> out = new ArrayList<>(
                LegacyRedirectTable.scanBayJar(jar).vanillaReplacements);
        for (String entryPath : patchedVanillaClasses(jar)) {
            String internal = entryPath.endsWith(".class")
                    ? entryPath.substring(0, entryPath.length() - ".class".length())
                    : entryPath;
            if (!out.contains(internal)) {
                out.add(internal);
            }
        }
        return out;
    }

    /** jar 根（无 '/'）类文件数量——远古 obf 时代 jar-mod 的替换类形态。 */
    public static int defaultPackageClassCount(Path jar) {
        if (jar == null || !Files.isRegularFile(jar)) {
            return 0;
        }
        int n = 0;
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                String name = je.getName();
                if (!je.isDirectory() && name.endsWith(".class") && name.indexOf('/') < 0) {
                    n++;
                }
            }
        } catch (IOException e) {
            NexusLogger.warn("DropInDetector: cannot open " + jar.getFileName() + ": " + e);
        }
        return n;
    }

    /** jar 内直接包含的 net/minecraft/** 类清单（替换意图证据）。 */
    public static List<String> patchedVanillaClasses(Path jar) {
        List<String> out = new ArrayList<>();
        if (jar == null || !Files.isRegularFile(jar)) {
            return out;
        }
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                String n = je.getName();
                if (!je.isDirectory() && n.startsWith("net/minecraft/") && n.endsWith(".class")) {
                    out.add(n);
                }
            }
        } catch (IOException e) {
            NexusLogger.warn("DropInDetector: cannot open " + jar.getFileName() + ": " + e);
        }
        return out;
    }

    /** 沙箱化处置（kernel 分流调用）：报告 + 建议策略。
     * R2-8：证据计数改用 this_class 级 + 条目路径前缀并集（replacementEvidence）——
     * 原始安装 zip（条目路径计数 0）不再误报 "0 replacement classes"。 */
    public static String sandboxPolicyReport(ModArtifact artifact, Path jar) {
        List<String> patched = replacementEvidence(jar);
        NexusLogger.result("DROPIN-DETECTED: " + artifact.file.getFileName()
                + " (no metadata, " + patched.size() + " net/minecraft replacement classes)"
                + " -> SANDBOX (vanilla classes redirected to host, additive classes isolated");
        if (!patched.isEmpty()) {
            NexusLogger.info("DROPIN-PATCH-INTENT (not applied, host integrity preserved): "
                    + (patched.size() > 10
                            ? patched.subList(0, 10) + " ...+" + (patched.size() - 10)
                            : patched));
        }
        return "dropin sandbox: " + patched.size() + " vanilla class slots redirected to host";
    }
}
