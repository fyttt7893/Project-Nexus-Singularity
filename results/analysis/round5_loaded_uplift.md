# Round 5 · SA-5.12 · LOADED→FUNCTIONAL 转化路径分析（round_16，73 槽）

- 代理：SA-5.12（Round 5）；拥有文件：本文件 + `progress/round_5_agent_12.md`
- 数据源：`results/round_16/{verify.txt,summary.txt,nexus-report.json,slots.json,nexus-loader.log,latest.log,rcon.log}`、`server/plugins/`（mtime 只读核对）、`nexus-quarantine/*.jar`（字节级只读扫描）、`src/nexus/bukkit/HostCommandBridge.java`（只读）
- 约束遵守：零 git 操作、未改 src/scripts、未启动游戏；分析脚本在 `~/sa512_work/`（仓库外）

## 0. 结论先行

| 类别 | 计数 | 代表 | 补齐成本 |
|---|---|---|---|
| (a) 命令已注册进宿主 Brigadier，但 RCON 未探针 / 探针负结果 | **9** | Chunky ×3、LuckPerms ×3、CoreProtect、Slimefun、ServerRedirect | 低（命令表 1 行 + 桥接 1 行） |
| (b) 有事件监听 / 注册回调，但无真实触发 | **20** | spark ×4、Jade、Mekanism、Carpet、WorldEdit ×2（b-1 注册回调型 9）；Clumps ×5、AppleSkin、PortalGun ×2、Morph、SRParasites、fixture-autocontent（b-2 游戏事件型 11） | b-1 中（内核时序）；b-2 高（需玩家动作） |
| (c) 无任何可观测行为面（只能 LOADED） | **29** | lithium/ferritecore/sodium/krypton/memoryleakfix/noisium/alternate-current 等 21 个纯 mixin 性能模组 + 7 个库/fixture + jei | 不适用（终态） |
| 合计 | **58** | | |

**真实行为级 FUNCTIONAL = 0/73**：verify.txt 的 "FUNCTIONAL 3" 全部是 SANDBOXED（drop-in 槽 #6/#7/#67 计入 functional 计数器），`BEHAVIOR-EVIDENCE rcon=0 / event=0 / data=0`。

**(a) 类可升级规模**：仅补命令表即可安全升级 **1**（Slimefun）；加 1 行桥接修复（控制台权限）后 **5**；再加输出面修复后 **9**。另有 (c) 数据文件路径（SA-5.10 归档 plugins/ 已落地）可从下一轮直接覆盖其中 6 个（Chunky ×3、LuckPerms ×3）。

## 1. LOADED 58 的构成与证据面

### 1.1 构成（verify.txt 行号 = 槽位 idx）

| 来源 | 计数 | 说明 |
|---|---|---|
| 报告 `NEXUS_LOADED` | 46 | 加载/初始化成功，无行为证据 |
| 报告 `FUNCTIONAL_VERIFIED` → `[NO-BEHAVIOR]` 降级 | 9 | Bukkit 路径"onEnable + plugin.yml 命令注册"，SA-4.9 收紧后不再兑换 FUNCTIONAL |
| `RECOGNIZED_ISOLATED[LIBRARY:isolated-by-design]` | 3 | 纯库 jar（qfapi、fixture-sharedlib v1/v2），R9-1 计 LOADED |

### 1.2 运行期已存在的三类证据（按宿主日志实测，非报告标签）

| 证据类型 | round_16 实测 | 说明 |
|---|---|---|
| Brigadier 命令注册 | **11 条**注册行（`HostCommandBridge: '/x' registered into host Brigadier dispatcher (plugin command)`）：`chunky`(×2 槽)、`co`、`core`、`coreprotect`、`luckperms`、`serverredirect`、`fallbackserver`、`ifplayercanredirect`、`ifplayercannotredirect`、`slimefun` | 全部来自 Bukkit 桥接；Forge 侧 `ForgeKernel: RegisterCommandsEvent fired — mods registered 0 real command(s)` |
| 事件真实触发 | 0（verifier 口径） | `FMLCommonSetupEvent posted -> 1 handlers invoked (real dispatch)` 出现于 Clumps-1.16.5 / spark ×2 / NeoForge-spark 段，但紧跟 `posted for <mod> but 0 handlers executed`（handler 抛 `LINKAGE_MEMBER_MISSING`），且批尾无 `lifecycle handlers real-executed Nx` 行 |
| 数据文件写出 | 2 个插件（但本轮归档无 plugins/，verifier 看不到） | `server/plugins/Chunky/config.yml` 78 B @08:23:46（`YamlConfiguration#save` 探针行在场）；`server/plugins/LuckPerms/luckperms-h2-v2.mv.db` 61440 B @08:24:13 |
| RCON 分发 | 4 次到达插件 executor | `BukkitKernel dispatch: 'chunky' -> Chunky.onCommand = true`、`'luckperms' -> LuckPerms.onCommand = true`（随后 `[luckperms-command-executor] Running LuckPerms v5.5.95.`）、`'serverredirect' -> ServerRedirect.onCommand = true` |

