# progress/INDEX — 子代理进度文件总索引

> 生成时间：**2027-01-01 11:25 UTC**（SA-2.16 / Task R2-16 建档，快照式）。
> Round 2 各进度文件由子代理**自建**，本索引"跑到哪索引到哪"——快照后新增或
> 状态翻转的文件以集成阶段复扫为准。状态列：DONE=子代理自报完成；
> PARTIAL=IN_PROGRESS 进行中。「REQUESTS 消账」判定依据 = 集成 commit
> 83d3bf18 后树内实测（接线点 / 日志面 / 门禁结果逐项 grep 复核，非自报）。

## 索引表（progress/round_*_agent_*.md）

| 轮次 | 代理 | 文件 | 标题 | 状态 | 关键 REQUESTS 消账 |
|---|---|---|---|---|---|
| R1 | SA-1.1 | `round_1_agent_1.md` | Mixin 运行时重映射根治 + 配置分片 | DONE | 大部消账：分片/IRemapper 入树并集成；遗留 HostWeaver 注释残留（PresenceConfigPlugin 等 5 处）；tiny 表补全由 R2-1 承接 |
| R1 | SA-1.2 | `round_1_agent_2.md` | GUI 特征日志 + 真实截图双重验证 | DONE | 消账：`[NEXUS] Mixin applied to` 日志落地（MixinSupport.java:404）；fat jar 由集成重建 |
| R1 | SA-1.3 | `round_1_agent_3.md` | Installer 依赖纯净度审计 | DONE | 消账：集成重建后安装器 12/12；服务端模式硬化按集成裁决保留 |
| R1 | SA-1.4 | `round_1_agent_4.md` | 严格测试断言强化 | DONE | 消账：特征日志 / 负面断言 / NEGATIVE-GATE 全落地 |
| R1 | SA-1.5 | `round_1_agent_5.md` | NSME Top5 跨命名空间桥接 | DONE | 部分消账：#1 诊断亚族接线（NexusKernel，R2-4 收尾）、#2 SRG 解析接线（TranslationEngine:363）；#3 由 R2-5（DONE）、#4 由 R2-6 承接 |
| R1 | SA-1.6 | `round_1_agent_6.md` | SRG 运行时成员映射链路强化 | DONE | 消账：resolveField/resolveMethodName 接线（R1-6 注释在树）；ObfuscationReflectionHelper SRG 链由 R2-3 承接 |
| R1 | SA-1.7 | `round_1_agent_7.md` | Bukkit 深层 API 补全 | DONE | 部分消账：#3 UnsafeValues UOE 由集成专用异常 NbtCodecUnavailableException 消账；#1/#2 BukkitKernel 收敛由 R2-7 承接；#4-#6 为后续语料面 |
| R1 | SA-1.8 | `round_1_agent_8.md` | JarJar 嵌套依赖运行时提取强化 | DONE | 消账：NexusKernel L815-823 委托接线（V9.6 R1-8 注释） |
| R1 | SA-1.9 | `round_1_agent_9.md` | DropIn 远古模组沙箱强化 | DONE | 消账：installLegacyShims（NexusKernel:796）/ legacyEntryCandidates（EntrypointInvoker:93）接线；#3 DropInDetector 判据由 R2-8 承接 |
| R1 | SA-1.10 | `round_1_agent_10.md` | Mixin 冲突调和与用户接管 | DONE | 部分消账：reconcile 接线（Guard.analyze 末尾）；#1 当前会话败方跳过织入仍开放（待 MixinSupport/NexusMixinService 插件钩子） |
| R1 | SA-1.11 | `round_1_agent_11.md` | EcosystemDetector 历史加载器识别完善 | DONE | 消账：#1 ModScanner 回灌由 R2-9 落地（backfillFromEcosystemDetector）；#2 FishModLoader 仍 candidate（无 7z 语料）；#3/#4 遗留边界待主代理 |
| R1 | SA-1.12 | `round_1_agent_12.md` | JavaVersionTranspiler 跨版本字节码降级稳定化 | DONE | 消账：NexusClassLoader:278 切 nexus.load canonical；#2 文档 F11 行指 nexus.load 已由 R2-16 落地（NexusKernel boot 行残留见 R2-12 REQUESTS） |
| R1 | SA-1.13 | `round_1_agent_13.md` | OpenGLRendererBridge LWJGL 桥接完善 | DONE | 部分消账：#3 F12-GL-MATRIX 验收行由 R2-14 落地（acceptanceLine()）；#1 GL11/GL13/GL20 垫片/重定向仍开放（R2-2/R2-14 领地） |
| R1 | SA-1.14 | `round_1_agent_14.md` | modpack_test_runner.sh 极限整合包测试基础设施 | DONE | 未消账（环境/调度类）：py7zr 沙箱重置需重装、真测调度待主代理；无代码欠账 |
| R1 | SA-1.15 | `round_1_agent_15.md` | 代码审查门禁 7/7 维护与运行 | DONE | 大部消账：#1 STUB 字面（R1-9 改 GENERIC）、#2 nsme 空方法体（R1-5/集成）、#3 UnsafeValues UOE（专用异常）、#4 指标回填；#5 HostWeaver javadoc 残留未清；#6/#7 WARN 复核由 R2-15 承接 |
| R1 | SA-1.16 | `round_1_agent_16.md` | Documentation v9.6 Sync & Verification | DONE | 消账：#1 计数集成重算一致；#2 路径前缀补全由 R2-16 本轮落地（CHANGELOG/DOCUMENTATION） |
| R2 | SA-2.1 | `round_2_agent_1.md` | Mixin 运行时重映射深化 | PARTIAL | 进行中（承接 R1-1 tiny 表补全） |
| R2 | SA-2.3 | `round_2_agent_3.md` | ObfuscationReflectionHelper SRG wiring | PARTIAL | 进行中（承接 R1-6 #3） |
| R2 | SA-2.5 | `round_2_agent_5.md` | ContentInjector 桩签名修正 | DONE | REQUESTS 未消：#1 remapper 侧消费 stubSignatureSpec（→ SA-1.1 领地）、#3 生成器模板 |
| R2 | SA-2.6 | `round_2_agent_6.md` | Fabric tiny 数据源接线 | PARTIAL | 进行中（承接 R1-5 #4） |
| R2 | SA-2.7 | `round_2_agent_7.md` | Bukkit API 第二波 | PARTIAL | 进行中（承接 R1-7 REQUESTS） |
| R2 | SA-2.8 | `round_2_agent_8.md` | DropInDetector 判据升级 | PARTIAL | 进行中（承接 R1-9 #3） |
| R2 | SA-2.9 | `round_2_agent_9.md` | ModScanner Morph 容错回灌 + UNKNOWN 统一入口 | PARTIAL | 进行中（树内已见 `v9.6 R2-9` 接线标记） |
| R2 | SA-2.11 | `round_2_agent_11.md` | 验收脚本特征日志字面量契约统一 | PARTIAL | 进行中（含 R2-14 转发的 F12-GL-MATRIX 断言扩面） |
| R2 | SA-2.12 | `round_2_agent_12.md` | V8SelfTest 自检面扩展 | DONE | REQUESTS 未消：#1 NexusKernel boot F11-TRANSPILER 计数切 nexus.load（非其名下） |
| R2 | SA-2.14 | `round_2_agent_14.md` | GL 矩阵验收断言 + LWJGL 桥接扩面收尾 | DONE | REQUESTS 已转发：→ SA-2.11（acceptance grep）、→ SA-2.2（GL11 垫片列表族接线），均未消 |
| R2 | SA-2.15 | `round_2_agent_15.md` | code_review WARN 复核归档 + 门禁鲁棒性 | PARTIAL | 进行中（承接 R1-15 #6/#7） |
| R2 | SA-2.16 | `round_2_agent_16.md` | 文档 Round 1 完成态收尾 + progress 索引 | PARTIAL | 进行中（本索引维护者；CHANGELOG v9.6 收尾 / DOCUMENTATION F12 已落） |

