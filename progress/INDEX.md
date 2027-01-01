# progress/INDEX — 子代理进度文件总索引

> 更新时间：**2027-01-01 12:45 UTC**（SA-4.16 / Task R4-16 滚动维护；R2-16 建档、
> R3-16 首维护）。
> Round 1 集成 commit 83d3bf18、Round 2 集成 commit 0b701b2b（门禁 7/7、构建 OK）。
> **Round 3 集成 commit 647dd9e8**（15+1/16——SA-3.7 超时由主代理接管收尾；门禁
> 7/7、构建 OK、双端强化测试全绿：五宿主 HOST_OK / GUI_SHOT=OK 54079B /
> [NEXUS-GUI-PROOF]+Mixin applied to PASS / NEGATIVE-GATE: OK / BASE-VERSION 5/5）。
> Round 4 各进度文件由子代理**自建**，本索引"跑到哪索引到哪"——快照后新建或
> 状态翻转的文件以集成阶段复扫为准。状态列：DONE=子代理自报完成；
> IN_PROGRESS=进行中。「REQUESTS 消账」判定依据 = 集成 commit `647dd9e8`
> 后树内实测（接线点 / 日志面 / 制品打包逐项 grep 复核，非自报）。

## 索引表（progress/round_*_agent_*.md）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 关键 REQUESTS 消账 |
|---|---|---|---|---|---|
| R1 | SA-1.1 | `round_1_agent_1.md` | Mixin 运行时重映射根治 + 配置分片 | DONE | 大部消账：分片/IRemapper 入树并集成（R1）；tiny 表补全由 R2-1 落地（44→203 条）；HostWeaver 注释残留由 R3-2 清理（台账 R1-1 #2 已消） |
| R1 | SA-1.2 | `round_1_agent_2.md` | GUI 特征日志 + 真实截图双重验证 | DONE | 消账：`[NEXUS-GUI-PROOF]`/`Mixin applied to`/`Env=CLIENT` 全落地（R1 集成）；fat jar 由集成重建（R1/R2 两次） |
| R1 | SA-1.3 | `round_1_agent_3.md` | Installer 依赖纯净度审计 | DONE | 消账：集成重建后安装器 12/12（R1）；服务端模式硬化按集成裁决保留；profile 单一代码路径待主代理（台账 R1-3 #3） |
| R1 | SA-1.4 | `round_1_agent_4.md` | 严格测试断言强化 | DONE | 消账：特征日志 / 负面断言 / NEGATIVE-GATE 全落地（R1 集成） |
| R1 | SA-1.5 | `round_1_agent_5.md` | NSME Top5 跨命名空间桥接 | DONE | 消账：#1 五亚族诊断接线由 R2-4 落地（nsmeFamilyCounts）；#3 tiny 接线由 R2-6 落地（tiny v2 真实解析）；#2 remapper 侧 stubSignatureSpec 消费仍待落地（R2-5 桩侧已备） |
| R1 | SA-1.6 | `round_1_agent_6.md` | SRG 运行时成员映射链路强化 | DONE | 消账：resolveField/resolveMethodName 接线（R1）；ObfuscationReflectionHelper SRG 链由 R2-3 落地；mcp_config 宿主版补拉待主代理（台账 R1-6 #2） |
| R1 | SA-1.7 | `round_1_agent_7.md` | Bukkit 深层 API 补全 | DONE | 部分消账：#3 UOE 由集成专用异常消账（R1）；#4/#6 由 R2-7 落地（ServicesManager+版本表）；#1/#2 BukkitKernel 收敛未落地（R3-7 未触，见台账 R1-7 #1/#2） |
| R1 | SA-1.8 | `round_1_agent_8.md` | JarJar 嵌套依赖运行时提取强化 | DONE | 消账：NexusKernel 委托接线（R1 集成）；R2-12 补 extractedCount 计数面 |
| R1 | SA-1.9 | `round_1_agent_9.md` | DropIn 远古模组沙箱强化 | DONE | 消账：installLegacyShims（NexusKernel:802）/ legacyEntryCandidates（R1）；#3 DropInDetector 判据由 R2-8 落地（this_class 主判据）；#1c sandboxedOutcome 收拢未消费（台账 R1-9 #1c） |
| R1 | SA-1.10 | `round_1_agent_10.md` | Mixin 冲突调和与用户接管 | DONE | 部分消账：reconcile 接线（R1）；R2-10 补查询 API + 对账清理；R3-10 落地注册前门禁；#1 第三方配置注册统一接线仍开放（台账 R1-10 #1） |
| R1 | SA-1.11 | `round_1_agent_11.md` | EcosystemDetector 历史加载器识别完善 | DONE | 消账：#1 回灌由 R2-9 落地（前提系显示伪影，已勘误）；#2/#3 由 R3-11 落地；#4 Ecosystem 常量待后续 |
| R1 | SA-1.12 | `round_1_agent_12.md` | JavaVersionTranspiler 跨版本降级稳定化 | DONE | 消账：NexusClassLoader:278 切 nexus.load（R1）；文档 F11 行指 nexus.load 由 R2-16 落地；NexusKernel boot 行由 R2 集成落地（NexusKernel:84） |
| R1 | SA-1.13 | `round_1_agent_13.md` | OpenGLRendererBridge LWJGL 桥接完善 | DONE | 消账：#1/#4 GL11/GL13/GL20 垫片 + Display 委托由 R2-2 落地；#3 acceptance 断言由 R3-1 落地；GLU 纯 Java 重建待后续 |
| R1 | SA-1.14 | `round_1_agent_14.md` | modpack_test_runner.sh 极限整合包测试基础设施 | DONE | 消账：#2 验证入口调度由 R2-13 落地（--verify-cmd 真跑）；#1 py7zr 环境/调度类无代码欠账；#3/#4 事实归档 |
| R1 | SA-1.15 | `round_1_agent_15.md` | 代码审查门禁 7/7 维护与运行 | DONE | 消账：#1 STUB 字面（R1-9）、#2 nsme 空方法体（集成）、#3 UnsafeValues UOE（集成）、#6 WARN 复核由 R2-15 落地、#7 门禁复跑 R2 集成 7/7；#5 HostWeaver javadoc 残留由 R3-2 落地 |
| R1 | SA-1.16 | `round_1_agent_16.md` | Documentation v9.6 Sync & Verification | DONE | 消账：#1 计数集成重算一致（R1）；#2 路径前缀补全由 R2-16 落地 |
| R2 | SA-2.1 | `round_2_agent_1.md` | Mixin 运行时重映射深化 | DONE | 消账：tiny 44→203 条（官方 ProGuard 五宿主逐行确证）+ mojmap MixinTitleScreen 统一路由 TitleScreenHook + IRemapper selfTest；真实 1.21.1 客户端 JVM 级全链验证（fof 织入 + Mixin applied to + 零 PREPARE 毒化）；REQUESTS 见台账（client 映射补齐等 5 项均非阻塞） |
| R2 | SA-2.2 | `round_2_agent_2.md` | LWJGL2 GL 垫片接线（R1-13 桥接成果→mod 舱可见面） | DONE | 消账：GL11/GL13/GL20 垫片 187 方法 + GLConstants 267 常量 + Display 委托 DisplayBridge + LWJGL2Shim 防自转发守卫；列表族接线同轮落地，R3-3 复核双向零缺口（Bridge 192=垫片 192）；垫片入 dist jar 实证（org/lwjgl/opengl/GL11.class 打包在案） |
| R2 | SA-2.3 | `round_2_agent_3.md` | ObfuscationReflectionHelper 接 SRG 链 | DONE | 消账：R1-6 #3 落地（findField/findMethod 行为级接 srgChain，16/16 断言）；REQUESTS 两项均为可选加固（台账 R2-3） |
| R2 | SA-2.4 | （progress 文件未建档） | NSME 五亚族诊断接线 | DONE（树内实证） | 消账：R1-5 #1 落地——NexusKernel nsmeFamilyCounts + annotateNsmeSubfamily（L254/L413-416/L459，`R2-4` 注释在树）；其 REQUESTS 经主代理派发转达（无建档文本），MissingSymbol.toString 分隔符由 R3-2 落地 |
| R2 | SA-2.5 | `round_2_agent_5.md` | ContentInjector 桩签名修正 | DONE | 消账：newEventChannel Object 容忍重载落桩（spec 逐字一致 + 自测 ALL PASS）；remapper 侧 stubSignatureSpec 消费待 SA-1.1/后续（台账 R2-5 #1/#3） |
| R2 | SA-2.6 | `round_2_agent_6.md` | Fabric tiny 数据源接线 | DONE | 消账：R1-5 #4 落地——tiny v2 真实解析（7774 类/73034 成员），修正 R1-5 假想序解析对真实文件零命中缺陷；resolveDiagnostic 反射重试消费点由 R3-6 落地（台账 R2-6 #1） |
| R2 | SA-2.7 | `round_2_agent_7.md` | Bukkit API 第二波 | DONE | 消账：R1-7 #4/#6 落地（ServicesManager 全链 + 1.20.5=3839）+ PDC 12 单例/字节往返/14 持有者真容器 + 71 方法（77/77 冒烟）；BukkitKernel 侧收敛（#1/#2）R3-7 未触、转后续轮 |
| R2 | SA-2.8 | `round_2_agent_8.md` | DropInDetector 判据升级 | DONE | 消账：R1-9 #3 落地——this_class 主判据（MITE=2/BTW=1 原始 zip 实证，13 PASS/0 FAIL）；REQUESTS 无阻塞项 |
| R2 | SA-2.9 | `round_2_agent_9.md` | ModScanner Morph 回灌 + UNKNOWN 统一入口 | DONE | 消账：R1-11 #1 落地——backfillFromEcosystemDetector（仅 VERIFIED 回填）+ `${file.jarVersion}` 回填；揭穿「[ods]] 损坏表头」显示伪影（R1-11 前提勘误）；dependencies 双收由 R3-11 落地（台账 R2-9 #2） |
| R2 | SA-2.10 | `round_2_agent_10.md` | MixinConflictHandler 会话内执行面 | DONE | 消账：查询 API（isDisabled/isDisabledConfig/sessionLosers）+ 陈旧禁用对账清理 + 23/23 selfTest；MixinSupport 侧消费门禁由 R3-10 落地（第三方注册接线仍待 SA 侧）；ConflictResolver 三项由 R3-2 落地 |
| R2 | SA-2.11 | `round_2_agent_11.md` | 验收脚本特征日志字面量契约统一 | DONE | 消账：R1-4 契约面落地——gate_literals.sh/py 单一来源 + 消费方逐字节一致；master/judge 接入契约由 R3-1 落地（契约扩至 35 项，台账 R2-11 #1） |
| R2 | SA-2.12 | `round_2_agent_12.md` | V8SelfTest 自检面扩展 | DONE | 消账：`[V8-SELFTEST]` 计数面 + transpiler 读数切 nexus.load；#1 NexusKernel boot F11-TRANSPILER 切 nexus.load 由 R2 集成落地（NexusKernel:84 实证） |
| R2 | SA-2.13 | `round_2_agent_13.md` | modpack --verify-cmd 验证入口 | DONE | 消账：R1-14 #2 落地——v9.6 runner（--verify-cmd 占位符/--limit/--wave/--slot-timeout/失败归纳）真跑验证（dry-run 78 槽回归 + 单槽真跑全矩阵）；gate_literals 对齐与 -j 并发由 R3-4 落地（台账 R2-13 #1/#2） |
| R2 | SA-2.14 | `round_2_agent_14.md` | GL 矩阵验收断言 + LWJGL 桥接扩面收尾 | DONE | 消账：GLListBridge 六方法 + acceptanceLine()（`[F12-GL-MATRIX]` 证据行）；acceptance 断言由 R3-1 落地；列表族双向零缺口由 R3-3 复核（Bridge 192=垫片 192） |
| R2 | SA-2.15 | `round_2_agent_15.md` | code_review WARN 复核归档 + 门禁鲁棒性 | DONE | 消账：R1-15 #6/#7 落地——4 条 WARN W?-OK 标记归档 + 混淆名三源合并（10 名实测）+ OBF_LIT/OBF_DESC 精确正则；#1 文档回填由 R2 集成落地（29213 批） |
| R2 | SA-2.16 | `round_2_agent_16.md` | 文档 Round 1 完成态收尾 + progress 索引 | DONE | 消账：CHANGELOG/DOCUMENTATION R1 完成态 + 本索引建档 + verify_docs 复核；#1 指标回填由 R2 集成落地；#2 INDEX 复扫由 R3-16/R4-16 滚动承接 |
| R3 | SA-3.1 | `round_3_agent_1.md` | 验收断言 F12-GL-MATRIX + master/judge 接入共享字面量契约 | DONE | 消账：R1-13 #3 / R2-11 #1 / R2-14 #1 全落地——acceptance F12 段真实跑 + 证据行断言；契约 26→35 项；master_v8/dual_end_judge 全量接契约（R3 集成实证） |
| R3 | SA-3.2 | `round_3_agent_2.md` | ConflictResolver NPE 根修 + 跨代理杂项消账 | DONE | 消账：R2-10 #2/#3a/#3c 落地（NPE 三元守卫 + removeDecision/pruneDecisions + decidedBy 三参）；R2-4② 分隔符落地；R1-1 #2 / R1-15 #5 HostWeaver 残留 11 文件清理；R2-12 #1 复核已在树 |
| R3 | SA-3.3 | `round_3_agent_3.md` | GL 列表族垫片接线（R2-14 REQUEST #2）+ 全垫片方法覆盖复核 | DONE | 消账：R2-14 #2 复核通过；Bridge 192=垫片 192 双向零缺口（glCallLists 缓冲族 4 变体 + glUniformMatrix4fv）；GAP 清单 #1-#15 转后续轮 |
| R3 | SA-3.4 | `round_3_agent_4.md` | modpack runner 并发 + gate_literals 接入 + F7 客户端模板（R2-13 REQUESTS 落地） | DONE | 消账：R2-13 #1/#2/#3 全落地（source gate_literals.sh + -j N 真并发真跑 -j2/-j3/-j4 + F7 模板示例） |
| R3 | SA-3.5 | `round_3_agent_5.md` | 真实模组 NSME 主线攻坚 | DONE | 消账：SrgGapReport 入树（六级成因 + selfTest 15 项）；全池矩阵（HOST_MEMBER_MISS 3125 可行动）；数据源/桥接扩展 REQUESTS 转主代理 |
| R3 | SA-3.6 | `round_3_agent_6.md` | NsmeBridgeFabricMember 消费点接线（R2-6 REQUEST #1 落地） | DONE | 消账：R2-6 #1 落地（runProbes 反射重试改判 + intermediary 回退链） |
| R3 | SA-3.7 | `round_3_agent_7.md` | Bukkit API 第三波（SlimeFun 重型依赖面） | DONE（主代理接管） | 子代理超时中断；主代理接管收尾（112 文件 +2240 行 + 8 处 LITERAL_BODY 补探针，编译 EXIT=0）；BukkitKernel 收敛面（R1-7 #1/#2、R2-7 #1/#2）未触，仍待后续 |
| R3 | SA-3.8 | `round_3_agent_8.md` | NCDFE 家族静态分析（component_pool 真实依赖缺口） | DONE | 消账：常量池扫描（66 jar / 752,636 外部引用）；新桩 8 文件 9 类入树 |
| R3 | SA-3.9 | `round_3_agent_9.md` | Rift/Meddle 监听接口精确名单（R1-9 REQUEST #5 落地） | DONE | 消账：R1-9 #5 落地——KNOWN_INTERFACES 1→44（GitHub 一手源码确证；rift.listener.* 规格名未闭环不补，如实记档） |
| R3 | SA-3.10 | `round_3_agent_10.md` | Mixin 冲突调和织入侧接线（R2-10 REQUESTS 落地） | DONE | 消账：MixinSupport.addConfig 注册前门禁（isRegistrationBlocked + MIXIN-SKIP）+ 指纹删除门面 + decidedBy 结构化记录 + selfTest 38/38；第三方配置注册统一走 addConfig 仍待 SA 侧（沿 R1-10 #1） |
| R3 | SA-3.11 | `round_3_agent_11.md` | FishModLoader 语料闭环 + Cursed/Legacy Fabric 细分 | DONE | 消账：R1-11 #2/#3 落地（fml.mod.json 根描述符 VERIFIED + cursed/legacy 细分）；R2-9 #2 依赖双收去重落地；R1-11 #4 Ecosystem 常量仍未动 |
| R3 | SA-3.12 | `round_3_agent_12.md` | Transpiler 边缘矩阵 + ExitGuard halt 复核归档 | DONE | 消账：真实矩阵 11,386 类 / 333 降级产物加载 VerifyError=0；halt 拦截实证 PASS（零源码改动） |
| R3 | SA-3.13 | `round_3_agent_13.md` | LWJGL 输入桥（Keyboard/Mouse → GLFW/桩） | DONE | 消账：`src/nexus/render/input/InputBridge.java` 入树 + Keyboard/Mouse 行为级强化（R3-16 REQ#3 文档路径引用由 R4-16 补） |
| R3 | SA-3.14 | `round_3_agent_14.md` | 整合包依赖冲突静态检测器 | DONE | 消账：depscan 三清单（重复 modid / 依赖缺失 / 版本冲突）；Beta 1.7.4 崩溃源 mod_SolarStrobe 缺失实证；落地 patch → R4-6 承接 |
| R3 | SA-3.15 | `round_3_agent_15.md` | 门禁巡检与漂移修复 | DONE | 消账：Round 3 在途漂移记录 + 门禁 7/7 维持（集成期 29567 批回填） |
| R3 | SA-3.16 | `round_3_agent_16.md` | 文档 Round 2 收尾 + REQUESTS 总消账台账 | DONE | 消账：CHANGELOG/INDEX R2 完成态 + 台账建档；REQ#1 指标重算由 R3 集成落地；REQ#2 INDEX 复扫由 R4-16 本轮落地；REQ#3 由 R4-16 本轮落地 |

