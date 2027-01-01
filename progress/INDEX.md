# progress/INDEX — 子代理进度文件总索引

> 更新时间：**2027-01-01（SA-9.16 / Task R9-16 滚动维护；R2-16 建档、
> R3-16/R4-16/R5-16/R6-16/R7-15/R8-16 前维护）**。
> Round 1 集成 commit 83d3bf18、Round 2 集成 commit 0b701b2b（门禁 7/7、构建 OK）。
> **Round 3 集成 commit 647dd9e8**（15+1/16——SA-3.7 超时由主代理接管收尾；门禁
> 7/7、构建 OK、双端强化测试全绿：五宿主 HOST_OK / GUI_SHOT=OK 54079B /
> [NEXUS-GUI-PROOF]+Mixin applied to PASS / NEGATIVE-GATE: OK / BASE-VERSION 5/5）。
> **Round 4 集成 commit fae2b9aa**（14+2/16——SA-4.1/4.10 超时由主代理接管收尾，
> partial-integrated；门禁 7/7、verify_docs checked=180 missing=0、指标
> 29962/1508/25341/3113/7770）。混沌两度 FATAL 根因链完整：首度 12:35 =
> acceptance_v8.sh JDK 硬编码（R4 集成修复）；二度 13:08 = bundler 宿主
> DedicatedServer 捕获失效（内层 jar 资源不可见 → presence/server-obf 分片恒
> skip）→ **R5 集成已根治**（SA-5.1 内层 jar 查找 + bootstrap hooks 通道 +
> setVerifierLoader 门控 + presence 语义门，acceptance 12/12 实测，见 DOCUMENTATION.md
> §2 bundler 小节）。
> **Round 5 集成 commit 3204734d + a59cd6b6**（15+1/16——SA-5.5 遗留改动 41 处
> 编译错误整体回滚、转 Round 6 重做；门禁 7/7、指标 30062/1508/25341/3213/7771；
> 后者为沙箱事故后 scripts/tools 重建提交——git 操作误在父仓库执行连删两目录，
> 教训：git 必须在目标仓库 cwd 执行）。混沌主线 13:58 重启已过 acceptance 门
> （R01 host=1.21.1 探测中）。
> **Round 6 集成 commit e6901639**（15+1/16——SA-6.12 继承链重做超时由主代理
> 接管，本轮 0 编译错误；门禁 7/7、acceptance 12/12 复验、指标
> 30221/1584/25393/3244/7777）。【关键回归根修】bootstrap 白名单 v2（R6-13
> 归因）：混沌 R01/R02 双轮同栈 73 槽 HARNESS-WIPEOUT 全灭（v1 白名单含
> ModArtifact → Ecosystem 解析不可达 → NCDFE → kernel 扫描链未执行，而
> F3-GUI/F8/RCON 全绿并存 = 验收面盲区）→ 集成剔除 ModArtifact 后混沌主线
> 复活（R01/R02 F8/L29/X36；Round 7 派发表 `results/round7_dispatch_plan.md`）。
> **Round 7 集成 commit cbb80828**（15+1/16——SA-7.11 P0 permissions
> 超时零产出，主代理裁定转 Round 8 重派；门禁 7/7+[8][9][10]、指标
> 30288/1584/25435/3269/7778）。关键成果：**TitleScreen bootstrap
> trampoline**（R7-13 CRITICAL 落地，白名单闭包零扩大）+ **SRG 跨版桥生产
> 接线**（R6-6/R7-16 CRITICAL，TinyRemapperIntegration:394）+ **观测面
> 五件套**（nexus-boot-failed.txt / NEXUS-PROBE-BEAT / /nexus diag / verify_round
> ABSENT 分级 / HARNESS-WIPEOUT 识别+主控早停）+ 验收第 13 门 kernel-scan
> + 白名单门禁 [10] + ClientHarness jarjar 装配；**混沌三家族消失验证 PASS**
> （R01-R03 FAILED 逐槽零命中；R01/R02/R03/R05 F8/L29-36/X29-36/T73，
> R04 1.18.2 spawn 卡死 ABORTED 转 R8-11）。
> **Round 8 集成 commit 71069b1a**（**16/16 满编全绿零超时——v9.6 首个
> 无接管/无回滚完整轮**；门禁 7/7+[8][9][10]、指标 30397/1584/25459/3354/
> 7782，verify_docs checked=215 missing=0）。主攻恒定核心 29 槽八簇全部落地：
> A 簇 Fabric mixin-only 装载复活 + carpet 桥去重（BridgeMemberDedup）+
> LuckPerms adventure 六件注入 + P0#11 + HostFieldBridge 私有字段桥 +
> bundled @Mod 下钻 + ModelBuilder 归位 + lambda areturn checkcast 桥 +
> BlockCapability 反转修复 + neoforge LootModifier 桩 + Morph 合成类
> PRELOAD + JavaPlugin.getClassLoader + jei RL 私有构造器工厂桥 +
> HostBridge hostLoader 遮蔽根修 + worldedit 快照映射 + 1.16.5 RCON legacy +
> OOM 看门狗（R04 定案 HOST_OOM_KILL）+ [4/7] RL 点名字面修为
> RL_OWNER.replace（R8-16 REQUESTS #1 集成兑现）。
> **混沌十六轮终局（v9.6 台账，R8-15）**：等效 FUNCTIONAL 643/1095（58.7%）
> vs v95 610/1168（52.2%）= +6.5pp、FAILED -106（-19%）、三家族 16 轮零命中
> 终局定案；R15 GUI 6 失败 = dist 重建竞态非代码回归。
> **Round 9 进行中（R9-16 本轮快照）**：混沌第二轮 15:59:59Z 起跑（引擎
> 71069b1a），首轮 R01 实测 F12/L45/X16/T73（vs 一轮 R01 F8/L35/X30——
> A 簇 fabric 全绿 + LuckPerms×3 + carpet-1.16.5 + slimefun 翻绿）；16 子代理
> 复验/收尾面派发表 `results/round9_dispatch_plan.md`（SA-8.15 产出）。
> Round 7/8/9 各进度文件由子代理**自建**，本索引"跑到哪索引到哪"——快照后新建或
> 状态翻转的文件以集成阶段复扫为准。状态列：DONE=子代理自报完成；
> IN_PROGRESS=进行中。「REQUESTS 消账」判定依据 = 集成 commit `71069b1a`
> 后树内实测（接线点 / 日志面 / 制品打包逐项 grep 复核，非自报；R5 及以前
> 消账态以 R6-16 于 commit `3204734d`+`a59cd6b6` 后、R6 以 R7-15 于
> commit `e6901639` 后、R7/R8 以 R9-16 于 commit `71069b1a` 后的复扫为准）。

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