**尚未建档的 Round 2 代理**（文件由子代理自建，建档后由下轮 INDEX 或集成阶段补录）：
SA-2.2、SA-2.4、SA-2.10、SA-2.13（树内已见 `R2-4` NSME 诊断亚族接线痕迹，
其 progress 文件待建）。

## 备注

1. **文档指标（终态指标锚点）**：任务口径 28817/1408/25107/2302/7711 于
   2027-01-01 11:25 UTC 实测复算一致（checked=151, missing=0）；**同会话数分钟后
   复跑即漂移**（methods.total 28817→28839、handwritten 2302→2324、
   files.scanned 7711→7712，missing=5——Round 2 子代理并行改码的直接证据）。
   成员计数**必然继续漂移——集成时重算**回填，不在本轮预改。
2. Round 1 集成口径（commit 83d3bf18）：门禁 7/7、构建 OK、安装器 12/12；
   集成期修正 KernelConflicts（NsmeBridgeForgeNetwork 反射化）与门禁 2 UOE
   （UnsafeValues → NbtCodecUnavailableException），详见 `CHANGELOG.md` v9.6 条目。
3. 本索引不覆盖 `progress/` 内历史文件（`MAIN.md`、`T2-*`、`T3-*`——v9.1
   重建波次与 v9.5 两轮子代理的档案，自成体系）与 `assets_inventory.json`。