### 1.3 58 槽逐槽证据表

列说明：cmd 列 = `slots.cmd`/verify code；Brig = 本槽探测段内注册进宿主的命令；@EH = `BukkitKernel: N @EventHandler methods registered`；save = `YamlConfiguration#save` 探针行数；cmdCls = jar 内引用 `RegisterCommandsEvent`/`CommandRegistrationCallback` 的类；sub = 报告 `eventBusSubscriberClasses`。

| idx | file | eco | mc | verdict | cmd | Brig | @EH | save | cmdCls | sub |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | Clumps-6.0.0.28.jar | forge | 1.16.5 | NL | - | - | - | - | - | 0 |
| 2 | spark-1.10.37-forge.jar | forge | 1.19.2 | NL | spark:NONE | - | - | - | ForgeServerSparkPlugin | 0 |
| 3 | Clumps-forge-1.20.1-12.0.0.4.jar | forge | 1.20.1 | NL | - | - | - | - | - | 0 |
| 4 | spark-1.10.58-forge.jar | forge | 1.20.4 | NL | spark:NONE | - | - | - | ForgeServerSparkPlugin | 0 |
| 8 | PortalGun-1.10.2-6.0.1-fix-1.jar | forge | 1.10.2 | NL | - | - | - | - | - | 0 |
| 9 | PortalGun-1.12.2-7.1.0.jar | forge | 1.12.2 | NL | - | - | - | - | - | 0 |
| 10 | Morph-1.12.2-7.2.1.jar | forge | 1.12.2 | NL | - | - | - | - | - | 0 |
| 12 | SRParasites-1.12.2v1.9.21.jar | forge | 1.12.2 | NL | - | - | - | - | - | 7（STATIC_SUBSCRIBE LINKAGE_VERIFY ×2） |
| 16 | jei-1.20.1-forge-15.75.0.244.jar | forge | 1.20.1 | NL | - | - | - | - | - | 0 |
| 17 | Clumps-neoforge-1.20.2-13.0.0.6.jar | neoforge | 1.20.2 | NL | - | - | - | - | - | 0 |
| 18 | spark-1.10.61-neoforge.jar | neoforge | 1.20.4 | NL | spark:NONE | - | - | - | NeoForgeServerSparkPlugin | 0 |
| 19 | Clumps-neoforge-1.21.1-19.0.0.1.jar | neoforge | 1.21.1 | NL | - | - | - | - | - | 0 |
| 22 | Jade-1.21.1-NeoForge-15.11.0.jar | neoforge | 1.21.1 | NL | - | - | - | - | CommonProxy | 0 |
| 23 | appleskin-neoforge-mc1.21-3.0.9.jar | neoforge | 1.21.1 | NL | - | - | - | - | - | 0 |
| 24 | spark-1.10.124-neoforge.jar | neoforge | 1.21.1 | NL | spark:NONE | - | - | - | NeoForgeServerSparkPlugin | 0 |
| 26 | Mekanism-1.21.1-10.7.20.86.jar | neoforge | 1.21.1 | NL | - | - | - | - | Mekanism | 9（STATIC_SUBSCRIBE 4 项失败） |
| 28 | Clumps-neoforge-1.20.4-15.0.0.2.jar | neoforge | 1.20.4 | NL | - | - | - | - | - | 0 |
| 29 | memoryleakfix-fabric-pre1.17-1.1.5.jar | fabric | 1.16.5 | NL | - | - | - | - | - | 0 |
| 30 | fabric-carpet-1.16.5-1.4.44+v210714.jar | fabric | 1.16.5 | NL | - | - | - | - | -（brigadier 引用 52 类） | 0 |
| 31 | lithium-fabric-mc1.16.5-0.6.6.jar | fabric | 1.16.5 | NL | - | - | - | - | - | 0 |
| 32 | lithium-fabric-mc1.20.4-0.12.1.jar | fabric | 1.20.4 | NL | - | - | - | - | - | 0 |
| 33 | krypton-0.2.3.jar | fabric | 1.20.1 | NL | - | - | - | - | - | 0 |
| 34 | starlight-1.1.2+fabric.dbc156f.jar | fabric | 1.20.1 | NL | - | - | - | - | - | 0 |
| 35 | ferritecore-6.0.1-fabric.jar | fabric | 1.20.1 | NL | - | - | - | - | - | 0 |
| 36 | lazydfu-0.1.3.jar | fabric | 1.19.2 | NL | - | - | - | - | - | 0 |
| 37 | entityculling-fabric-1.12.3-mc1.20.1.jar | fabric | 1.20.1 | NL | - | - | - | - | - | 0 |
| 38 | c2me-fabric-mc1.20.1-0.2.0+alpha.11.18.jar | fabric | 1.20.1 | NL | - | - | - | - | - | 0 |
| 39 | dynamic-fps-3.11.4+minecraft-1.20.2-fabric.jar | fabric | 1.20.4 | NL | - | - | - | - | - | 0 |
| 40 | sodium-fabric-0.5.8+mc1.20.4.jar | fabric | 1.20.4 | NL | - | - | - | - | - | 0 |
| 41 | memoryleakfix-fabric-1.17+-1.1.5.jar | fabric | 1.20.4 | NL | - | - | - | - | - | 0 |
| 42 | noisium-fabric-2.3.0+mc1.20.2-1.20.4.jar | fabric | 1.20.4 | NL | - | - | - | - | - | 0 |
| 44 | krypton-0.2.8.jar | fabric | 1.21.1 | NL | - | - | - | - | - | 0 |
| 45 | noisium-fabric-2.3.0+mc1.20-1.20.1.jar | quilt | 1.20.1 | NL | - | - | - | - | - | 0 |
| 46 | sodium-fabric-0.5.13+mc1.20.1.jar | quilt | 1.20.1 | NL | - | - | - | - | - | 0 |
| 47 | qfapi-7.7.0_qsl-6.3.0_fapi-0.92.2_mc-1.20.1.jar | quilt | 1.20.1 | RI[LIB] | - | - | - | - | - | 0 |
| 48 | lithium-fabric-mc1.20.1-0.11.4.jar | quilt | 1.20.1 | NL | - | - | - | - | - | 0 |
| 49 | alternate-current-mc1.20-1.9.0.jar | quilt | 1.20.1 | NL | - | - | - | - | - | 0 |
| 50 | ferritecore-6.0.3-fabric.jar | quilt | 1.20.4 | NL | - | - | - | - | - | 0 |
| 51 | lithium-fabric-0.15.4+mc1.21.1.jar | quilt | 1.21.1 | NL | - | - | - | - | - | 0 |
| 52 | alternate-current-mc1.21-1.9.0.jar | quilt | 1.21.1 | NL | - | - | - | - | - | 0 |
| 53 | Chunky-1.3.146.jar | paper | 1.18.2 | FV[NB] | chunky:DENIED | chunky | 1 | 1 | - | 0 |
| 54 | slimefun-united-4.10-alpha.jar | bukkit | 1.20.4 | FV[NB] | -:NONE | slimefun | - | 1 | - | 0 |
| 55 | ServerRedirect-Plugin-1.4.3.jar | spigot | 1.16.5 | FV[NB] | serverredirect:DENIED | serverredirect, fallbackserver, ifplayercanredirect, ifplayercannotredirect | 1 | - | - | 0 |
| 56 | worldedit-bukkit-7.3.10-beta-01.jar | paper | 1.20.4 | NL | - | -（`SimpleCommandMap.<init>` 探针在场，命令入 Bukkit CommandMap 未桥接） | 0,0,2 | - | - | 0 |
| 57 | LuckPerms-Bukkit-5.5.95.jar | paper | 1.20.4 | FV[NB] | luckperms:EMPTY | luckperms | 5,2,1,0,1,0（+2 显式 EventExecutor） | - | - | 0 |
| 58 | Chunky-1.3.146.jar | paper | 1.20.4 | FV[NB] | chunky:DENIED | chunky | 1 | 1 | - | 0 |
| 59 | CoreProtect-CE-25.0.jar | paper | 1.21.1 | FV[NB] | -:NONE | co, core, coreprotect | - | - | - | 0 |
| 60 | LuckPerms-Bukkit-5.5.95.jar | paper | 1.21.1 | FV[NB] | luckperms:EMPTY | luckperms | 5,2,1,0,1,0 | - | - | 0 |
| 61 | Chunky-Bukkit-1.4.40.jar | paper | 1.21.1 | FV[NB] | chunky:DENIED | chunky | 1 | 1 | - | 0 |
| 62 | Literally-Nothing.jar | paper | 1.21.1 | NL | - | - | - | - | - | 0 |
| 63 | worldedit-bukkit-7.2.20.jar | paper | 1.18.2 | NL | - | -（同 #56） | 0,0,2 | - | - | 0 |
| 64 | LuckPerms-Bukkit-5.5.95.jar | paper | 1.18.2 | FV[NB] | luckperms:EMPTY | luckperms | 5,2,1,0,1,0 | - | - | 0 |
| 68 | fixture-mixina.jar | fabric | * | NL | - | - | - | - | - | 0 |
| 69 | fixture-mixinb.jar | fabric | * | NL | - | - | - | - | - | 0 |
| 70 | fixture-sharedlib-v1.jar | unknown | * | RI[LIB] | - | - | - | - | - | 0 |
| 71 | fixture-sharedlib-v2.jar | unknown | * | RI[LIB] | - | - | - | - | - | 0 |
| 72 | fixture-autocontent.jar | fabric | 1.20.4 | NL | - | - | - | - | -（诊断已含 `AUTO-CONTENT OK: minecraft:cherry_log present in host registry`） | 0 |
| 73 | fixture-sideclient.jar | fabric | 1.20.4 | NL | - | - | - | - | - | 0 |

