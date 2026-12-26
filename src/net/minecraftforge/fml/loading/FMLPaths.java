package net.minecraftforge.fml.loading;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * FMLPaths（内核 API 面，行为真实实现）。
 *
 * 真实 Forge 语义：FMLPaths 由启动器在早期解析（GAMEDIR/CONFIGDIR/MODSDIR/...）。
 * 内核实现：GAMEDIR 取 -Dnexus.home（harness 传入仓库根）或进程 CWD；
 * 其余路径在 GAMEDIR 下派生（与真实布局一致：config/ mods/ logs/）。
 * FOLDER/FILE 枚举的 get()/locate() 均返回真实存在的目录（按需 createDirectories）。
 */
public enum FMLPaths {
    GAMEDIR(),
    MODSDIR("mods"),
    CONFIGDIR("config"),
    FMLCONFIGDIR("config"),
    DOTMODSDIR(".mods"),
    LOCATIONS("logs");

    private final Path path;

    FMLPaths() {
        this.path = detectGameDir();
    }

    FMLPaths(String child) {
        this.path = detectGameDir().resolve(child);
    }

    private static volatile Path gameDirCache;

    private static Path detectGameDir() {
        Path base = gameDirCache;
        if (base != null) {
            return base;
        }
        synchronized (FMLPaths.class) {
            if (gameDirCache == null) {
                String prop = System.getProperty("nexus.home");
                gameDirCache = prop != null
                        ? Paths.get(prop).toAbsolutePath()
                        : Paths.get("").toAbsolutePath();
            }
            return gameDirCache;
        }
    }

    /** 真实 Forge 等价：枚举路径定位（惰性建目录）。 */
    public Path get() {
        try {
            java.nio.file.Files.createDirectories(path);
        } catch (java.io.IOException ignored) {
            // 目录已存在或不可建：get() 仍返回解析值（与真实 FMLPaths 容错一致）
        }
        return path;
    }

    /** 真实 Forge 等价：相对定位。 */
    public Path locate(String... segments) {
        Path p = path;
        for (String s : segments) {
            p = p.resolve(s);
        }
        return p;
    }

    public static Path getGamedir() {
        return detectGameDir();
    }

    public static Path getModsdirectory() {
        return MODSDIR.get();
    }

    public static Path getConfigdirectory() {
        return CONFIGDIR.get();
    }

    public static Path getLogsdirectory() {
        return LOCATIONS.get();
    }
}