### Round 4（完成态，集成 commit fae2b9aa，14+2/16；R4-16 快照 7 行 → 本轮全量翻终态）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 关键 REQUESTS 消账 |
|---|---|---|---|---|---|
| R4 | SA-4.1 | `round_4_agent_1.md` | 服务端探测 total=0 根因修复 | DONE（partial-integrated，主代理接管） | locateInstanceRoot（HMCL cwd=versions/<id> 向上≤4 级找 mods/plugins 实例根）落地；未竟项 bundler 宿主 DedicatedServer 捕获失效移交 SA-5.1（混沌二度 FATAL 同源） |
| R4 | SA-4.2 | `round_4_agent_2.md` | BOTH_FAIL 家族攻坚 | DONE | 消账：ichunutil×12/SOUND_EVENTS×4/newEventChannel×4 共 16 BOTH_FAIL 槽树内修复；REQUESTS 桩三项（ForgeConfigSpec configure/Lazy.of/FMLPostInitializationEvent 桩）消费接线转 SA-5.3，dist 复跑转主代理 |
| R4 | SA-4.3 | `round_4_agent_3.md` | SRG 缺口数据源落地（R3-5 REQUESTS 前三项） | DONE | 消账：R3-5 #1/#2/#3——mcp_config 1.18.2 落地（8059 条 SRG 引用消裸奔）+ ForgeSrgRemapper L4 record-accessor 桥 + fabricLike SRG 冷桥 + `scripts/fetch_srg_1182.sh` |
| R4 | SA-4.4 | `round_4_agent_4.md` | Bukkit 39 类缺口补全（R3-8 REQUEST 落地） | DONE | 消账：org/bukkit+org/spigotmc 39/39 新建（46−7 已被 R3-7 波覆盖；spigotmc 4 文件首建）；REQUESTS 三项（嵌套枚举 values() null/继承链反转/raid 族）转 SA-5.5 |
| R4 | SA-4.5 | `round_4_agent_5.md` | 生态桩扩展面（R3-8 剩余 REQUESTS） | DONE | 消账：NeoForge 顶级 EventBusSubscriber/bus() + OnlyIn 识别（Mekanism 9/IE 42 真实语料回归）；data/external 8 jar（REI/CC/EMI/ZenCode sha1 确证）；挂载链入库转 SA-5.6 |
| R4 | SA-4.6 | `round_4_agent_6.md` | modpack runner 盲区修复 + depscan 落地 | DONE | 消账：R3-14 REQUESTS——--depscan 入 runner + zip 服 Mod/plugins 入槽（manifest 98 槽）+「预期 FAILED：缺依赖」类别；REQUESTS 5 条转 SA-5.12 |
| R4 | SA-4.7 | `round_4_agent_7.md` | HOST_MEMBER_MISS 跨版语义成员适配（R3-5 REQUEST #4） | DONE | 消账：R3-5 #4 首批——`src/nexus/translate/nsme/HostMemberAdapter.java` top20（1580/3125=50.6% refs，(a)2/(b)18/(c)0 三分类）；TranslationEngine/NsmeBridgeSrgMember 接线与 (b) 桥清单转 R5（SA-5.3 汇流） |
| R4 | SA-4.8 | `round_4_agent_8.md` | 混沌监控归纳器 | DONE | 消账：`scripts/chaos_monitor.py`（快照/--watch/--dispatch 家族聚类，v95 历史回归）；12:35 首度 FATAL 只读归因（JDK 硬编码）；--dispatch 派发面增强转 SA-5.13 |
| R4 | SA-4.9 | `round_4_agent_9.md` | 第三方 mixin 配置统一走 addConfig（R3-10 REQUESTS 消账） | DONE | 消账：R3-10 REQUESTS 1/2a/2c——EntrypointInvoker registerThirdPartyConfig 唯一流入点 + reconcile-auto 标签 + removeDecision 直调；selfTest 38→48；NexusKernel 零改动 |
| R4 | SA-4.10 | `round_4_agent_10.md` | GLFW 事件回调流（R3-13 REQUESTS 消账） | DONE（partial-integrated，主代理接管） | InputBridge+435 行编译通过（Proxy+invokeDefault+官方 create 包装，LWJGL 3.3.3/3.4 源码确证）；fakehost 事件序自测未跑→SA-5.2 承接（R3-13 #2 验收余项在途） |
| R4 | SA-4.11 | `round_4_agent_11.md` | GL11Bridge 扩面（R3-3 GAP 清单 15 项） | DONE | 消账：R3-3 REQUEST #1/#2 闭环——+111 方法双侧，192→303=303 双向零缺口（集合差 0）；求值器族扩面评估转 SA-5.11 |
| R4 | SA-4.12 | `round_4_agent_12.md` | 遗留 REQUESTS 集中消账（杂项周） | DONE | 消账：R3-6 #2 carpet 槽 32/32 纯 JVM PASS；EcosystemDetector 两新臂（值签名探针）；Babric 常量/tiny 父类链遍历两项主代理决策→SA-5.10 确证落地 |
| R4 | SA-4.13 | `round_4_agent_13.md` | NEXUS-CHANNELS / 网络验证面一致性检查 | DONE | 消账：网络真 bug 根修——boundPort→getLocalPort()（--selftest 修通）+ MAX_FRAME/MAX_STRING 帧上限（敌意 2GB-1 帧头 OOME 根除）+ RCON 响应链；NetConsistencySelfTest 22/0；CMDS 引号/25999 竞争两项转 SA-5.8 |
| R4 | SA-4.14 | `round_4_agent_14.md` | modpack --limit 8 全链真跑与归纳 | DONE | 消账：executed=8 functional=2 failed=6（rc=0×2）、零超时零残留；b174/BH「零执行」根因（beta-server 入口方言）转主代理；下一批 16 槽真跑→SA-5.7 |
| R4 | SA-4.15 | `round_4_agent_15.md` | 门禁巡检（并行在途盯梢） | DONE | 消账：门禁 7/7+[8][9] 全绿、verify_docs missing=0、混沌 FATAL 对门禁零干扰确证；R4 在途漂移记录在档 |
| R4 | SA-4.16 | `round_4_agent_16.md` | 文档 Round 3 收尾 + 双端全绿记录 | DONE | 消账：CHANGELOG/DOCUMENTATION/INDEX R3 完成态 + §5.4 验收标准小节 + verify_docs 复核（180/0）；R4 完成态收尾由 R5-16 本轮承接 |

**Round 4 终态：16/16 文件全部 DONE**（计 14+2/16——SA-4.1/4.10 超时由主代理
接管收尾，partial-integrated；未竟项分别移交 SA-5.1/SA-5.2，以树内实测 +
集成横幅为准）。