NL = `NEXUS_LOADED`；FV[NB] = `FUNCTIONAL_VERIFIED[NO-BEHAVIOR]`；RI[LIB] = `RECOGNIZED_ISOLATED[LIBRARY:isolated-by-design]`。宿主：`host=1.21.1 proto=767`（mc 列为槽位声明目标版本，非宿主）。

## 2. 按证据缺口分类

### (a) 命令已注册进宿主 Brigadier，RCON 未探针 / 探针负结果 — 9 槽

verifier (a) 判据 = `>>> <cmd>` 回显在场 且 响应体非空 且 不含否定文案（`scripts/verify_round.py:164-185`）。9 槽全部满足"命令已注册"，卡点分三层：

| 子类 | 槽 | 命令（Brigadier 注册行提取） | 当前 code | 卡点（根因定位） |
|---|---|---|---|---|
| a-0 从未探针 | #59 CoreProtect-CE-25.0 | `co`, `core`, `coreprotect` | NONE | 不在 `CMDS` 数组（`master_test_runner_v8.sh` 第 8 步 [7/8] 段，当前 :619），slots.cmd 为空 |
| a-0 从未探针 | #54 slimefun-united-4.10-alpha | `slimefun`（别名 sf/sfu 未桥接） | NONE | 同上 |
| a-0 从未探针（别名） | #55 ServerRedirect | `fallbackserver`, `ifplayercanredirect`, `ifplayercannotredirect` | — | 主命令 `serverredirect` 已探针（DENIED），别名从未下发 |
| a-1 已探针 → DENIED | #53 #58 #61 Chunky | `chunky`（建议加 `chunky version`） | DENIED | **桥接缺陷**：`ConsoleSenderImpl.hasPermission()` 恒 `false`（`HostCommandBridge.java:427-430`，`isOp()` 却为 true）→ Bukkit `Command.testPermission` 回 "I'm sorry, but you do not have permission…"。executor 实际已执行（`BukkitKernel dispatch: 'chunky' -> Chunky.onCommand = true`） |
| a-1 已探针 → DENIED | #55 ServerRedirect | `serverredirect` | DENIED | 同上（日志：`dispatch: 'serverredirect' -> ServerRedirect.onCommand = true`，前置 `hasPermission` 探针行） |
| a-2 已探针 → EMPTY | #57 #60 #64 LuckPerms | `luckperms`（建议加 `lp info`） | EMPTY | executor 已执行并输出（`[luckperms-command-executor] Running LuckPerms v5.5.95.`），但 LuckPerms 经 adventure `Component` 发送，不走 `sendMessage(String)` 桥 → RCON 响应体为空 |

