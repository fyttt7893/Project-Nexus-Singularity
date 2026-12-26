#!/usr/bin/env python3
"""Round 1 第二批修复（日志驱动的真实故障逐项归零）。"""

# ---- 1) HostBridge: dedicatedServer/commands/dispatcher 全链路诊断日志 ----
p = "/home/z/my-project/nexus/src/nexus/translate/HostBridge.java"
s = open(p, encoding="utf-8").read()
old = """    /** Commands 实例（MinecraftServer.getCommands()，映射驱动）。 */
    public Object commands() {
        if (commands != null) {
            return commands;
        }
        Object server = dedicatedServer();
        if (server == null) {
            return null;
        }
        try {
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
        }"""
new = """    /** Commands 实例（MinecraftServer.getCommands()，映射驱动 + 类型扫字段兜底）。 */
    public Object commands() {
        if (commands != null) {
            return commands;
        }
        Object server = dedicatedServer();
        if (server == null) {
            return null;
        }
        try {
            Method getCommands = mcMethod("net.minecraft.server.MinecraftServer", "getCommands", "");
            if (getCommands != null) {
                Object cmds = getCommands.invoke(server);
                if (cmds != null) {
                    this.commands = cmds;
                    return cmds;
                }
                System.out.println("[NexusLoader] HostBridge.commands(): getCommands returned null");
            } else {
                System.out.println("[NexusLoader] HostBridge.commands(): getCommands not resolvable via mappings");
            }
        } catch (Exception e) {
            System.out.println("[NexusLoader] HostBridge.commands(): getCommands invoke failed: " + e);
        }"""
assert old in s
s = s.replace(old, new)
old2 = """        } catch (Exception ignored) {
            // 兜底失败：返回 null（调用方保持等待）
        }
        return null;
    }"""
new2 = """        } catch (Exception e) {
            System.out.println("[NexusLoader] HostBridge.commands(): type-scan fallback failed: " + e);
        }
        return null;
    }"""
assert old2 in s
s = s.replace(old2, new2)
open(p, "w", encoding="utf-8").write(s)
print("1) HostBridge diagnostics OK")

# ---- 2) NexusKernel: verifier 探测等待宿主捕获（premain 早于 DedicatedServer 构造） ----
p = "/home/z/my-project/nexus/src/nexus/core/NexusKernel.java"
s = open(p, encoding="utf-8").read()
old = """                loader = buildLoader(a, infraJar, home);
                if (isVerifier) {
                    // verifier：注册到控制台功能验收命令 + 真实执行翻译链
                    nexus.bukkit.BukkitKernel bk = nexus.bukkit.BukkitKernel.get();
                    if (bk != null) {
                        bk.hostBridge().setVerifierLoader(loader);
                    }
                }"""