### Round 5（终态，集成 commit 3204734d + a59cd6b6，15+1/16；R6-16 终态化）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 关键 REQUESTS 消账 |
|---|---|---|---|---|---|
| R5 | SA-5.1 | `round_5_agent_1.md` | bundler 宿主 DedicatedServer 捕获根修 | DONE | 消账：`NexusMixinService.lookupResourceAnywhere`（classpath jar 直读 + `META-INF/versions` 内层条目）+ `hostResourceVisible` 接入 + 捕获日志——树内 grep 实证；第二堵墙（bundler URLClassLoader 隔离）经 REQUESTS #1 由集成落地 `NexusAgent.appendBootstrapHooks`（JDK-only 最小 hooks jar 上 bootstrap search）；真实 1.21.1 服务端冒烟捕获成功，acceptance 12/12；客户端同型收益（REQUESTS #3）转后续回归 |
| R5 | SA-5.2 | `round_5_agent_2.md` | GLFW 输入事件流验证与收尾 | DONE | 消账：R4-10 移交代码三处疑似缺口确证已完备、零补码；fakehost-A 40/40 + fakehost-B 9/9 + headless 100 轮 7/7（零降级零崩溃）；滚轮/字符面/真机持有者三项 REQUESTS 转后续（非阻塞） |
| R5 | SA-5.3 | `round_5_agent_3.md` | NSME 桥运行期消费接线 | DONE | 消账：`NsmeBridgeConsumption`（learnFromDiagnostic→LEARNED_GAPS→predefineInto 双舱拓扑）+ NexusKernel 两消费点入树；TConstruct Builder.configure / create Lazy.of 伪场景双 PASS；同舱即时重试缝（#1）/落盘学习（#2）REQUESTS 转主代理；桩成员本体转 R6-2/R6-3（R4-2-1/-2 维持未消账） |
| R5 | SA-5.4 | `round_5_agent_4.md` | 数据源台账统一 + version_details 回填 | DONE | 消账：`scripts/assets_ledger.py` 四模式 + `data/assets_ledger.json` 195 条目（sha1 OK=136/MISMATCH=0）+ version_details 8/8 回填（dual_end dry-run WARN=0）+ SRG 数据源全量核验无缺口；24w06a NeoForm 替代坐标（#1）与 assets_ledger 落账衔接（#2）转 R5-6/主代理 |
| R5 | SA-5.5 | `round_5_agent_5.md` | Bukkit 第四波收尾 | DONE (reverted，R6 重做) | 子代理超时中断；遗留改动（OfflinePlayer/CraftHumanEntity 族 + Raid 等）41 处编译错误（AnimalTamer 接口化成员冲突 / Server.getOfflinePlayer null 语义 / __NexusState 跨类型错位三类）整体回滚至 R4-4 完整态 39 类——错误清单归档为 Round 6 重做输入；R4-4 三项 REQUESTS 维持开放 |
| R5 | SA-5.6 | `round_5_agent_6.md` | data/external 库挂载接线 | DONE | 消账：`findPoolDependency` 双池（external index 同生态严格占优 → components 回落，17/17 池查询 + 6/6 鲁棒性）+ `data/external/index.json`（5 modId + zencode）+ 补拉 CraftTweaker×2/cloth-config forge；piston-core Maven Central 429 未闭合（#1）；staging 同步（#3）主代理集成项 |
| R5 | SA-5.7 | `round_5_agent_7.md` | modpack 下一批 16 槽真跑 | DONE | 消账：98 槽标准清单 16 槽全真执行（FUNCTIONAL 3/FAILED 13，零 RECOGNIZED_ISOLATED）；六大静态根因（FabricLauncher 桩/Bukkit 桩双补/FML 事件桩/Stub 层级/宿主类路径）→ R6 攻坚清单；ENOSPC 静默降级（#1）转 runner owner |
| R5 | SA-5.8 | `round_5_agent_8.md` | RCON CMDS 引号修复 + V4SelfTest 端口竞争 | DONE | 消账：CMDS bash 数组化（"nexus diag" 单条下发）+ V4-02 空闲端口探测（25999 竞争根除）；nexus-verify CNFE 真实根因 = verifierLoader 覆写（REQUESTS #1 → R5-14/集成修为仅 isVerifier）；v4/master 同款未引号（#2/#3）转各脚本 owner |
| R5 | SA-5.9 | `round_5_agent_9.md` | acceptance_v8.sh F7/全段断言健壮性复核 | DONE | 消账：全段断言矩阵回放（11 绿 + presence 唯一红耦合 SA-5.1）+ check() 诊断增强 + Done 等待 90×2s + crash-reports 前清 + F10 探针重试——树内 R5-9 标注实证；R5-1 落地后 acceptance 12/12 全绿；RCON 呼应项由 SA-5.8 同轮消账 |
| R5 | SA-5.10 | `round_5_agent_10.md` | R4-12 生态决策项确证落地 | DONE | 消账：BABRIC 常量三形态定论（真实 jar 实拉 35/35）+ loader 本体 version 含 `-babric.` 新探针臂 + inherited-member 层级 BFS 兜底（21/21）——R4-12 两主代理决策项确证落地；依赖树 javac exit 0 无 SA-5.3 冲突 |
| R5 | SA-5.11 | `round_5_agent_11.md` | GL 求值器族按需评估 + Bridge 面收口 | DONE | 消账：求值器配套零语料引用不补（360 容器两次独立取证）；GL11/GL13/GL20/GLListBridge 对照 LWJGL2 官方 javadoc 修 26 方法（452 签名全量 diff）；F12-GL-MATRIX 计数面与 R4-11 逐字节一致 |
| R5 | SA-5.12 | `round_5_agent_12.md` | modpack REQUESTS 消账与闭环 | DONE | 消账：R4-6 全 5 条——runner v9.9 `[预期FAILED:缺依赖]`/`[NO-ENTRYPOINT]` 分口径 + `--depscan-strict` 门禁（exit 3 fail-closed）+ F2 跨文件可达性/连通分量组包建议 + zip 数对账定案（98 槽口径）；dry-run 98/98 exit 0 |
| R5 | SA-5.13 | `round_5_agent_13.md` | 双端 BOTH_FAIL 报表 + Round 6 派发清单 | DONE | 消账：`scripts/chaos_monitor.py` `--dual` 三维矩阵 + `nsme_subfamily`（9/9 单测）；`results/round6_dispatch_plan.md` 十六任务派发表 + DUAL_OK 24→65/68（95.6%）推演；R4-2 "共 16" 勘误 20 槽；R4-2-1/-2 未消账复核在档（→R6-2/R6-3） |
| R5 | SA-5.14 | `round_5_agent_14.md` | HostBridge 状态自检面 + nexus-verify 环境项复核 | DONE | 消账：`HostBridge.captureDiagnostics()` 六层自检 + `/nexus diag` 接线（全量 javac 7770 文件通过）；R4-13 REQUEST ③ 结论修正——CNFE 根因 = runProbes 对非 verifier 构件逐个覆写 verifierLoader（集成修为 `if (isVerifier)`，NexusKernel 树内在案） |
| R5 | SA-5.15 | `round_5_agent_15.md` | 门禁巡检（并行在途盯梢） | DONE | 消账：门禁 7/7+[8][9] 全绿、AST/coverage 在途快照（files 7770→7771、total 29962→29991 漂移在录）；SA-5.1 catch(Throwable) 边界只读复核（2 处异常吞噬风险）转写其 REQUESTS |
| R5 | SA-5.16 | `round_5_agent_16.md` | 文档 Round 4 完成态收尾 | DONE | 消账：CHANGELOG/DOCUMENTATION/INDEX R4 完成态 + R5 快照 + bundler 小节（在建版）+ verify_docs 复核；REQ#1 指标重算由 R5 集成落地（30062 批）；REQ#2 acceptance/混沌复跑由集成+R6-14 承接；REQ#3 INDEX 复扫由 R6-16 本轮落地 |

**Round 5 终态：16/16 文件全部 DONE**（计 15+1/16——SA-5.5 改动 reverted、
Round 6 重做；bundler 捕获链/NSME 桥消费/GLFW 事件流/资产台账/R6 派发计划
均已集成横幅实证）。

### Round 6（终态，集成 commit e6901639，15+1/16；R7-15 终态化）

| 轮次 | 代理 | 文件 | 标题（对应 dispatch 任务号） | 状态 | 关键 REQUESTS 消账 |
|---|---|---|---|---|---|
| R6 | SA-6.1 | `round_6_agent_1.md` | TConfigure 桩成员（dispatch R6-2） | DONE | 消账：`ForgeConfigSpec$Builder.configure` 委托 NsmeBridgeConfigSpec.configureBridge（desc 逐字=stubSignatureSpec()[2]，commons-lang3 Pair 形态勘验定案）——R4-2-1 消账；单 JVM 自测 A-D 全 PASS；dist 重建收割转 R6-1 主代理 |
| R6 | SA-6.2 | `round_6_agent_2.md` | Lazy.of 桩成员（dispatch R6-3） | DONE | 消账：`Lazy.of` 桩（记忆化——真类优先休眠/影子委托平价留档）——R4-2-2 消账；REQ#2（StubGenerator 再生成须保留 of 静态工厂与无参 `<init>`）转 owner |
| R6 | SA-6.3 | `round_6_agent_3.md` | NSME 桥消费链端到端验收（dispatch R6-4） | DONE | 消账：伪场景 JVM 32/32 断言全绿 + 4 链路 bug 修复（名下 NsmeBridgeConsumption.java）；srg-member 消费点/ClientHarness predefineInto/bukkit 预存破缺（后者由 SA-6.12 同轮消）转 REQUESTS |
| R6 | SA-6.4 | `round_6_agent_4.md` | create client jarjar 链根因（dispatch R6-5） | DONE | 消账：根因定案 = ClientHarness 独立构造舱从未调用 jarjar 提取链（客户端 bay 恒缺 `META-INF/jarjar/` 嵌套库 → AbstractRegistrate 不可解析）；T2/T3 单 JVM 闭环证 6 行 patch——入 REQUESTS 转主代理（SA-7.9/R7-9 落地中） |
| R6 | SA-6.5 | `round_6_agent_5.md` | mcp_config 1.20.4 补拉（dispatch R6-6） | DONE | 消账：`scripts/fetch_srg_1204.sh` + `data/mappings/mcp_config_1.20.4.zip`（f_256750_ 解锁静态断言）+ 台账 MCP_CONFIG_COORDS/SRG_MOD_VERSIONS 扩面；srgEra 门消费面提示（modVersion=1.20.4）转 R6-6/R6-7 |
| R6 | SA-6.6 | `round_6_agent_6.md` | 24w06a 跨版 SRG 两段链（dispatch R6-7） | DONE | 消账：ForgeSrgRemapper crossVersionBridge/resolveSrgCrossVersion 两段链（owner/desc 双候选，锚定 1.20.1 mojmap 名跨版稳定）+ A1/B* 复跑验证；srgEra 快照码放行/锚定版滚动留档 |
| R6 | SA-6.7 | `round_6_agent_7.md` | Mekanism client 继承链 VE（dispatch R6-8） | DONE | 消账：ReloadListener→PreparableReloadListener 继承链五宿主 javap 定形 8 文件（桩修复全量编译 0 错 + VE 复现断言全过）；修复自包含，无阻塞请求 |
| R6 | SA-6.8 | `round_6_agent_8.md` | Mekanism SRG 链复跑取证（dispatch R6-9） | DONE | 消账：复跑阻断根因 = dual_end runner staging 缺 `.nexus-meta` sidecar 拷贝（REQ#1 修复即端到端生效）+ tsrg 按 sidecar modVersion 选型口径修正 + C2 miss 日志形态建议 |
| R6 | SA-6.9 | `round_6_agent_9.md` | FullCanteenItemPredicate 跨命名空间桥（dispatch R6-10） | DONE | 消账：ItemPredicate.register 双面桩（stub/真类两形态 + CastShim 降级装载面）；REQ#3 dist 重建后 nexus-api.jar 含 register 成员——由 R6-1 主代理收割落地 |
| R6 | SA-6.10 | `round_6_agent_10.md` | waystones 依赖 stage（dispatch R6-11） | DONE | 消账：dual_end_test_runner.sh [0b]/[1]/[2] 段——mods.toml 依赖解析 + balm 同批装入（fetch_round_v8.py 零改动）；真实双端复跑转主代理收割 |
| R6 | SA-6.11 | `round_6_agent_11.md` | FMLPostInitializationEvent 桩（dispatch R6-12） | DONE | 消账：两事件桩（class + 显式 public 无参构造器 + BehaviorProbe.record 留痕，SCAN_OK）——R4-2-3 / SRParasites ×4 SERVER_ONLY 消账；heavy_pool 事件族（FMLServerStoppingEvent/IMCEvent 等）转后续 |
| R6 | SA-6.12 | `round_6_agent_12.md` | Bukkit 继承链重做（dispatch R6-13，R4-4 收尾） | DONE (partial，主代理接管) | 消账：AnimalTamer 最小接口化 / OfflinePlayer 接口化 + null 查找语义 / __NexusState 本类舱 / Raid 族——超时中断由主代理接管收尾，遗留代码全量编译 **0 error**（优于 SA-5.5 半成品 41 错） |
| R6 | SA-6.13 | `round_6_agent_13.md` | 混沌主线首轮盯梢（dispatch R6-14 后续） | DONE | 消账：R01/R02 双轮同栈 73 槽全灭定案（NCDFE nexus/core/Ecosystem 根因链闭环）+ `results/round7_dispatch_plan.md` 十六任务派发表；白名单 v2 根修由 R6 集成落地（剔除 ModArtifact——采纳"根治面"而非"加 Ecosystem"行修） |
| R6 | SA-6.14 | `round_6_agent_14.md` | BUKKIT_API 亚族 12 例证据预研 | DONE | 消账：`results/bukkit_gap_report.md`（LuckPerms 30 项缺口 → Round 7 P0 permissions / P1 login / P2 杂项三任务切分）；派发须与 SA-6.12 继承链定形对齐排序（REQ 转主代理） |
| R6 | SA-6.15 | `round_6_agent_15.md` | 门禁巡检（并行在途盯梢） | DONE | 消账：门禁 7/7 + [8][9] 全绿 exit 0、verify_docs missing=0（7771/30062 时点）、org/bukkit 批量改面六类零发现、tsrg 注释 XXX 伪影排除；在途漂移与归属记录在档 |
| R6 | SA-6.16 | `round_6_agent_16.md` | 文档 Round 5 完成态收尾 | DONE | 消账：CHANGELOG/DOCUMENTATION/INDEX R5 完成态 + R6 快照 + 台账更新 + verify_docs 复核（checked=194/missing=6 在途态——R6 集成回填后归零） |