**注意（假通过风险）**：CoreProtect `plugin.yml` 为 `co/core/coreprotect` 声明了自定义 `permission-message: "§3CoreProtect §f- You do not have permission to do that."`。在 `hasPermission=false` 现状下补探针，响应体非空且不含 verifier 否定文案 → 会被判 `co:OK` → **假 FUNCTIONAL**。因此 #59 不能"仅补命令表"，必须先修 hasPermission 或把该文案加入 `RCON_NEGATIVE_BODIES`。

### (b) 有事件监听 / 注册回调，但无真实触发 — 20 槽

| 子类 | 槽（计数） | 监听面（jar 字节扫描 + 日志） | 为何没触发 | 补齐成本 |
|---|---|---|---|---|
| b-1 注册回调型（服务端动作 = 正确派发注册事件） | #2 #4 #18 #24 spark（4） | `ForgeServerSparkPlugin`/`NeoForgeServerSparkPlugin` 引用 `RegisterCommandsEvent`；`ForgeSparkMod` ctor 调 `MinecraftForge.EVENT_BUS.register(this)` | 内核对整批只派发一次 `ServerAboutToStartEvent`/`RegisterCommandsEvent`（日志 4855-4862 行），此时各 Forge 舱已卸载、`unregisterAll purged 1 leaked handler(s)` → `posted -> 0 handlers`，`mods registered 0 real command(s)`；slots.cmd=`spark` 若探针只会得 UNKNOWN | 中：舱存活期内派发 RegisterCommandsEvent，或保留舱到宿主捕获后再卸载 |
| b-1 | #22 Jade-1.21.1 | `CommonProxy` 引用 `RegisterCommandsEvent` | 同上 | 中（同上） |
| b-1 | #26 Mekanism-1.21.1 | `Mekanism` 引用 `RegisterCommandsEvent`；`eventBusSubscriberClasses=9` | 同上 + STATIC_SUBSCRIBE 4 项失败（CLASS_NOT_FOUND ×2 / LINKAGE_MEMBER_MISSING / STATIC_INIT_FAILED） | 中高 |
| b-1 | #30 fabric-carpet-1.16.5 | brigadier 引用 52 类；命令经 Fabric API `CommandRegistrationCallback` + `CarpetServer::onServerStarted` 注册 | 诊断 `SERVER_INITIALIZER -> initializer has no onInitialize/onServerStartup`：服务端初始化回调未被调用，Fabric API 事件面无仿真 | 高（需 Fabric API 回调仿真） |
| b-1 | #56 #63 worldedit-bukkit（2） | plugin.yml 无 commands；`onEnable` 经反射构造 `SimpleCommandMap` 注册 50+ 命令（探针行 `SimpleCommandMap.<init>(org.bukkit.Server)`） | 命令进了 Bukkit CommandMap 但 `HostCommandBridge` 只桥接 plugin.yml `PluginCommand` → 宿主 Brigadier 无节点 | 中：桥接 CommandMap 动态注册 |
| b-2 游戏事件型（需玩家/世界动作） | #1 #3 #17 #19 #28 Clumps（5） | `MinecraftForge.EVENT_BUS` 引用；1.16.5 版 `FMLCommonSetupEvent` handler 抛 `NoSuchMethodError`（LINKAGE_MEMBER_MISSING） | 需玩家拾取 XP 等动作；headless 不可达 | 高 |
| b-2 | #23 appleskin | EventBus 引用 14 类、数据包 | 进食/饱和事件需玩家 | 高 |
| b-2 | #8 #9 PortalGun（2）、#10 Morph-1.12.2 | `MinecraftForge.EVENT_BUS` 引用 | 物品/实体交互 | 高 |
| b-2 | #12 SRParasites | `eventBusSubscriberClasses=7`，STATIC_SUBSCRIBE `VerifyError` ×2 | 世界生成/注册处理器链接失败 | 高 |
| b-2（廉价例外） | #72 fixture-autocontent | 探针已执行真实注册表查询 | verifier (b) 只认 `translation verified`+`[ OK]`，不认 `AUTO-CONTENT OK … present in host registry` | 低：verifier 增一个诊断标记 |

