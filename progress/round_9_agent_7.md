# Round 9 Agent 7 (SA-9.7) — slimefun onLoad/onEnable 面实测

Task: R9-7. 承接 R8-10 (getClassLoader 已修, 构造段闭环). 目标: 伪场景端到端
BukkitKernel.loadPlugin(slimefun.jar) 构造→onLoad→onEnable→命令注册 单 JVM 实测;
名下修复面 = src/nexus/bukkit/BukkitKernel.java 构造后生命周期段; chaos2 slimefun 槽翻绿验证.

## STATUS: DONE

## 状态
- [x] 进度文件创建（首步纪律）
- [x] 读 R8-10 报告（遗留 = onLoad/onEnable 面未实测, "洋葱外层已剥"）
- [x] 伪场景 harness（/tmp/r97/Run.java: 真实 BukkitKernel.boot + loadPlugin 全链, 复刻 NexusKernel:395-409 调用形态）
- [x] e2e 实测 4 组（见 §三）
- [x] 名下修复 1 处（BukkitKernel.dispatch 禁用插件契约, 见 §二）
- [x] 全树编译验证（7784 文件 javac 21 exit 0）
- [x] chaos2 slimefun 槽验证（Round 01 host=1.21.1 FUNCTIONAL_VERIFIED）
- [x] 最终报告（≤120 词, 文末）

## 一、chaos2 证据（任务②）
- chaos2 启动 15:59:59Z, 引擎 = 15:59 dist build（含 R8-10 修复: JavaPlugin.getClassLoader + BukkitKernel 构造对齐, 15:34/15:46 落树）。
- **Round 01 (host=1.21.1) 槽 54 slimefun-united-4.10-alpha.jar → FUNCTIONAL_VERIFIED**
  `diagnostic: "onEnable executed; commands [/slimefun] registered into host Brigadier"`
  （results/round_1/{summary,verify}.txt + nexus-report.json; 前 16 轮混沌同期恒 FAILED_DIAGNOSED ITE——翻绿确认）
- Round 02 (24w06a) fetch 阶段 FATAL（slot 38 c2me-fabric 网络不可达 Errno 101, 非 slimefun/非本任务面, master 自身跳过进 Round 03）。Round 03 (1.16.5) 进行中（fetch 缓慢）。

## 二、e2e 实测（伪场景, 单 JVM, 真实 slimefun-united-4.10-alpha.jar）
| 组 | 场景 | 结果 |
|---|---|---|
| 1 | 全链 e2e（cp 含 lib/fabric-loader.jar） | plugin=true labels='slimefun' diagnostic=NONE; 但 slimefun onEnable 内 SlimefunExtended.checkEnvironment→checkHybridServer `Class.forName("net.fabricmc.loader.impl.FabricLoaderImpl",false,systemCL)` 命中 → "Hybrid server detected" 自禁 |
| 2 | 同 e2e, cp 改为生产同构（去 fabric-loader.jar; agent jar 无 net/fabricmc/loader/**, javap 实证） | hybrid 门通过; onEnable 继续 → PaperLib.isPaper()=false → "requires Paper" 自禁（**与 chaos2 Round 01 真实 run.out L4773-4781 完全同签名**）→ onDisable backup 链真实执行。全链 diagnostic=NONE ✓ |
| 3 | Paper 标记实验（test-only io/papermc/paper/configuration/Configuration 接口入 cp, 不入树） | isPaper=true → onPluginStart 真实启动 → **ICCE: Found class org.bukkit.inventory.meta.ItemMeta, but interface was expected**（SlimefunGuideItem.<init>:31, stub ItemMeta 为 class vs 真实 Bukkit interface）→ load failed。结论: 伪称 Paper 将把绿槽翻红, 不采纳 |
| 4 | after-fix e2e（R9-7 修复后） | 同组 2 全链 + dispatch '/slimefun' → **CommandException "Cannot execute command 'slimefun' in plugin Slimefun version 4.10-alpha+050decd - plugin is disabled."**（CraftBukkit PluginCommand.execute 原文契约）✓ |

生命周期探针序列与真实 Round 01 逐项 1:1（getClassLoader→onLoad→命令注册→getVersion→getPluginCommand(mohist)→getVersion→getScheduler→PRELOAD PlayerProfile/ADataController×3→getBoolean(backup-data)×2→getOnlinePlayers; Brigadier 注册离线不可达, 其余全同）。

## 三、修复（名下 1 处）
| 文件 | 内容 |
|---|---|
| src/nexus/bukkit/BukkitKernel.java | SimplePluginManager.dispatch 补 CraftBukkit PluginCommand.execute 禁用插件契约: `!cmd.getPlugin().isEnabled()` → throw CommandException("Cannot execute command 'x' in plugin <fullName> - plugin is disabled.")。旧语义: 静默执行已禁用插件真实 onCommand 代码（组 2 实测发现）。slimefun 自禁后其命令在真实 Bukkit 分发面即抛此异常; 混沌槽无影响（slimefun 无 cmd 探针, verdict 由 loadPlugin 结果决定, 已启用插件不受此分支影响） |

## 四、编译验证
- 全树 7784 文件（含本修 + 并行代理新增文件）javac 21 -encoding UTF-8 -nowarn exit 0（首轮一次瞬态 error = 并行树编辑, 复编译即净; javap 确认 tree_out BukkitKernel$SimplePluginManager 含 isEnabled→CommandException→athrow 契约面）。

## 五、边界与后续
- chaos2 引擎 jar 为 15:59 冻结版（master 不逐轮重建）→ 本修不影响进行中混沌; 下轮重建后生效。
- **不采纳 Paper 标记**（组 3 ICCE 实证: org.bukkit.inventory.meta.ItemMeta stub 为 class, 真实为 interface; onPluginStart 深层还有更多 Paper API 面）。若未来要洋葱下剥: ItemMeta interface 化属 MODLIB_API 面, 建议派发（估计 io.papermc/inventory 大面, 非本任务 1 槽范畴）。
- Round 02 网络性 fetch FATAL 归基础设施面（c2me-fabric 候选全失败）, 已在 master_v8.log 留痕。

## 六、最终报告（≤120 词, 贴主代理）
R9-7 完成。伪场景单 JVM 全链实测（真实 slimefun jar 经 BukkitKernel.loadPlugin）: 构造→onLoad→命令注册→onEnable→onDisable→dispatch 全通, diagnostic=NONE, 生命周期探针序列与 chaos2 Round 01 真实日志逐项 1:1。onEnable 内插件自身 Paper 环境门（PaperLib.isPaper=false）自禁 = 插件设计裁决, 真实 run.out 同签名。Paper 标记实验: isPaper=true → ICCE（ItemMeta stub 为 class, 真实为 interface）→ 弃采纳, 避免绿槽翻红。名下修 1 处: BukkitKernel.dispatch 补 CraftBukkit 禁用插件 CommandException 契约（原静默执行死插件代码）。全树 7784 文件 javac exit 0。chaos2 Round 01 slimefun 槽 FUNCTIONAL_VERIFIED（onEnable executed; /slimefun registered）——翻绿确认。Round 02 fetch 网络性 FATAL（非本面）。
