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

/**
 * F6 文件替换类模组的安全沙箱化（Drop-in / Jar-modding）。
 *
 * 判定（真实勘验，无启发式臆造）：
 *   - 无任何元数据（fabric.mod.json / quilt.mod.json / mods.toml / mcmod.info /
 *     plugin.yml / paper-plugin.yml 全部缺失 -> ModArtifact.source == null）
 *   - jar 内含 net/minecraft/** 类文件（对原版类的直接替换 = drop-in 时代特征）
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

    /** 无元数据 + jar 内含 net/minecraft 类文件 = drop-in。
     * 判据用 jar 实体清单（patchedVanillaClasses）而非引用（minecraftRefs 收集的是
     * "被引用的类"，drop-in 的替换类是"包含的类"——Round 1 复盘首因）。 */
    public static boolean isDropIn(ModArtifact artifact) {
        if (artifact == null) {
            return false;
        }
        if (artifact.source != null && !artifact.source.isEmpty()
                && !artifact.source.startsWith("ASM heuristic")) {
            return false; // 有真实元数据 = 有生态归属
        }
        if (!patchedVanillaClasses(artifact.file).isEmpty()) {
            return true;
        }
        // V9.4：1.7.2 之前 obf 时代 jar-mod（BTW/MITE）替换类全部位于默认包，
        // 不含 net/minecraft/** 条目；以“大量默认包类”作为补充判据。
        return defaultPackageClassCount(artifact.file) >= 32;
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

    /** 沙箱化处置（kernel 分流调用）：报告 + 建议策略。 */
    public static String sandboxPolicyReport(ModArtifact artifact, Path jar) {
        List<String> patched = patchedVanillaClasses(jar);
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