**Round 6 终态：16/16 文件全部 DONE**（计 15+1/16——SA-6.12 超时由主代理接管收尾、
本轮 0 编译错误；R6-1 dist 重建+复跑收割为主代理独占首动作，已落地——混沌主线
复活 R01/R02 F8/L29/X36，SUMMARY 行 total=71 loaded=40/34 实测在
`logs/round_01_run.out`/`round_02_run.out`）。

### Round 7（终态，集成 commit cbb80828，15+1/16；R8-16 终态化；派发表 = `results/round7_dispatch_plan.md`（SA-6.13 产出）+ 主代理 round7_plan）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 关键 REQUESTS 消账 |
|---|---|---|---|---|---|
| R7 | SA-7.1 | `round_7_agent_1.md` | bootstrap 白名单闭包门禁（round7_plan R7-1） | DONE | 消账：`tools/bootstrap_whitelist_check.py` 入树 + code_review.sh 附加门禁 [10]（白名单类常量池闭包 ⊆ 白名单∪JDK 四态判定，WARN 3 条人工核不阻断）——R6-13 防再犯固化 |
| R7 | SA-7.2 | `round_7_agent_2.md` | acceptance 第 13 门 kernel-scan（round7_plan R7-3） | DONE（静态交付，复跑转主代理） | 消账：[5c] 第 13 门落地（fixture-dropin 预置 + NEXUS-MOD≥1 + nexus-report.json 可解析 + premain 栈定位诊断）——R6-13 验收盲区补齐；bash -n + 离线重放 PASS/FAIL 双路；全验收复跑因混沌 25565 占用转主代理（REQ#1） |
| R7 | SA-7.3 | `round_7_agent_3.md` | 主控 harness 自毁早停（round7_plan R7-4） | DONE | 消账：master_test_runner_v8.sh [5/8] 早停（premain failed 栈 OR NEXUS-MOD=0 且 >300s → HARNESS-WIPEOUT + break）+ 连续 2 轮自毁整体 abort |
| R7 | SA-7.4 | `round_7_agent_4.md` | premain 失败可见化 + nexus-probes 心跳（round7_plan R7-6/R7-7） | DONE | 消账：NexusAgent premain 兜底 `nexus-boot-failed.txt` + NexusKernel probeThread 15s `NEXUS-PROBE-BEAT` + finally 终态行（观测面五件套①②） |
| R7 | SA-7.5 | `round_7_agent_5.md` | /nexus diag 回显 boot-failed + 六层捕获诊断 | DONE | 消账：[BOOT]/[CAPTURE] 聚合（HostBridge 六层捕获 + nexus-boot-failed.txt 回显，观测面五件套③） |
| R7 | SA-7.6 | `round_7_agent_6.md` | verify_round ABSENT×N 分级记账（round7_plan R7-8） | DONE | 消账：absent≥50% → HARNESS-WIPEOUT 独立计数（不逐槽计 FAILED）+ aggregate_v8 回溯去污染 + chaos_monitor 零改动兼容（6 轮重放矩阵，观测面五件套④）；boot-failed 归档 REQ 转主代理 |
| R7 | SA-7.7 | `round_7_agent_7.md` | chaos_monitor HARNESS-WIPEOUT 识别（round7_plan R7-13） | DONE | 消账：快照单轮级自灭判定（probes=0 且 absent≥50% 且 NEXUS-MOD=0）+ 家族聚类去污染（观测面五件套⑤） |
| R7 | SA-7.8 | `round_7_agent_8.md` | 混沌盯梢 + v95 同比回填（round7_plan R7-11） | DONE | 消账：R01/R02/R03/R05 完成态台账 F8/L29-36/X29-36/T73 + v95 同比（装载成功面 F+L 39→43）+ **三家族消失验证 PASS**（R01-R03 FAILED 逐槽 grep createLogger/SOUND_EVENTS/newEventChannel 零命中）+ `results/round8_dispatch_plan.md` 产出 |
| R7 | SA-7.9 | `round_7_agent_9.md` | ClientHarness jarjar 装配修复（R6-4 REQUEST #1 落地） | DONE | 消账：6 行 patch（JarJarExtractor.collectJarJar→extras + nexus.home 提取根）——create client AbstractRegistrate NCDFE/CNFE 清零、CreateRegistrate 装载执行（T2 复现→T3 修复）；REQ#2 extras 装配两处分叉转 NexusKernel owner |
| R7 | SA-7.10 | `round_7_agent_10.md` | dual_end runner .nexus-meta sidecar 拷贝修复（R6-8 REQUEST#1 落地） | DONE | 消账：staging/dry-run 段 sidecar 拷贝（R6-8 REQ#1 端到端生效）+ master_v8 零改动排查结论归档 |
| R7 | SA-7.11 | `round_7_agent_11.md` | LuckPerms P0 permissions 运行时族 | DONE (no-output，R8 重派) | 主代理集成裁定：超时零产出（git 状态 permissions 域无改动）→ Round 8 重新派发（SA-8.3 在途） |
| R7 | SA-7.12 | `round_7_agent_12.md` | LuckPerms P1 login 事件族 + P2 server/Folia 杂项 | DONE (partial, integrated) | 消账：bukkit_gap_report #12-30（login 事件族 5 项 + server/Folia 杂项 14 项）入树全量编译 0 error；消账核验与 LuckPerms 回归留 Round 8 |
| R7 | SA-7.13 | `round_7_agent_13.md` | bootstrap 白名单方案对比归档 + v2 完备性勘验（round7_plan R7-9 治理面） | DONE | 消账：v1/v2 对比 + javap 闭包勘验矩阵全 PASS（DOCUMENTATION §2 归档段）；REQ#1 TitleScreenHook 注入面缺口（CRITICAL）trampoline 修法定案——**R7 集成落地**（NexusHooks.onTitleScreenInit）；REQ#2 hooks 开区间断言转 SA-7.1 面 |
| R7 | SA-7.14 | `round_7_agent_14.md` | code_review 门禁巡检 | DONE | 消账：7 门禁 + [8][9] + SA-7.1 新 [10] 兼容巡检；R7-15 验收面语义边界代落 code_review.sh 头注释 |
| R7 | SA-7.15 | `round_7_agent_15.md` | 文档 Round 6 完成态收尾 + 验收面语义标注 | DONE | 消账：CHANGELOG/DOCUMENTATION/INDEX R6 终态 + R7 快照 + §5.4 语义边界 + §2 白名单 v2 段 + 指标 R6 锚点 |
| R7 | SA-7.16 | `round_7_agent_16.md` | ForgeSrgRemapper 三段并行改动整体回归 | DONE | 消账：零改动回归（SelfTestR7A16 36/0 + SrgGapReport 15 checks + 全池复扫 NO_TSRG −98.4% / RESOLVER_FORM_MISS −100%）；CRITICAL REQUEST 跨版桥生产接线 → **集成落地**（TinyRemapperIntegration:394）；REQ#2-5（SrgGapReport 链候选集硬编码等）转后续 |

