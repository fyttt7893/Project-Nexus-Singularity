package net.neoforged.fml.loading;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * NeoForge FMLPaths（内核 API 面，行为真实实现；与 forge 侧一致的真实路径解析）。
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

    public Path get() {
        try {
            java.nio.file.Files.createDirectories(path);
        } catch (java.io.IOException ignored) {
        }
        return path;
    }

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
}