### (c) 无任何可观测行为面（只能 LOADED）— 29 槽

| 子类 | 槽（计数） | 说明 |
|---|---|---|
| 纯 mixin 性能/客户端模组 | lithium ×4（#31 #32 #48 #51）、ferritecore ×2（#35 #50）、sodium ×2（#40 #46）、krypton ×2（#33 #44）、memoryleakfix ×2（#29 #41）、noisium ×2（#42 #45）、alternate-current ×2（#49 #52）、lazydfu #36、entityculling #37、c2me #38、dynamic-fps #39、starlight #34 = **21** | jar 无命令类、无生命周期回调引用；"mixin config 注册"本身即其加载路径（诊断 `MIXIN-ONLY load OK … registered=N, conflict-gated=M`）。sodium/dynamic-fps/entityculling 为客户端模组，专用服务器上本无行为面 |
| 库 / fixture（设计即无行为面） | qfapi #47、fixture-sharedlib v1/v2 #70 #71（R9-1 库）、fixture-mixina/mixinb #68 #69（mixin 冲突场景）、fixture-sideclient #73（客户端入口场景）、Literally-Nothing #62（plugin.yml 无命令，"does literally nothing"） = **7** | LOADED 即正确终态 |
| 仅客户端/玩家交互面 | jei #16 = **1** | 服务端只有配方注册表同步，无命令、无服务端事件 |