**Round 7 终态：16/16 文件全部 DONE**（计 15+1/16——SA-7.11 P0 permissions
超时零产出转 Round 8 重派；trampoline / 跨版桥生产接线 / 观测面五件套 / 验收
第 13 门 / 白名单门禁 [10] 均集成横幅实证，commit cbb80828）。

### Round 8（终态，集成 commit 71069b1a，**16/16 满编全绿零超时**；R9-16 终态化；派发表 = `results/round8_dispatch_plan.md`（SA-7.8 产出）+ 主代理 round8_plan）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 备注 |
|---|---|---|---|---|---|
| R8 | SA-8.1 | `round_8_agent_1.md` | Fabric 无 entrypoint 族复活（A 簇 11 槽/轮） | DONE | 消账：ModScanner 三键+mixins 解析收敛、EntrypointInvoker.invokeMixinOnlyLoad 在线装载 NEXUS_LOADED（静态 29/29 + 裸 JVM 8/8）；残余 qfapi/sharedlib 库位记账 + environment 侧别门转 REQUESTS（R9-1 承接） |
| R8 | SA-8.2 | `round_8_agent_2.md` | carpet ClassFormatError 根修（F 簇 2 槽） | DONE | 消账：TranslationEngine.remapNamespace BridgeMemberDedup 同签名唯一桥（A/B 伪场景 20 组重复→0；5160 桥接 stub 全族普惠；与 R8-12 组合态复验 PASS） |
| R8 | SA-8.3 | `round_8_agent_3.md` | LuckPerms adventure 注入 + P0 permissions 补齐（E 簇 3 槽；R7-11 重派） | DONE | 消账：E 簇根因=KERNEL_LIBS 漏挂 adventure 六件（R8 集成后 R16/LuckPerms 翻绿，chaos2 R01 FUNCTIONAL_VERIFIED×3 确认）；P0 #11 getOperators() 落地；JavaPlugin.getCommand 越界新发现转主代理（R9-16 台账） |
| R8 | SA-8.4 | `round_8_agent_4.md` | create-1.20.1 registrate 跨 loader 访问桥（C 簇 1 槽） | DONE | 消账：新建 src/nexus/load/HostFieldBridge.java（私有字段指令→反射桥，20/20 round-trip）+ NexusClassLoader 接线；同槽 Lazy.of ICCE 残余归 R8-7/R9-4 链 |
| R8 | SA-8.5 | `round_8_agent_5.md` | create-1.21.1 / aeronautics neoforge 面（C 簇 2 槽） | DONE | 消账：JarIntrospector scanBundledJarJar 下钻（aeronautics 6 个 @Mod 可见，classes 0→1136）+ ModelBuilder 继承归位（model-generators VE 族 20→0；与 R8-6 合并态无损合入） |
| R8 | SA-8.6 | `round_8_agent_6.md` | VerifyError/ITE 翻译桥（B 簇 4 槽） | DONE | 消账：CastShim.bridgeLambdaReturns（areturn 前插 checkcast，define 前主动补桥，6/6 BridgeTest）+ capabilities/IConfigScreenFactory 桩形态定形；#R8-6-1 cs.register NSME 残余转 R9-3 |
| R8 | SA-8.7 | `round_8_agent_7.md` | waystones+balm 构造链深挖（D 簇 3 槽） | DONE | 消账：m_135827_/m_214686_ tsrg 定位 + 7/7 链挂载核验 + balm-neoforge VE 修复（BaseCapability 家族基类化）；关键发现：fetch_round_v8.py DEPENDENCIES 不写 .nexus-meta sidecar（链断真因）→ R9-2 承接修复 |
| R8 | SA-8.8 | `round_8_agent_8.md` | supplementaries platform 内部类（H 簇 1 槽） | DONE | 消账：nexus-api.jar 补 neoforge LootModifier 桩（NCDFE 差分消除）；二阶面（DeferredRegister.create null NPE + moonlight jar 全仓缺失）转 R9-6 |
| R8 | SA-8.9 | `round_8_agent_9.md` | Morph$1 匿名内部类 bay 可见性（G 簇 1 槽） | DONE | 消账：SYNTHETIC-DIRECT-READ（closed-ucp 兑底直读）+ SYNTHETIC-PRELOAD（InnerClasses 预载链）6/6 伪场景 + V4/V9/V8 自测回归全绿；FMLServerStoppedEvent 缺面转 R9-8 承接 |
| R8 | SA-8.10 | `round_8_agent_10.md` | slimefun BukkitKernel ITE（H 簇 1 槽） | DONE | 消账：JavaPlugin 补真实 API getClassLoader() + BukkitKernel 构造段对齐 JavaPluginLoader；伪场景 5/5（真实 jar 主类 CONSTRUCT_OK）；onLoad/onEnable 面转 R9-7（chaos2 R01 slimefun 已 FUNCTIONAL_VERIFIED） |
| R8 | SA-8.11 | `round_8_agent_11.md` | R04 宿主 1.18.2 spawn 卡死排查（R04 整轮 73 槽记账面） | DONE | 定案：HOST_OOM_KILL（dmesg oom-killer 实证；Chunky 排除）+ NexusKernel 资源看门狗（WARN/DIAG + 探测节流，冒烟 6/6）；分级记账建议转 R9-11 |
| R8 | SA-8.12 | `round_8_agent_12.md` | jei@1.21.1 残余 ITE（host 相关 1 槽） | DONE | 消账：RL 私有构造器工厂桥（1.20.5+ 形态门控 + NxAdapters + LegacyApiBridge 反射链；jei 3669 类全扫 PASS；四宿主零扰动）+ ResourceLocationBridgeSelfTest；[4/7] RL 点名字面集成期修为 RL_OWNER.replace（R8-16 REQ#1 闭环） |
| R8 | SA-8.13 | `round_8_agent_13.md` | Clumps@24w06a obf 缺类（host 相关 4 槽） | DONE | 定案：映射链无缺口——真根因 = HostBridge.dedicatedServer() hostLoader 局部变量遮蔽字段（首捕即写修复；28/28 静态验证）；任务假设（snapshot 段映射漂移）证伪存档 |
| R8 | SA-8.14 | `round_8_agent_14.md` | worldedit@24w06a IllegalState + fixture 版本门控（R8-14/15 合并，host 相关 2 槽 + 观测面） | DONE | 消账：BukkitKernel 快照→发布版翻译 + 1.16.5 RCON legacy 分支 + EntrypointDiagnostics 剥前导换行 + ContentProbe/verify_round EXPECTED-SKIP 同门控；fixture jar 重建待 build.sh（脚本侧先行兑底） |
| R8 | SA-8.15 | `round_8_agent_15.md` | 混沌终局盯梢（R04-R16 记账面，原派发 R8-16 任务） | DONE | 交付：16 轮全量台账 + v95 同比（等效 F 643/1095=58.7% vs 610/1168=52.2%，+6.5pp/FAILED -19%/三家族零命中）+ Round 9 派发表 results/round9_dispatch_plan.md；只读盯梢零干预 |
| R8 | SA-8.16 | `round_8_agent_16.md` | 门禁巡检 + 文档 Round 7 收尾（前索引维护者） | DONE | 消账：双拍巡检（首拍 7/7+[8][9][10] 全绿；次拍 [4/7] TranslationEngine 在途点名字面归属 SA-8.12 记录不代修→集成修为 RL_OWNER.replace）+ CHANGELOG/DOCUMENTATION/INDEX R7 终态 + 指标漂移双拍入档（R8 集成回填后归零） |