**Round 3 终态：16/16 文件全部 DONE**（SA-3.7 超时由主代理接管，计 15+1/16；
R3-14 快照后由 IN_PROGRESS 翻 DONE——末段 STATUS: DONE 在档）。

### Round 4（在建，快照 12:45 UTC）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 备注 |
|---|---|---|---|---|---|
| R4 | SA-4.1 | `round_4_agent_1.md` | 服务端探测 total=0 根因修复 | IN_PROGRESS | 快照收录（双端 summary 服务端 NEXUS-ROUND-SUMMARY total=0 主攻） |
| R4 | SA-4.2 | `round_4_agent_2.md` | BOTH_FAIL 家族攻坚 | IN_PROGRESS | 快照收录（dual_end BOTH_FAIL=36 联合槽位归因） |
| R4 | SA-4.6 | `round_4_agent_6.md` | modpack runner 盲区修复 + depscan 落地 | IN_PROGRESS | 快照收录（承接 R3-14 REQUESTS：--depscan 入 runner + 盲区槽位） |
| R4 | SA-4.13 | `round_4_agent_13.md` | NEXUS-CHANNELS / 网络验证面一致性检查 | IN_PROGRESS | 快照收录 |
| R4 | SA-4.14 | `round_4_agent_14.md` | modpack --limit 8 全链真跑与归纳 | IN_PROGRESS | 快照收录 |
| R4 | SA-4.15 | `round_4_agent_15.md` | 门禁巡检（并行在途盯梢） | IN_PROGRESS | 快照收录（含 verify_docs 漂移记录） |
| R4 | SA-4.16 | `round_4_agent_16.md` | 文档 Round 3 收尾 + 双端全绿记录 | IN_PROGRESS | 本索引维护者（本台账 R3 消账更新） |