## 3. 可执行清单

### 3.1 (a) 类命令表（Brigadier 注册日志提取）

| 优先级 | 槽 | 命令 | 前置条件 | 预期 |
|---|---|---|---|---|
| P0（仅加表） | #54 slimefun | `slimefun` | 无（plugin.yml 无 permission，executor 走 `sendMessage(String)`） | `slimefun:OK` → FUNCTIONAL（+1） |
| P0（加表 + 1 行桥接） | #53 #58 #61 Chunky | `chunky`, `chunky version` | `ConsoleSenderImpl.hasPermission` 对控制台返回 true（Bukkit 语义） | `chunky:OK`（+3） |
| P0（同上） | #55 ServerRedirect | `serverredirect version`, `fallbackserver`, `ifplayercanredirect`, `ifplayercannotredirect` | 同上 | 任一 OK（+1） |
| P0（同上 + 否定文案） | #59 CoreProtect | `co`, `core`, `coreprotect` | 同上；并把 `You do not have permission to do that.` 加入 `RCON_NEGATIVE_BODIES` 防假通过 | `co:OK`（+1） |
| P1（输出面） | #57 #60 #64 LuckPerms | `luckperms`, `lp info` | adventure `Component` 输出桥接到 `CommandSourceStack`，或 verifier (a) 接受 `BukkitKernel dispatch: '<cmd>' -> <Plugin>.onCommand = true` 作为分发证据 | `luckperms:OK`（+3） |
| P1（别名桥接） | #54 | `sf`, `sfu`；#59 `core`/`coreprotect` 已桥接 | `HostCommandBridge.register` 同时注册 plugin.yml aliases | 可选 |

**规模**：P0 仅加表 = 1；P0 含桥接修复 = 5；全部 = 9。

### 3.2 harness 侧两条零 src 成本

1. **(c) 数据文件路径**：SA-5.10 已把 `plugins/` 归档（`master_test_runner_v8.sh` 归档段 `PLG_SRC="server/plugins"`，当前 :703-722；round_16 归档尚无该目录）。round_16 实测 Chunky `config.yml`（78 B）与 LuckPerms H2 库（61440 B）均在启动锚点后写出 → 自下一轮起 Chunky ×3 + LuckPerms ×3 经 (c) 直接 FUNCTIONAL（+6，与 3.1 P0/P1 重叠）。建议轮前清理 `server/plugins/<id>/`，避免跨轮残留（本目录跨轮持久，仅靠锚点 mtime 过滤）。
2. **rcon 探针会话截断**：`CMDS` 数组 9 条，`rcon.log` 只落 6 条，宿主日志只见 4 次 bridge dispatch；`chunky version` / `lp info` / `serverredirect version` 从未到达服务端，且 rcon.log 无 traceback。需在 `rcon_client.py` 加逐条 flush + 异常落盘，否则 3.1 的子命令探针可能同样丢失。

### 3.3 (b-1) 内核时序（REQUESTS，非本代理范围）

Forge 批次在宿主捕获前卸载全部舱，`ServerAboutToStartEvent`/`RegisterCommandsEvent` 对任何模组都 `0 handlers` → spark ×4、Jade、Mekanism 的 `/spark`、`/jade`、`/mek` 永无注册机会。若改为"舱存活期内派发 RegisterCommandsEvent"，这 6 槽即从 (b-1) 转为 (a)，再按 3.1 探针即可升级。