**Round 8 终态：16/16 文件全部 DONE，零超时零接管零回滚**（v9.6 首个满编完整轮；
八簇修复全部集成，指标 30397/1584/25459/3354/7782，混沌十六轮终局 +6.5pp/
FAILED -19%/三家族零命中，横幅实证见 commit 71069b1a）。混沌二轮（R8 修复版
引擎）已兑现：R01 F12/L45/X16（vs 一轮 R01 F8/L35/X30）。

### Round 9（在建，快照 R9-16；派发表 = `results/round9_dispatch_plan.md`（SA-8.15 产出）+ 主代理 round9_plan；混沌第二轮 15:59:59Z 起跑，盯梢面 = SA-9.15）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 备注 |
|---|---|---|---|---|---|
| R9 | SA-9.1 | `round_9_agent_1.md` | Fabric 无 entrypoint 族复验（R8-1 承接，A 簇） | IN_PROGRESS | 名下 scripts/verify_round.py——库位 LIBRARY/SANDBOXED 记账口径 + chaos2 A 簇翻绿盯梢 |
| R9 | SA-9.2 | `round_9_agent_2.md` | balm+waystones 复验 + sidecar 补写（R8-7 承接） | IN_PROGRESS | 名下 scripts/fetch_round_v8.py DEPENDENCIES 补 .nexus-meta 写出 + component_pool 既有 balm jar 补写 |
| R9 | SA-9.3 | `round_9_agent_3.md` | B 簇 VerifyError/ITE 翻译桥复验（R8-6 承接） | IN_PROGRESS | #R8-6-1 cs.register NSME 残余修复 + chaos2 B 簇盯梢 |
| R9 | SA-9.4 | `round_9_agent_4.md` | create 族跨 loader 面复验（C 簇 3 槽） | IN_PROGRESS | R8-4 HostFieldBridge + R8-5 bundled 下钻兑现盯梢 |
| R9 | SA-9.5 | `round_9_agent_5.md` | LuckPerms 修复净跑复验（R8-3 承接） | IN_PROGRESS | chaos2 全 host 复验 + adventure 注入面归档（R16 单轮证据补强） |
| R9 | SA-9.6 | `round_9_agent_6.md` | supplementaries 二阶根因（R8-8 承接） | IN_PROGRESS | DeferredRegister.create 存根行为化 + moonlight jar 缺失处置 |
| R9 | SA-9.7 | `round_9_agent_7.md` | slimefun onLoad/onEnable 面实测（R8-10 承接） | IN_PROGRESS | 名下 BukkitKernel 构造后生命周期段；单 JVM 端到端伪场景 |
| R9 | SA-9.8 | `round_9_agent_8.md` | carpet 复验 + Morph 遗留（R8-2/R8-9 承接，合并） | IN_PROGRESS | 名下 FMLServerStoppedEvent 桩 + chaos2 carpet×2 复验（R01 carpet-1.16.5 已 LOADED） |
| R9 | SA-9.9 | `round_9_agent_9.md` | host 相关槽复验（R9-10/11/12 合并） | IN_PROGRESS | jei@1.21.1 RL 桥 / worldedit@24w06a / Clumps / fixture EXPECTED-SKIP 四面翻绿盯梢 |
| R9 | SA-9.10 | `round_9_agent_10.md` | GAP-LEARNED 自愈机制归档 + 移植（R9-13 派生） | IN_PROGRESS | NsmeBridgeConsumption persistedDecisions 跨轮持久化勘验 + worldedit 移植可行性 |
| R9 | SA-9.11 | `round_9_agent_11.md` | HOST_HANG 分级记账（R9-14 派生） | IN_PROGRESS | R04 transient 定案基础上的主控记账面分级 |
| R9 | SA-9.12 | （未建档） | — | NOT_ON_FILE | 快照时无 progress 文件（其任务面可能已并入其他代理；集成阶段复扫补录） |
| R9 | SA-9.13 | `round_9_agent_13.md` | modpack 第三批 16 槽真跑 | IN_PROGRESS | R5-7 派发清单续（BH 标准入口；错峰避让混沌二轮） |
| R9 | SA-9.14 | `round_9_agent_14.md` | 双端全量五宿主复跑前置核验 | IN_PROGRESS | dry-run（混沌并行中避资源争用）+ 16 槽时长/资源估算 |
| R9 | SA-9.15 | `round_9_agent_15.md` | 混沌二轮持续盯梢 + 修复兑现核对 | IN_PROGRESS | /tmp/chaos2.log 只读监控（90s×12+ 拍）——R01 F12/L45/X16 已入账 |
| R9 | SA-9.16 | `round_9_agent_16.md` | 门禁巡检 + 文档 Round 8 完成态收尾（本索引维护者） | DONE | 巡检 7/7+[8][9][10] 全绿 exit 0（[4/7] 新增 W1 复核归档 R9-16）；CHANGELOG/INDEX R8 终态 + R9 快照；指标双拍：首拍 missing=0（=集成值 30397/1584/25459/3354/7782）→ 次拍 R9 在途漂移 missing=8（30412/1584/25464/3364/7784，归属 SA-9.6/9.8 等新码，锚点不预改） |

**Round 9 快照注记**：15/16 文件已建档（16:0xZ 启动；SA-9.12 未建档）。状态以
集成阶段复扫为准；新建/翻转文件集成时补录。混沌第二轮在跑（盯梢面 = SA-9.15）。
src/nexus/bukkit/BukkitKernel.java 当前由 SA-9.7 独占修改中——本轮门禁巡检对其
域内违例仅记录归属不代修。

## REQUESTS 总消账台账（Round 1/2 全量 + Round 3/4/5/6/7/8 消账态；基准树 = commit 71069b1a）

> 状态口径：**已落地（X）**=树内实测在案（X=落地轮次/代理）；**部分**=部分落地；
> **待落地**=有明确承接方；**主代理决策**=需主代理裁决/调度；**事实归档**=无需代码
> 变更的说明性条目。判定基准树 = commit `71069b1a` + R9-16 本轮 grep 复核
> （Round 7/8 消账态：R7/R8 各代理交付以树内实测 + 引擎集成横幅为准；Round 5 及
> 以前消账态以 R6-16 于 commit `3204734d`+`a59cd6b6` 后、R6 以 R7-15 于
> commit `e6901639` 后、R7 以 R8-16 于 commit `cbb80828` 后的复扫为准）。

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
| R1-6 | 2 | 补宿主版 mcp_config zip | 部分（R4-3 落地 1.18.2：mcp_config_1.18.2.zip + 1.18.2_client_mappings.txt，create-1.18.2 8059 条 SRG 引用消裸奔；其余宿主版按缺口驱动） |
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
| R1-10 | 1 | 会话内败方跳过织入（MixinSupport 消费查询 API） | 已落地（R3-10：注册前 isRegistrationBlocked 门禁 + MIXIN-SKIP 日志；R4-9：第三方 mixin 配置注册统一走 addConfig——EntrypointInvoker registerThirdPartyConfig 唯一流入点） |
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
| R2-1 | 1 | data/mappings 缺 1.18.2/1.21.1/24w06a client 映射 | 部分（R4-3 落地 1.18.2 client；1.21.1/24w06a client 仍缺，主代理数据面；脚本模式已留档） |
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
| R2-10 | 1 | MixinSupport/NexusMixinService 消费查询 API（会话内跳过织入） | 已落地（R3-10：addConfig 注册前门禁；R4-9：第三方配置注册统一走 addConfig——同 R1-10 #1 消账） |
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

### Round 3（已集成，commit 647dd9e8；消账态以 R4-16 复扫为准，后续态见 Round 4 段）