new = """                loader = buildLoader(a, infraJar, home);
                if (isVerifier) {
                    // verifier：注册到控制台功能验收命令 + 真实执行翻译链。
                    // 重映射后的宿主 obf 类（cws 等）只存在于宿主（bundler）加载器：
                    // 必须等待 HostWeaver 捕获 DedicatedServer（hostLoader 就绪）后再探测。
                    for (int i = 0; i < 180; i++) {
                        nexus.translate.TranslationEngine eng = nexus.translate.TranslationEngine.get();
                        if (eng != null && eng.bridge().dedicatedServer() != null) {
                            break;
                        }
                        Thread.sleep(1000);
                    }
                    nexus.bukkit.BukkitKernel bk = nexus.bukkit.BukkitKernel.get();
                    if (bk != null) {
                        bk.hostBridge().setVerifierLoader(loader);
                    }
                }"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("2) verifier await-capture OK")

# ---- 3) BukkitKernel.loadPlugin: 命令注册先于 onEnable（真实 Bukkit 语义） ----
p = "/home/z/my-project/nexus/src/nexus/bukkit/BukkitKernel.java"
s = open(p, encoding="utf-8").read()
old = """            JavaPlugin plugin = (JavaPlugin) clazz.getDeclaredConstructor().newInstance();
            plugin.init(desc);
            pluginManager.register(plugin);
            plugin.onLoad();
            pluginManager.enablePlugin(plugin);
            StringBuilder labels = new StringBuilder();
            for (Map.Entry<String, Map<String, Object>> e : desc.getCommands().entrySet()) {
                PluginCommand cmd = PluginCommand.create(e.getKey(), plugin);
                for (Map.Entry<String, Object> attr : e.getValue().entrySet()) {
                    if ("permission".equals(attr.getKey()) && attr.getValue() != null) {
                        cmd.setPermission(String.valueOf(attr.getValue()));
                    }
                }
                pluginManager.registerCommand(desc.getName(), cmd);
                if (labels.length() > 0) {
                    labels.append(',');
                }
                labels.append(e.getKey());
                hostBridge.register(cmd);
            }
            return new PluginLoadResult(plugin, labels.toString(), null);"""
new = """            JavaPlugin plugin = (JavaPlugin) clazz.getDeclaredConstructor().newInstance();
            plugin.init(desc);
            pluginManager.register(plugin);
            plugin.onLoad();
            // 命令注册必须先于 onEnable（真实 Bukkit 语义；Round 1 真实案例：
            // ServerRedirect 在 onEnable 中 getCommand("x").setExecutor(...) NPE）
            StringBuilder labels = new StringBuilder();
            for (Map.Entry<String, Map<String, Object>> e : desc.getCommands().entrySet()) {
                PluginCommand cmd = PluginCommand.create(e.getKey(), plugin);
                for (Map.Entry<String, Object> attr : e.getValue().entrySet()) {
                    if ("permission".equals(attr.getKey()) && attr.getValue() != null) {
                        cmd.setPermission(String.valueOf(attr.getValue()));
                    }
                }
                pluginManager.registerCommand(desc.getName(), cmd);
                if (labels.length() > 0) {
                    labels.append(',');
                }
                labels.append(e.getKey());
            }
            pluginManager.enablePlugin(plugin); // onEnable 真实执行
            for (String label : labels.toString().split(",")) {
                if (!label.isEmpty()) {
                    org.bukkit.command.PluginCommand cmd = pluginManager.getPluginCommand(desc.getName(), label);
                    if (cmd != null) {
                        hostBridge.register(cmd);
                    }
                }
            }
            return new PluginLoadResult(plugin, labels.toString(), null);"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("3) command-before-enable OK")

# ---- 4) org.bukkit.Bukkit.getWorlds() 静态转发 ----
p = "/home/z/my-project/nexus/src/org/bukkit/Bukkit.java"
s = open(p, encoding="utf-8").read()
old = """    public static int broadcastMessage(String message) {
        return server.broadcastMessage(message);
    }"""
new = """    public static int broadcastMessage(String message) {
        return server.broadcastMessage(message);
    }

    public static java.util.List<World> getWorlds() {
        return server.getWorlds();
    }"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("4) Bukkit.getWorlds OK")

# ---- 5) 抓取器: 池插件优先老版本（game_version<=1.16.5 优先，避免 adventure/新 API） ----
p = "/home/z/my-project/nexus/scripts/fetch_round_v2.py"
s = open(p, encoding="utf-8").read()
old = """    for v in vs:
        f = (v.get("files") or [None])[0]
        if not f or not f["filename"].endswith(".jar") or f["filename"].startswith("sources"):
            continue"""
new = """    # 优先老 game_version（API 面更小：1.13-1.16 时代插件无 adventure/paper-lifecycle 依赖）
    vs.sort(key=lambda v: (0 if str(v.get("game_version", "")).startswith(("1.13", "1.14", "1.15", "1.16")) else 1))
    for v in vs:
        f = (v.get("files") or [None])[0]
        if not f or not f["filename"].endswith(".jar") or f["filename"].startswith("sources"):
            continue"""
assert old in s
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("5) fetch old-version preference OK")
print("BATCH-2 COMPLETE")
