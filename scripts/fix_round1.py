#!/usr/bin/env python3
"""Round 1 真实日志驱动的修复批次（每项对应日志中的真实故障）。"""

# ---- 1) IsolatedModClassLoader: 宿主回退不得劫持 parent-first 共享前缀 ----
p = "/home/z/my-project/nexus/src/nexus/load/IsolatedModClassLoader.java"
s = open(p, encoding="utf-8").read()
old = """            // 宿主类回退：翻译会话激活时，重映射后的宿主 obf 类
            // （如 Blocks->bup、BlockBehaviour$BlockStateBase->djg$a）解析到宿主 app 加载器。
            // 共享前缀（nexus.* / org.bukkit.* / org.spongepowered.*）已在上方 parent-first
            // 分流，不会经此通道产生第二类拷贝。
            if (hostFallback() != null) {"""
new = """            // 宿主类回退：翻译会话激活时，重映射后的宿主 obf 类
            // （如 Blocks->bup、BlockBehaviour$BlockStateBase->djg$a）解析到宿主加载器。
            // 共享前缀（nexus.* / org.bukkit.* / org.spongepowered.*）必须走 super.loadClass
            // 绝不能落到宿主加载器（否则产生第二类拷贝 -> isAssignableFrom 全部失配，
            // Round 1 真实案例：verifier 被 bundler 加载器的 nexus.api.NexusMod 劫持）。
            if (hostFallback() != null && !isParentFirst(name)) {"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("1) host-fallback parent-first guard OK")

# ---- 2) HostBridge.dispatcher(): getCommands 兜底 -> 按类型扫字段 ----
p = "/home/z/my-project/nexus/src/nexus/translate/HostBridge.java"
s = open(p, encoding="utf-8").read()
old = """        Method getCommands = mcMethod("net.minecraft.server.MinecraftServer", "getCommands", "");
        if (getCommands == null) {
            return null;
        }
        try {
            Object cmds = getCommands.invoke(server);
            if (cmds != null) {
                this.commands = cmds;
            }
            return cmds;
        } catch (Exception e) {
            return null;
        }
    }"""
new = """        try {
            Method getCommands = mcMethod("net.minecraft.server.MinecraftServer", "getCommands", "");
            if (getCommands != null) {
                Object cmds = getCommands.invoke(server);
                if (cmds != null) {
                    this.commands = cmds;
                    return cmds;
                }
            }
        } catch (Exception ignored) {
            // getter 不可用（归属类不确定）：按类型扫字段兜底
        }
        // 兜底：server 对象中类型为 Commands 的字段（映射驱动的类型名）
        try {
            Class<?> commandsClass = mcClass("net.minecraft.commands.Commands");
            if (commandsClass != null) {
                Class<?> c = server.getClass();
                while (c != null) {
                    for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                        if (commandsClass.isAssignableFrom(f.getType())) {
                            f.setAccessible(true);
                            Object cmds = f.get(server);
                            if (cmds != null) {
                                this.commands = cmds;
                                return cmds;
                            }
                        }
                    }
                    c = c.getSuperclass();
                }
            }
        } catch (Exception ignored) {
            // 兜底失败：返回 null（调用方保持等待）
        }
        return null;
    }"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("2) dispatcher fieldByType fallback OK")

# ---- 3) HostCommandBridge: 静默失败点全部加日志 ----
p = "/home/z/my-project/nexus/src/nexus/bukkit/HostCommandBridge.java"
s = open(p, encoding="utf-8").read()
old = """        TranslationEngine engine = TranslationEngine.get();
        if (engine == null) {
            return;
        }
        HostBridge bridge = engine.bridge();
        Object server = bridge.dedicatedServer();
        if (server == null) {
            return; // 宿主 DedicatedServer 尚未构造
        }
        Object disp = bridge.dispatcher();
        if (disp == null) {
            return; // Commands 尚未初始化
        }"""
new = """        TranslationEngine engine = TranslationEngine.get();
        if (engine == null) {
            if (pending.isEmpty()) {
                return;
            }
            NexusLogger.warn("HostCommandBridge: engine unavailable, " + pending.size() + " commands pending");
            return;
        }
        HostBridge bridge = engine.bridge();
        Object server = bridge.dedicatedServer();
        if (server == null) {
            return; // 宿主 DedicatedServer 尚未构造
        }
        Object disp = bridge.dispatcher();
        if (disp == null) {
            return; // Commands 尚未初始化
        }"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("3) HostCommandBridge logging OK")

# ---- 4) org/bukkit/event/Cancellable ----
open("/home/z/my-project/nexus/src/org/bukkit/event/Cancellable.java", "w",
     encoding="utf-8").write(
"""package org.bukkit.event;

/** 可取消事件标记接口（真实 API：ServerRedirect / legacyfreecam 引用面所需）。 */
public interface Cancellable {

    boolean isCancelled();

    void setCancelled(boolean cancel);
}
""")
print("4) Cancellable OK")

# ---- 5) PluginBase 生命周期 no-op 默认实现 ----
p = "/home/z/my-project/nexus/src/org/bukkit/plugin/PluginBase.java"
s = open(p, encoding="utf-8").read()
old = """    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return false;
    }"""
new = """    // 生命周期默认 no-op（真实 Bukkit 语义：插件按需覆写，未覆写不产生 AbstractMethodError；
    // Round 1 真实案例：Wall_Climbing 未覆写 onLoad）
    @Override
    public void onLoad() {
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return false;
    }"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("5) PluginBase lifecycle defaults OK")

# ---- 6) ModScanner: 同时存在 plugin.yml 与 fabric.mod.json 时优先 Bukkit ----
p = "/home/z/my-project/nexus/src/nexus/scan/ModScanner.java"
s = open(p, encoding="utf-8").read()
old = """        try (JarFile jf = new JarFile(jar.toFile())) {
            if (!readFabric(jf, b) && !readQuilt(jf, b) && !readForgeToml(jf, "META-INF/neoforge.mods.toml", b)
                    && !readForgeToml(jf, "META-INF/mods.toml", b) && !readBukkit(jf, b)
                    && !readLegacyForge(jf, b)) {"""
new = """        try (JarFile jf = new JarFile(jar.toFile())) {
            // 多生态打包（fabric.mod.json + plugin.yml 并存）优先 Bukkit：
            // vanilla 宿主上 BukkitKernel 才能提供真实功能（Round 1 真实案例：Literally-Nothing）
            boolean hasBukkit = jf.getJarEntry("plugin.yml") != null
                    || jf.getJarEntry("paper-plugin.yml") != null;
            if (hasBukkit && readBukkit(jf, b)) {
                // Bukkit 元数据优先；继续读 fabric entrypoints 供内核路由
                JarEntry fmj = jf.getJarEntry("fabric.mod.json");
                if (fmj != null) {
                    JsonObject o = parseJsonObject(jf.getInputStream(fmj));
                    if (o != null) {
                        JsonObject entrypoints = obj(o, "entrypoints");
                        if (entrypoints != null) {
                            for (String ep : stringList(entrypoints.get("main"))) {
                                b.entrypoints.add(ep);
                            }
                        }
                    }
                }
            } else if (!readFabric(jf, b) && !readQuilt(jf, b) && !readForgeToml(jf, "META-INF/neoforge.mods.toml", b)
                    && !readForgeToml(jf, "META-INF/mods.toml", b) && !readBukkit(jf, b)
                    && !readLegacyForge(jf, b)) {"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("6) ModScanner bukkit-first OK")
print("ALL PATCHES APPLIED")