R3 全 16 文件 DONE（15+1/16，SA-3.7 主代理接管）。上表「待落地（R3-x 承接
在途）」条目已逐项复扫消账（R1-1 #2、R1-9 #5、R1-10 #2、R1-11 #2/#3、
R1-13 #3、R1-15 #5、R2-6 #1、R2-9 #2、R2-10 #2/#3a/#3b/#3c、R2-11 #1、
R2-13 #1/#2、R2-14 #1 全部→已落地；R1-10 #1 / R2-10 #1→部分）。R3 仍开放
项的 Round 4 消账态见下段；BukkitKernel 收敛面（R1-7 #1/#2、R2-7 #1/#2）、
Ecosystem ModLoader/Sponge 常量（R1-11 #4）、remapper 侧 stubSignatureSpec
消费（R1-5 #3 / R2-5 #1）、sandboxedOutcome 收拢（R1-9 #1c）等仍开放。R3
代理自身 REQUESTS 细节见各 progress 文件。

### Round 4（已集成，commit fae2b9aa；消账态以 R5-16 本轮复扫为准）

R4 全 16 文件 DONE（14+2/16，SA-4.1/4.10 主代理接管，partial-integrated）。
**R3 遗留消账**：第三方 mixin 配置注册统一走 addConfig（R3-10 REQUESTS #1 →
SA-4.9，R1-10 #1 / R2-10 #1 一并消）；mcp_config 1.18.2 数据源（R3-5
REQUESTS #1 → SA-4.3，R1-6 #2 部分消）；NsmeBridgeSrgMember L4 record-accessor
解析 + fabricLike 挂链（R3-5 #2/#3 → SA-4.3）；GL GAP 清单 15 项（R3-3
→ SA-4.11，192→303 双向零缺口）；HOST_MEMBER_MISS 适配首批（R3-5 #4 →
SA-4.7 top20，接线转 R5）；R3-8 缺口（SA-4.4 39 类 + SA-4.5 数据源/识别面）；
R3-14 REQUESTS（SA-4.6 depscan/盲区 + SA-4.14 8 槽真跑）；R3-13 #2 主体
（SA-4.10，自测余项转 SA-5.2）。

**Round 4 仍开放项（转 Round 5/主代理）**：bundler 宿主资源可见性根修
（R4-1 未竟 → SA-5.1，混沌二度 FATAL 主攻）；R4-2 桩三项（ForgeConfigSpec
configure/Lazy.of/FMLPostInitializationEvent 桩——消费接线 SA-5.3 在途，桩
owner 待派发）；R4-4 三项（SA-5.5）；R4-5 #1 挂载链（SA-5.6）；R4-6 五条
（SA-5.12）；R4-13 #1/#2（SA-5.8）+#3 延伸（SA-5.14）；R4-14 beta-server
入口方言（主代理/后续）；R4-12 两项主代理决策（SA-5.10 确证中）；R4-2 #4
dist 重建 + 双端/混沌复跑（主代理集成）；R4-5 CraftTweaker/piston-core/
shedaniel-math 数据源拉取（主代理数据面）。R4 代理自身 REQUESTS 细节见
各 progress 文件。

### Round 5（已集成，commit 3204734d + a59cd6b6；消账态以 R6-16 本轮复扫为准）

R5 全 16 文件 DONE（15+1/16，SA-5.5 reverted → R6 重做）。
**R4 遗留消账**：bundler 捕获链四件套（R4-1 → SA-5.1 + 集成 bootstrap hooks
通道，混沌二度 FATAL 根治，acceptance 12/12）；R4-2 消费接线（SA-5.3
NsmeBridgeConsumption 双舱拓扑；桩成员本体 Builder.configure/Lazy.of 仍未
消账 → SA-6.1/SA-6.2 在途 = dispatch R6-2/R6-3）；R4-5 #1 挂载链（SA-5.6 双池 +
index.json + 补拉 3 jar；CraftTweaker 已闭合，piston-core Maven Central 429
仍缺）；R4-6 五条（SA-5.12 runner v9.9 全消）；R4-13 #1/#2（SA-5.8 CMDS 数组
化 + V4-02 空闲端口）与 #3（SA-5.14 结论修正 + setVerifierLoader 门控集成
修复）；R4-12 两项决策确证（SA-5.10）；R4-11 REQUEST #1（SA-5.11 求值器
零引用不补 + 官方 javadoc 对照修 26 方法）；R4-14 派发 16 槽真跑（SA-5.7，
新四大缺口清单 → R6 攻坚）。R4-4 三项（SA-5.5）**未落地**（reverted，R6 重做
——错误三类归档在案）。新增治理面：资产台账（SA-5.4）、R6 派发计划
（SA-5.13 `results/round6_dispatch_plan.md`）、acceptance 断言健壮性（SA-5.9）、
GLFW 事件流验证（SA-5.2）、HostBridge 六层诊断（SA-5.14）。

**Round 5 仍开放项（转 Round 6/主代理）**：R4-2-1/-2 桩成员（dispatch
R6-2/R6-3，SA-6.1/SA-6.2 在途）+ R4-2-3 FMLPostInitializationEvent 桩
（dispatch R6-12，SA-6.11 在途）；R6-1 dist 重建+复跑收割 +20 槽（主代理
独占首动作）；SA-5.3 同舱重试缝/落盘学习（主代理决策）；SA-5.6 staging
同步 + components 生态无感路径收紧决策；SA-5.7 ENOSPC 静默降级（runner
owner）+ 四大缺口（FabricLauncher 桩/Bukkit 桩双补/FML 事件桩/Stub
层级——R6 派发表参照）；SA-5.8 v4/master 同款未引号（各脚本 owner）；
SA-5.2 滚轮/字符面（后续轮）；Bukkit 第四波重做（SA-5.5 错误清单为输入，
dispatch 表内承接）；1.21.1 复跑扩面（dispatch R6-13）；混沌主线 BUKKIT_API
亚族 ×12 单独派发（R6-14 后）。R5 代理自身 REQUESTS 细节见各 progress 文件。

### Round 6（已集成，commit e6901639；消账态以 R7-15 本轮复扫为准）

R6 全 16 文件 DONE（15+1/16，SA-6.12 超时主代理接管，0 编译错误）。
**R5 遗留消账**：R4-2-1/-2 桩成员（SA-6.1 Builder.configure + SA-6.2 Lazy.of
记忆化——dispatch R6-2/R6-3 全消）；R4-2-3 FMLPostInitializationEvent 桩
（SA-6.11，SRParasites ×4 SERVER_ONLY）；R5-7 四大缺口中 Bukkit 桩双补/Stub
层级（SA-6.12 重做）与 FML 事件桩（SA-6.11）；R5-13 派发表 R6-5/R6-6/R6-7/
R6-8/R6-10/R6-11/R6-12 各行落地；Bukkit 第四波重做（SA-5.5 错误清单为输入）。
**新增治理面**：混沌全灭根因链 + Round 7 派发表（SA-6.13）、bukkit_gap_report
（SA-6.14）、bootstrap 白名单 v2 集成根修（R6-13 归因，剔除
ModArtifact）。R6-1 dist 重建+复跑收割（主代理独占）已落地：混沌主线复活
R01/R02 F8/L29/X36（SUMMARY total=71 loaded=40/34，`logs/round_0N_run.out`）。

**Round 6 仍开放项（转 Round 7/主代理）**：create client jarjar 6 行 patch
（R6-4 → SA-7.9 在途）；acceptance 第 13 门 kernel-scan（R7-2 在建）+ 验收面
语义标注（R7-15 本轮落地文档面/code_review.sh 头注）；白名单闭包门禁
（SA-7.1）与方案对比归档（SA-7.13）；主控 harness 自毁早停（SA-7.3 已落）；
premain 失败可见化 / nexus-probes 心跳 / verify_round ABSENT 分级
（round7_plan 派发项）；bukkit P0 permissions / P1 login / P2 杂项（R6-14
切分，派发须与 SA-6.12 继承链定形对齐）；NSME srg-member 消费点 /
ClientHarness predefineInto（R6-3 REQ，随 SA-7.9 同文件落地）；三家族修复
证据同比（ichunutil/SOUND_EVENTS/newEventChannel，待修复后复跑数据）。R6
代理自身 REQUESTS 细节见各 progress 文件。

### Round 7（已集成，commit cbb80828；消账态以 R8-16 本轮复扫为准）