**尚未建档的 Round 4 代理**（快照 12:45 UTC 时点）：SA-4.3/4.4/4.5/
4.7..4.12——文件由子代理自建，建档后由下轮 INDEX 或集成阶段补录。

## REQUESTS 总消账台账（Round 1/2 全量 + Round 3 消账态；基准树 = commit 647dd9e8）

> 状态口径：**已落地（X）**=树内实测在案（X=落地轮次/代理）；**部分**=部分落地；
> **待落地**=有明确承接方；**主代理决策**=需主代理裁决/调度；**事实归档**=无需代码
> 变更的说明性条目。判定基准树 = commit `647dd9e8` + R4-16 本轮 grep 复核
> （Round 3 消账态：R3 各代理交付以树内实测 + 引擎 647dd9e8 集成横幅为准）。

### Round 1

| 源 | # | 条目摘要 | 状态 |
|---|---|---|---|
| R1-1 | 1 | src/org/bukkit 并行编译破损 | 已落地（R1/R2 集成收敛，R2-7 后全绿） |
| R1-1 | 2 | HostWeaver 历史注释残留清理 | 已落地（R3-2：11 文件措辞同步，含日志串与 javadoc；验收脚本 grep 零命中实证） |
| R1-1 | 3 | tiny owner 未知成员补全（宁缺毋错） | 已落地（R2-1：44→203 条，官方 ProGuard 逐行确证；client 映射缺 3 版 → R2-1 台账 #1 待主代理数据面） |
| R1-1 | 4 | verifyTitleScreen 混淆客户端预期 FAIL 行为 | 事实归档（行为等价说明） |
| R1-1 | 5 | IRemapper mojmap 桩宿主反向挂载 | 主代理决策（需另立任务评估） |
| R1-2 | 1 | MixinTitleScreen 路由 TitleScreenHook | 已落地（R2-1） |
| R1-2 | 2 | "Mixin applied to" 日志面 | 已落地（R1 集成，MixinSupport） |
| R1-2 | 3 | fat jar 重建 | 已落地（R1/R2 两次集成重建） |
| R1-2 | 4 | xvfb xauth/libXtst 环境事实 | 事实归档（runner 自动降级） |
| R1-3 | 1 | 重建后 test_installer 12/12 | 已落地（R1 集成） |
| R1-3 | 2 | 服务端模式硬化行为保留 | 已裁决（集成保留） |
| R1-3 | 3 | build.sh profile 单一代码路径（InstallProfileBuilder --emit） | 待落地（主代理/后续，非阻塞） |
| R1-4 | 1 | `[NEXUS] Mixin applied to` 字面量 | 已落地（R1 集成） |
| R1-4 | 2 | `[NEXUS-GUI-PROOF]` + Env=CLIENT | 已落地（R1 集成） |
| R1-4 | 3 | 特征日志落地前 GUI FAIL 预期 | 已消（特征日志已落地） |
| R1-5 | 1 | NSME/NSFE 五亚族分类钩子 | 已落地（R2-4：nsmeFamilyCounts + annotateNsmeSubfamily） |
| R1-5 | 2 | SRG 成员三级解析运行期接线 | 已落地（R1 集成 + R2-4 诊断接线） |
| R1-5 | 3 | remapper 侧消费 stubSignatureSpec | 部分（R2-5 桩侧六键容面已备；descTypeRefs/ctorRefs 归一待 SA-1.1/后续） |
| R1-5 | 4 | Fabric tiny 数据源接线 | 已落地（R2-6） |
| R1-5 | 5 | nsme/ 构建装配入内核链 | 已落地（R1 集成，nsme/13 类） |
| R1-5 | 6 | family_delta 对照验证靶 | 主代理决策（双端真测集成期在跑） |
| R1-6 | 1 | NamespaceRemapper 切 resolveMethod/resolveField | 已落地（R1 集成） |
| R1-6 | 2 | 补宿主版 mcp_config zip | 待落地（主代理数据面） |
| R1-6 | 3 | ObfuscationReflectionHelper 接 SRG 链 | 已落地（R2-3） |
| R1-7 | 1 | BukkitKernel disablePlugin 补 HandlerList.unregisterAll | 待落地（R3-7 主代理接管仅落 SlimeFun API 面，未触 BukkitKernel 收敛；转后续轮） |
| R1-7 | 2 | SimplePluginManager 下沉复用 | 部分（UnsafeValues hostVersion 三层解析已落地 R2-7；SimplePluginManager 收敛待后续——R3-7 未触） |
| R1-7 | 3 | net/minecraft NBT codec 桩 | 部分（UOE 已由集成专用异常消账；真实 codec 桩下沉待后续） |
| R1-7 | 4 | ServicesManager.unregisterAll(Plugin) | 已落地（R2-7 接口+标准实现；nexus 侧 override 转后续轮） |
| R1-7 | 5 | CustomEventListener 不补 | 已裁决（零引用维持） |
| R1-7 | 6 | 数据版本表扩域 | 已落地（R2-7：1.20.5=3839） |
| R1-8 | 1 | NexusKernel 委托 JarJarExtractor | 已落地（R1 集成） |
| R1-9 | 1a | installLegacyShims 接线 | 已落地（R1 集成，NexusKernel:802） |
| R1-9 | 1b | legacyEntryCandidates 接线 | 已落地（R1 集成，EntrypointInvoker） |
| R1-9 | 1c | sandboxedOutcome 收拢 ISOLATED_PROBED→SANDBOXED | 待落地（树内未消费；主代理决策） |
| R1-9 | 1d | exitGuardSelfCheck 挂 V-SelfTest | 待落地（自测面） |
| R1-9 | 2 | ExitGuard halt 修复归档 | 已裁决（R1-9 名下已修） |
| R1-9 | 3 | DropInDetector this_class 判据 | 已落地（R2-8） |
| R1-9 | 4 | "STUB" 字面改写 | 已落地（R1-9：GENERIC） |
| R1-9 | 5 | Rift/Meddle KNOWN_INTERFACES 精确名单 | 已落地（R3-9：KNOWN_INTERFACES 1→44，GitHub 一手源码确证；rift.listener.* 任务规格名未闭环不补，如实记档） |
| R1-10 | 1 | 会话内败方跳过织入（MixinSupport 消费查询 API） | 部分（R3-10：注册前 isRegistrationBlocked 门禁 + MIXIN-SKIP 日志就位；第三方 mixin 配置注册统一走 MixinSupport.addConfig 仍待 SA 侧接线——R3-10 REQUESTS #1） |
| R1-10 | 2 | decidedBy="reconcile-auto" 标签 | 已落地（R3-2：disableMixin 三参重载；R3-10：结构化 Arbitration.decidedBy builtin/priority/order/user） |
| R1-10 | 3 | strict 模式 boot 横幅 | 主代理决策（可选） |
| R1-10 | 4 | 全树预存编译错误 | 已消（归属代理已修复，R2-10 复验） |
| R1-11 | 1 | ModScanner 回灌 | 已落地（R2-9；[ods]] 前提系显示伪影，已勘误） |
| R1-11 | 2 | FishModLoader verified 语料 | 已落地（R3-11：fml.mod.json 根描述符 VERIFIED，加载器本体 jar 语义同步修正） |
| R1-11 | 3 | Cursed/Legacy Fabric 细分统一入口 | 已落地（R3-11：legacy-api-base/beta 两段尾/cursed-* 键 → CURSED/LEGACY VERIFIED） |
| R1-11 | 4 | ModLoader/Sponge Ecosystem 常量 | 待落地（后续轮） |
| R1-12 | 1 | NexusClassLoader/NexusKernel/V8SelfTest 切 nexus.load | 已落地（R1 集成 + R2-12 + R2 集成 NexusKernel:84） |
| R1-12 | 2 | DOCUMENTATION F11 行指 nexus.load | 已落地（R2-16） |
| R1-12 | 3 | 混沌重跑观察 F11 证据行 | 主代理决策（双端在跑） |
| R1-13 | 1 | GL 垫片入 mod 舱 | 已落地（R2-2；dist jar 打包实证） |
| R1-13 | 2 | Display 垫片委托 DisplayBridge | 已落地（R2-2） |
| R1-13 | 3 | acceptance 加 grep F12-GL-MATRIX | 已落地（R3-1：真实运行自检 + 证据行断言，java/类缺失判 FAILED 不 SKIP） |
| R1-13 | 4 | 显示列表/glFog/glLight 扩面 + GLU 重建 | 部分（列表族/雾/光照已落地 R2-2；GL12/GL14/GL15 垫片与 GLU 纯 Java 重建待后续） |
| R1-14 | 1 | py7zr 沙箱重置重装 | 主代理决策（环境项） |
| R1-14 | 2 | 真测调度验证入口 | 已落地（R2-13 --verify-cmd 真跑） |
| R1-14 | 3 | 嵌套结构宿主版本注意 | 事实归档（R2-13 实测 beta drop-in 判定） |
| R1-14 | 4 | 磁盘 --clean 建议 | 事实归档 |
| R1-15 | 1 | STUB 字面 | 已落地（R1-9） |
| R1-15 | 2 | nsme install() 空方法体 | 已落地（R1 集成） |
| R1-15 | 3 | UnsafeValues UOE | 已落地（R1 集成 NbtCodecUnavailableException） |
| R1-15 | 4 | 终态指标回填 | 已落地（R1/R2 集成两批） |
| R1-15 | 5 | HostWeaver javadoc 残留 | 已落地（R3-2，同 R1-1 #2） |
| R1-15 | 6 | WARN 4 条复核 | 已落地（R2-15 W?-OK 标记归档） |
| R1-15 | 7 | 集成后复跑门禁 | 已落地（R2 集成 7/7） |
| R1-16 | 1 | 集成时重跑 verify_docs | 已落地（R1/R2 集成两批） |
| R1-16 | 2 | 分片/工具路径前缀补全 | 已落地（R2-16） |

