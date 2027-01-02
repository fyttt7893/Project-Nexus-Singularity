package nexus.installer;

import java.util.ArrayList;
import java.util.List;

/**
 * 命令行参数解析（HMCL 兼容 + 显式键值两种风格）。
 *
 * HMCL "实例管理 -> 自动安装 -> 从本地文件安装" 对 Forge 系安装器的调用约定是
 *   java -jar installer.jar --installClient <minecraft_dir> [...]
 * 本安装器同时支持：
 *   --installClient [dir]   客户端实例安装（生成 versions/NexusLoader/NexusLoader.json）
 *   --installServer [dir]   服务端安装（部署 loader + 生成启动脚本）
 *   --target <dir>          目标 .minecraft / 服务端目录
 *   --version <ver>         基础 Minecraft 版本（inheritsFrom；缺省自动探测）
 *   --jar <file>            nexus-loader.jar 路径（缺省取安装器同目录）
 *   --mirror <url>          预留选项（自包含单库安装不下载任何外部依赖，当前无效果）
 *   --offline               禁用网络（本地 dist/lib 部署，缺失即失败）
 *   --verbose               详细输出
 *   --help / -h             用法
 */
public final class CliArgs {

    public enum Mode {
        NONE, INSTALL_CLIENT, INSTALL_SERVER, HELP
    }

    public final Mode mode;
    public final String targetDir;
    public final String version;
    public final String loaderJar;
    public final String mirror;
    public final boolean offline;
    public final boolean verbose;
    public final List<String> positionals = new ArrayList<>();

    private CliArgs(Mode mode, String targetDir, String version, String loaderJar,
            String mirror, boolean offline, boolean verbose, List<String> positionals) {
        this.mode = mode;
        this.targetDir = targetDir;
        this.version = version;
        this.loaderJar = loaderJar;
        this.mirror = mirror;
        this.offline = offline;
        this.verbose = verbose;
        this.positionals.addAll(positionals);
    }

    public static CliArgs parse(String[] args) {
        Mode mode = Mode.NONE;
        String targetDir = null;
        String version = null;
        String loaderJar = null;
        String mirror = null;
        boolean offline = false;
        boolean verbose = false;
        List<String> positionals = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--installClient":
                    mode = Mode.INSTALL_CLIENT;
                    if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                        positionals.add(args[++i]);
                    }
                    break;
                case "--installServer":
                    mode = Mode.INSTALL_SERVER;
                    if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                        positionals.add(args[++i]);
                    }
                    break;
                case "--target":
                case "--dir":
                    if (i + 1 >= args.length) {
                        positionals.add("ERR:--target 缺少取值");
                    } else {
                        String value = args[++i];
                        // 双模式（v8 F9 验收约定）：--target 既接受目录也接受
                        // MC 版本号（"--installClient <dir> --target 1.21.1" 形态）。
                        // 版本形态 = 语义化版本（1.21.1 / 1.7.10）或快照（24w06a）；
                        // 目录形态优先 --dir 显式指定或任何非版本字符串。
                        if (looksLikeMcVersion(value)) {
                            if (version == null) {
                                version = value;
                            } else {
                                targetDir = value; // 已有 --version：按目录处理
                            }
                        } else {
                            targetDir = value;
                        }
                    }
                    break;
                case "--version":
                case "--mc-version":
                    if (i + 1 >= args.length) {
                        positionals.add("ERR:--version 缺少取值");
                    } else {
                        version = args[++i];
                    }
                    break;
                case "--jar":
                case "--loader-jar":
                    if (i + 1 >= args.length) {
                        positionals.add("ERR:--jar 缺少取值");
                    } else {
                        loaderJar = args[++i];
                    }
                    break;
                case "--mirror":
                    if (i + 1 >= args.length) {
                        positionals.add("ERR:--mirror 缺少取值");
                    } else {
                        mirror = args[++i];
                    }
                    break;
                case "--offline":
                    offline = true;
                    break;
                case "--verbose":
                case "-v":
                    verbose = true;
                    break;
                case "--help":
                case "-h":
                    mode = Mode.HELP;
                    break;
                default:
                    if (a.startsWith("--")) {
                        positionals.add("ERR:未知选项 " + a);
                    } else {
                        positionals.add(a);
                    }
                    break;
            }
        }

        // HMCL 位置实参（--installClient <dir>）：显式 --target 优先
        if (targetDir == null) {
            for (String p : positionals) {
                if (!p.startsWith("ERR:")) {
                    targetDir = p;
                    break;
                }
            }
        }
        return new CliArgs(mode, targetDir, version, loaderJar, mirror, offline, verbose,
                positionals);
    }

    /** MC 版本形态判定：1.x.y / 1.x / 快照（\d{2}w\d{2}a..）/ rd-/c-/b- 史前。 */
    static boolean looksLikeMcVersion(String value) {
        if (value == null || value.isEmpty() || value.length() > 16) {
            return false;
        }
        // 快照（如 24w06a）与正式版（1.21.1）
        if (value.matches("\\d{2}w\\d{2}[a-z].*")) {
            return true;
        }
        if (value.matches("1\\.\\d+(\\.\\d+)?([-.].+)?")) {
            return true;
        }
        // Pre-Classic/Classic 时代（rd-132211 等）
        if (value.matches("(rd|c|b)-\\d+.*")) {
            return true;
        }
        return false;
    }

    /** 非致命/致命参数问题（ERR: 前缀条目）。 */
    public List<String> problems() {
        List<String> out = new ArrayList<>();
        for (String p : positionals) {
            if (p.startsWith("ERR:")) {
                out.add(p.substring(4));
            }
        }
        return out;
    }

    public static String usage() {
        return "NexusLoader Installer（HMCL 兼容安装器）\n"
                + "\n用法:\n"
                + "  java -jar nexus-installer.jar --installClient [target_dir] [选项]\n"
                + "\n模式:\n"
                + "  --installClient [dir]  客户端实例安装（HMCL \"从本地文件安装\" 约定）\n"
                + "  --installServer [dir]  服务端安装（部署 loader + 生成启动脚本）\n"
                + "\n选项:\n"
                + "  --target <dir|ver>   目标 .minecraft / 服务端目录；取值为 MC 版本形态\n"
                + "                       （如 1.21.1 / 24w06a）时等价 --version（双模式）\n"
                + "  --version <ver>      基础 Minecraft 版本（缺省自动探测）\n"
                + "  --jar <file>         nexus-loader.jar 路径（缺省安装器同目录：universal > fat > thin）\n"
                + "  --mirror <url>       预留选项（单库自包含安装不下载外部依赖，当前无效果）\n"
                + "  --offline            禁用网络（本地部署，缺失即失败）\n"
                + "  --verbose            详细输出\n"
                + "  --help               本帮助\n"
                + "\n退出码: 0 成功 | 1 参数错误 | 2 环境错误 | 3 下载/校验失败\n";
    }
}