R7 全 16 文件 DONE（15+1/16，SA-7.11 no-output 转 R8 重派）。
**R6 遗留消账**：create client jarjar 6 行 patch（R6-4 → SA-7.9 落地，
create client NCDFE/CNFE 清零）；跨版桥生产接线（R6-6/R7-16 CRITICAL →
集成落地 TinyRemapperIntegration:394，无 tsrg 版残余 SRG 兜底）；acceptance
第 13 门 kernel-scan（R7-2）+ 验收面语义标注（R7-15 文档面/code_review.sh
头注）；白名单闭包门禁（R7-1 → 附加门禁 [10]）与方案对比归档（R7-13）；
主控自毁早停（R7-3）；premain 可见化 / nexus-probes 心跳（R7-4/R7-5）；
verify_round ABSENT 分级（R7-6）+ HARNESS-WIPEOUT 识别（R7-7）；dual_end
sidecar（R6-8 REQ#1 → SA-7.10）；bukkit P1/P2（SA-7.12 partial，P0 重派
SA-8.3）；三家族修复证据同比（SA-7.8 零命中定案）+ Round 8 派发表产出。
R7-13 REQ#1 TitleScreenHook 注入面缺口 → **trampoline 集成落地**
（NexusHooks.onTitleScreenInit，白名单闭包零扩大）。

**Round 7 仍开放项（转 Round 8/主代理）**：SA-7.2 REQ#1 混沌收尾后
acceptance 13 门全验收复跑 + REQ#2 字面量晋升 gate_literals；SA-7.9 REQ#2
extras 装配两处分叉（NexusKernel owner）；R7-16 REQ#1-5（SrgGapReport 链
候选集硬编码 / spark srgEra 门放行 / TSRG1 owner 第 5 候选 / DataComponents
适配 1.18.2 扩面等）；SA-7.12 LuckPerms 消账核验与回归；SA-7.13 REQ#2 hooks
开区间断言（SA-7.1 面后续）；R7-6 REQ nexus-boot-failed.txt 归档进
results/round_N/。R7 代理自身 REQUESTS 细节见各 progress 文件。

### Round 8（已集成，commit 71069b1a；消账态以 R9-16 本轮复扫为准）

R8 全 16 文件 DONE（16/16 满编全绿零超时——v9.6 首个无接管/无回滚完整轮）。
**R7 遗留消账**：bukkit P0 permissions + adventure（R7-11 重派 → SA-8.3
落地，混沌 R16/LuckPerms 翻绿 + chaos2 R01 三槽 FUNCTIONAL_VERIFIED 确认）；
SA-8-16 REQ#1 门禁 [4/7] RL 点名字面（→ 集成修为 RL_OWNER.replace，[4/7]
回绿）。**本轮关键交付（八簇全落）**：A 簇 mixin-only 装载（SA-8.1）/
carpet 桥去重（SA-8.2）/ HostFieldBridge（SA-8.4）/ bundled @Mod 下钻 +
ModelBuilder 归位（SA-8.5）/ lambda areturn 桥 + capabilities 定形（SA-8.6）/
balm SRG 链 + sidecar 实锤（SA-8.7）/ neoforge LootModifier 桩（SA-8.8）/
Morph 合成类预载（SA-8.9）/ slimefun 构造根修（SA-8.10）/ R04 OOM 定案 +
看门狗（SA-8.11）/ jei RL 工厂桥（SA-8.12）/ Clumps hostLoader 遮蔽根修
（SA-8.13）/ worldedit 快照映射 + RCON legacy + fixture 门控（SA-8.14）/
混沌终局台账 + R9 派发表（SA-8.15）/ 门禁巡检 + R7 文档收尾（SA-8.16）。
**Round 8 仍开放项（转 Round 9/主代理）**：A 簇库位记账（qfapi/sharedlib，
R9-1）；balm sidecar 补写（R9-2）；#R8-6-1 cs.register NSME（R9-3）；
supplementaries 二阶 DeferredRegister/moonlight（R9-6）；slimefun
onLoad/onEnable 实测（R9-7）；FMLServerStoppedEvent 桩（R9-8）；HOST_HANG
分级记账（R9-11）；fixture jar 重建待 build.sh（脚本侧门控先行兑底）；
SA-8.3 越界新发现 JavaPlugin.getCommand 缺口（建议下轮主代理派发）；
chaos2 净跑复验全面（R9-1..R9-9）。R8 代理自身 REQUESTS 细节见各 progress
文件。

## 备注

1. **文档指标（Round 8 集成值锚点）**：30397 / 1584 / 25459 / 3354 / 7782
   （methods.total/stateful/recorded/handwritten/files.scanned）于 Round 8
   集成（commit 71069b1a）回填，门禁 7/7+[8][9][10]。R8-16 双拍漂移（15:31Z
   checked=211 missing=0；15:40Z checked=215 missing=8——R8 在途落码）已在
   R8 集成回填后归零。**R9-16 双拍巡检**：首拍（16:03Z，门禁内）
   **checked=215, missing=0——与集成值完全一致**；次拍（16:10Z，CHANGELOG
   收尾后独立复跑）**checked=225, missing=8**（指标锚点漂移：files 7782→7784 /
   total 30397→30412 / recorded 25459→25464 / handwritten 3354→3364，
   stateful 1584 未动）——**R9 在途落码所致**（+2 新文件：SA-9.6
   DeferredRegister/DeferredHolder 行为化 + SA-9.8 FMLServerStoppedEvent 桩，
   另 NsmeBridgeConsumption/TranslationEngine/ForgeEventBus/NexusKernel/
   NexusClassLoader 在途编辑）——锚点维持 Round 8 集成值不预改，**成员计数
   Round 9 集成时重算回填（主代理同步）**。
2. Round 1 集成（commit 83d3bf18）：门禁 7/7、构建 OK、安装器 12/12，集成期修正
   KernelConflicts（NsmeBridgeForgeNetwork 反射化）与门禁 2 UOE（→
   NbtCodecUnavailableException）；Round 2 集成（commit 0b701b2b）：门禁 7/7、
   构建 OK；Round 3 集成（commit 647dd9e8，15+1/16）：门禁 7/7、构建 OK、
   双端强化测试全绿（五宿主 HOST_OK / GUI_SHOT=OK 54079B /
   [NEXUS-GUI-PROOF]+Mixin applied to PASS / NEGATIVE-GATE: OK / BASE-VERSION
   5/5 PASS，产物 `results/dual_end/summary.json`；验收标准见 DOCUMENTATION.md
   §5.4）；Round 4 集成（commit fae2b9aa，14+2/16）：门禁 7/7、verify_docs
   checked=180 missing=0；Round 5 集成（commit 3204734d + a59cd6b6，15+1/16）：
   门禁 7/7、bundler 捕获链闭环（acceptance 12/12）；**Round 6 集成（commit
   e6901639，15+1/16）**：门禁 7/7、acceptance 12/12 复验、bootstrap 白名单
   v2 根修（R6-13 归因）；**Round 7 集成（commit cbb80828，15+1/16）**：门禁
   7/7+[8][9][10]——TitleScreen trampoline + SRG 跨版桥生产接线 + 观测面
   五件套 + 验收第 13 门 kernel-scan；混沌三家族消失验证 PASS（R01/R02/
   R03/R05 F8/L29-36/X29-36/T73）；**Round 8 集成（commit 71069b1a，16/16
   满编零超时）**：门禁 7/7+[8][9][10]——八簇修复全部集成 + 指标
   30397/1584/25459/3354/7782 + 混沌十六轮终局（等效 F 643/1095=58.7% vs
   v95 610/1168=52.2%，+6.5pp / FAILED -19% / 三家族零命中）——八轮明细
   见 `CHANGELOG.md` v9.6 条目。混沌主线 16×64：12:35 首启 FATAL（JDK 硬编码，
   R4 集成修复）；13:08 二度 FATAL（bundler 捕获失效 → R5 集成根治）；13:58
   第三次重启过 acceptance 门后 R01/R02 因 v1 白名单 NCDFE 全灭（HARNESS-
   WIPEOUT，R6-13 归因）；R6 集成白名单 v2 根修后主线复活（14:44-15:27
   十六轮终局）；**混沌二轮 15:59:59Z 起跑（引擎 71069b1a，R8 修复版）**，
   R01 已 F12/L45/X16（R8 修复兑现）。
3. SA-2.4 的 progress 文件始终未建档（唯一缺档代理）：其交付以树内 `R2-4` 注释
   （NexusKernel nsmeFamilyCounts/annotateNsmeSubfamily）与集成 commit 消息
   实证入账；REQUESTS 经主代理派发转达（MissingSymbol.toString 分隔符 → R3-2）。
4. 本索引不覆盖 `progress/` 内历史文件（`MAIN.md`、`T2-*`、`T3-*`——v9.1
   重建波次与 v9.5 两轮子代理的档案，自成体系）与 `assets_inventory.json`
   （R5-4 后权威资产台账为 `data/assets_ledger.json`）。