### Round 2

| 源 | # | 条目摘要 | 状态 |
|---|---|---|---|
| R2-1 | 1 | data/mappings 缺 1.18.2/1.21.1/24w06a client 映射 | 待落地（主代理数据面；脚本模式已留档） |
| R2-1 | 2 | TitleScreenHook mojmap-fallback 失败留痕 | 待落地（SA-1.2 领地） |
| R2-1 | 3 | mixin DEBUG class-version 提示 | 事实归档（留观） |
| R2-1 | 4 | soleMethodByName owner 缺省误映射风险 | 事实归档（保守语义未改，案例驱动再收紧） |
| R2-1 | 5 | R1a1ObfTest 44→203 断言同步 | 事实归档（非仓库验收面） |
| R2-2 | 1 | GL 垫片入 mod 舱垫片集（内核装配） | 已落地（R2 集成打包：dist jar 内 org/lwjgl/opengl/GL11/GL13/GL20.class 与 Display/Keyboard/Mouse 同构） |
| R2-2 | 2 | F12 断言加 R2-2-SHIM-CHECK 或复用 F12-GL-MATRIX | 已落地（R3-1 acceptance 断言 + R3-3 列表族复核，沿用 F12-GL-MATRIX 证据行） |
| R2-2 | 3 | GL12/GL14/GL15 垫片 + GLU 纯 Java 重建 | 待落地（后续轮同构追加） |
| R2-2 | 4 | GLListBridge 列表族接线（对 R2-14） | 已落地（R2-2 同轮：GL11 垫片列表族 6 + glCallLists/glListBase） |
| R2-3 | 1 | session() 反射定位硬化（可选） | 主代理决策（可选加固） |
| R2-3 | 2 | fml.util/neoforged.fml.util 变体同链（可选） | 待落地（StubGenerator 再生成时处理） |
| R2-5 | 1 | remapper 侧消费 stubSignatureSpec | 待落地（SA-1.1/后续；桩侧六键容面已备） |
| R2-5 | 2 | 重打包后真机验证 jei | 主代理决策（双端在跑） |
| R2-5 | 3 | StubGenerator 模板保留 Object 容忍重载 | 待落地（重生成防护） |
| R2-6 | 1 | runProbes 反射重试消费点 + TranslationEngine intermediary 回退 | 已落地（R3-6：消费点接线 + 反射重试改判；Fabric intermediary 回退链同步落地） |
| R2-6 | 2 | 非 staged 宿主版 tiny 补拉 | 主代理决策（数据面） |
| R2-6 | 3 | R1-5 解析缺陷事实归档 | 已归档（本轮 INDEX 记录） |
| R2-7 | 1 | BukkitKernel.SimpleServicesManager override/替换 | 待落地（R3-7 未触，转后续轮） |
| R2-7 | 2 | disablePlugin 补 HandlerList.unregisterAll + getHandlerList 兜底 | 待落地（R3-7 未触，转后续轮） |
| R2-7 | 3 | NBT codec 桩解除专用异常 | 待落地（后续） |
| R2-7 | 4 | PDC 双路径说明 | 事实归档 |
| R2-7 | 5 | holderContainer 性能评估 | 事实归档（无需求不动） |
| R2-7 | 6 | 数据版本表 | 已落地（R2-7 本轮） |
| R2-8 | 1 | 策略中枢化（可选） | 主代理决策（非必需——原始 zip 已直判 true） |
| R2-8 | 2 | fetch BTW 转换扩 MINECRAFT-JAR/ | 主代理决策（信息同步，非必需） |
| R2-9 | 1 | R1-11 进度文件勘误 | 已落地（本 INDEX 勘误登记） |
| R2-9 | 2 | EcosystemDetector dependencies 双收去重 | 已落地（R3-11：readForgeToml 容忍路径轮询跳过已直收项） |
| R2-9 | 3 | 显示层 `[` 吞字伪影通告 | 已落地（本 INDEX/文档侧已注明；字节级复核用 od -c） |
| R2-9 | 4 | EcosystemDetector.class 打包确认 | 已落地（R2 集成 dist jar 实证） |
| R2-10 | 1 | MixinSupport/NexusMixinService 消费查询 API（会话内跳过织入） | 部分（R3-10：addConfig 注册前门禁就位；第三方配置注册统一走 addConfig 待 SA 侧——见 R1-10 #1） |
| R2-10 | 2 | decidedBy="reconcile-auto" 标签 | 已落地（R3-2 三参重载 + R3-10 结构化标签） |
| R2-10 | 3a | ConflictResolver 按指纹删除 API | 已落地（R3-2：removeDecision(String)/pruneDecisions(Predicate)） |
| R2-10 | 3b | staleTargetDecisions 真删除接线 | 已落地（R3-10：Guard.pruneStaleDisables 经 Handler 门面物理删除 + MIXIN-DECISION-REMOVED 行） |
| R2-10 | 3c | resolve() 纯 JVM NPE 守卫 | 已落地（R3-2：三元守卫 + [unpersisted] 真实回退语义，27 断言） |
| R2-10 | 4 | strict 异常 boot 横幅（可选） | 主代理决策（可选） |
| R2-10 | 5 | PersistentDataType 编译中间态 | 已消（R2 集成构建 OK） |
| R2-11 | 1 | master/judge 接共享契约 | 已落地（R3-1：master_v8 + dual_end_judge 全量接 gate_literals 契约，26→35 项） |
| R2-11 | 2 | results/ 并行重写说明 | 事实归档（无需干预） |
| R2-11 | 3 | 契约维护纪律 | 已归档（纪律条款） |
| R2-12 | 1 | NexusKernel boot F11-TRANSPILER 切 nexus.load | 已落地（R2 集成：NexusKernel:84） |
| R2-12 | 2 | extractedCount 语义同步 | 已归档（事实契约） |
| R2-13 | 1 | gate_literals.txt 契约对齐 | 已落地（R3-4：load_gate_literals 改 source gate_literals.sh + NEGATIVE_MARKERS） |
| R2-13 | 2 | -j>1 并行真跑 | 已落地（R3-4：-j N 分块并发，真跑 -j2/-j3/-j4 实证） |
| R2-13 | 3 | 缺省 template 最小探测说明 | 已归档（DOCUMENTATION.md §5.3 本轮已补架构段） |
| R2-13 | 4 | 全量真跑磁盘建议 | 事实归档 |
| R2-14 | 1 | acceptance_v8.sh F12-GL-MATRIX 断言 | 已落地（R3-1） |
| R2-14 | 2 | GL11 垫片列表族接 GLListBridge（对 SA-2.2） | 已落地（R2-2） |
| R2-15 | 1 | 两文档 5 处指标回填 | 已落地（R2 集成 29213 批回填，门禁 7/7） |
| R2-15 | 2 | W?-OK 标记失效升级信号 | 已归档（纪律条款） |
| R2-15 | 3 | 已知边界形态升级 FAIL | 主代理决策（条件性） |
| R2-16 | 1 | 集成阶段终态指标重算回填 | 已落地（R3 集成 29567/1442/25308/2817/7728 批）；Round 4 漂移见备注——**集成时重算** |
| R2-16 | 2 | INDEX 复扫补录 | 已落地（R3-16 首维护 + R4-16 本轮：R3 全 16 行翻 DONE + SA-3.10 补录 + R4 快照） |
| R2-16 | 3 | 遗留 REQUESTS 清单 | 已落地（本台账段承接） |
| R2-16 | 4 | 子代理文件自维护 | 常态纪律 |

### Round 3（已集成，commit 647dd9e8；消账态以 R4-16 本轮复扫为准）

R3 全 16 文件 DONE（15+1/16，SA-3.7 主代理接管）。上表「待落地（R3-x 承接
在途）」条目已逐项复扫消账（R1-1 #2、R1-9 #5、R1-10 #2、R1-11 #2/#3、
R1-13 #3、R1-15 #5、R2-6 #1、R2-9 #2、R2-10 #2/#3a/#3b/#3c、R2-11 #1、
R2-13 #1/#2、R2-14 #1 全部→已落地；R1-10 #1 / R2-10 #1→部分）。**Round 3
仍开放项（转后续轮/主代理）**：第三方 mixin 配置注册统一走
MixinSupport.addConfig（R3-10 REQUESTS #1）；mcp_config 1.18.2 等数据源补拉
（R3-5 REQUESTS #1，create-1.18.2 8059 条 SRG 引用裸奔）；NsmeBridgeSrgMember
record-accessor L4 解析 + fabricLike 挂链（R3-5 REQUESTS #2/#3）；GL GAP
清单 #1-#15（R3-3，模板面/glRect 族优先）；BukkitKernel 收敛面（R1-7 #1/#2、
R2-7 #1/#2，R3-7 未触）；Ecosystem ModLoader/Sponge 常量（R1-11 #4）；
remapper 侧 stubSignatureSpec 消费（R1-5 #3 / R2-5 #1）；sandboxedOutcome
收拢（R1-9 #1c）。R3 代理自身 REQUESTS 细节见各 progress 文件。

## 备注

1. **文档指标（Round 3 集成值锚点）**：29567 / 1442 / 25308 / 2817 / 7728
   （methods.total/stateful/recorded/handwritten/files.scanned）于 Round 3 集成
   （commit 647dd9e8）回填，门禁 7/7、构建 OK。R4-16 于 12:45 UTC 复跑
   `tools/verify_docs.py`：**checked=180 references, missing=0**（指标 13 项
   复算全部一致，文件引用面 180/180 PASS——含本轮 CHANGELOG/DOCUMENTATION/
   INDEX 新增路径引用）。**Round 4 在途漂移注记**：R4 子代理并行落码后成员
   计数将漂移（R4-15 巡检在录），verify_docs 会如实报 missing——**成员计数
   集成时重算回填，不在轮中预改**。
2. Round 1 集成（commit 83d3bf18）：门禁 7/7、构建 OK、安装器 12/12，集成期修正
   KernelConflicts（NsmeBridgeForgeNetwork 反射化）与门禁 2 UOE（→
   NbtCodecUnavailableException）；Round 2 集成（commit 0b701b2b）：门禁 7/7、
   构建 OK；**Round 3 集成（commit 647dd9e8，15+1/16）**：门禁 7/7、构建 OK、
   双端强化测试全绿（五宿主 HOST_OK / GUI_SHOT=OK 54079B /
   [NEXUS-GUI-PROOF]+Mixin applied to PASS / NEGATIVE-GATE: OK / BASE-VERSION
   5/5 PASS，产物 `results/dual_end/summary.json`；验收标准见 DOCUMENTATION.md
   §5.4）——四轮明细见 `CHANGELOG.md` v9.6 条目。混沌主线 16×64 已于 R3 集成后
   重启（12:35 UTC，/tmp/chaos_master.log，引擎 647dd9e8）——当前轮 v8 阻塞式
   验收门 [0.6/8] 段状态以 R4-15 盯梢记录为准。
3. SA-2.4 的 progress 文件始终未建档（唯一缺档代理）：其交付以树内 `R2-4` 注释
   （NexusKernel nsmeFamilyCounts/annotateNsmeSubfamily）与集成 commit 消息
   实证入账；REQUESTS 经主代理派发转达（MissingSymbol.toString 分隔符 → R3-2）。
4. 本索引不覆盖 `progress/` 内历史文件（`MAIN.md`、`T2-*`、`T3-*`——v9.1
   重建波次与 v9.5 两轮子代理的档案，自成体系）与 `assets_inventory.json`。
