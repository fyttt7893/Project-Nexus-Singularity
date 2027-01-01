# Round 7 派发清单报表 — 混沌主线 R01 全灭事故归因 + 修复路线（R6-13 / SA-6.13）

> 生成：2027-01-01 14:19 UTC · 数据源：/tmp/chaos_master.log（v9.6-round5b 引擎
> a59cd6b6，pid 17081，2027-01-01T13:58:31Z 启动）+ results/round_1/ 归档
> （run.out/nexus-loader.log/verify.txt，14:14 落盘）+ logs/round_02_run.out（R02
> 运行中实时证据）+ jcmd Thread.print 只读线程转储（pid 5879，14:16:14）+
> dist/nexus-loader.jar 条目清单（unzip -l 只读）+ 源码勘验
> src/nexus/agent/NexusAgent.java / src/nexus/core/ModArtifact.java。
> 工具：`python3 scripts/chaos_monitor.py --log /tmp/chaos_master.log`（9 拍快照，
> 60s 间隔，本报表全程只读盯梢——未 pkill / 未重跑 / 未动既有归档）。

## 0. R01 结果对照（R7-16 回填：修复后实测 2027-01-01 14:44 UTC 归档，SA-7.8）

| 维度 | v95 基线 R01（host=1.21.1） | 本轮 R01（host=1.21.1，v9.6-round5b dist 13:52，**harness 自灭**） | **修复后 R01 实测（R7-1 白名单修复 + 修复引擎 14:43:01Z 重启，归档 14:44:04Z）** |
|---|---|---|---|
| FUNCTIONAL（主控行口径，含 SANDBOXED 并计） | 39 | **0** | **8**（槽级 FUNCTIONAL_VERIFIED 5 + SANDBOXED 3） |
| LOADED | 0（31 槽 NEXUS_LOADED 被计入 F39 口径） | **0** | **35**（31 存量 NEXUS_LOADED + 新修复 4 槽） |
| FAILED | 34（TConstruct/Morph 等 NSME/NSFE 个体根因） | **73 / 73 全部 ABSENT_FROM_REPORT** | **30**（34−4） |
| SANDBOXED | 3 | 0（报告未生成，计数面同样消失） | **3**（MITE/BTWMod4/fixture-dropin，同 v95） |
| 装载成功面（槽级 LOADED+FUNCTIONAL） | 36 | 0 | **40**（+S3=43） |
| 探测完成 | probes summary: 1（~54s） | **probes summary: 0（等满 900s）** | **probes summary: 1（~26s）** |
| NEXUS-MOD 行数 | 73 行（逐槽 verdict） | **0 行**（nexus-probes 线程从未产出） | **73 行**（逐槽 verdict 齐） |
| nexus-report.json | 存在 | **未生成**（verify 表 73 槽全 ABSENT_FROM_REPORT） | **存在**（14:44 落盘，133KB） |
| F3-GUI / F8 / RCON | PASS | 全部 PASS（服务端本体健康：Done 0.9s、proto=767、握手 131ms、RCON 会话 OK） | 全部 PASS（Done ~20s、proto=767、握手 81ms、nexus-verify 11/11） |

**结论（R7-1 修复后回填）：harness 复活——73 槽逐条 NEXUS-MOD verdict 全部回位，
探测链恢复（0→1），FAILED 34→30。** 三家族消失验证 **PASS**：修复后 R01/R02/R03
FAILED 诊断（results/round_{1,2,3}/nexus-loader.log 逐槽 NEXUS-MOD 行）grep
`Logger.createLogger` / `ForgeRegistries.SOUND_EVENTS` / `NetworkRegistry.newEventChannel`
**零命中**；`Logger.createLogger` 仅以 3 条 BehaviorProbe INFO 成功调用证据出现
（Morph-1.12.2/PortalGun-1.10.2/PortalGun-1.12.2，即 34→30 的 4 槽修复收益中 3 槽
= iChun 家族复活 + fixture-autocontent 复活）。v95 基线（R01 F39/L0/X34/T73；
7 轮 441 槽 F151/L62/X210/S18；家族 NSME×36/NSFE×6/NCDFE×15/OTHER×153）
的对照已完成（注意 F/L 口径变更：v95 NEXUS_LOADED 计 FUNCTIONAL，v9.6 计 LOADED）。
后续轮次家族聚类派发见 results/round8_dispatch_plan.md（SA-7.8，R7-8）。

## 1. 根因链（R01+R02 双轮同栈实证，证据等级：定案）

R02（host=24w06a）运行中 run.out 第 110-124 行捕获同一栈（R01 归档
results/round_1/run.out:110 同位同文）：

```
[NexusLoader] premain failed, host JVM continues without Nexus protection: java.lang.reflect.InvocationTargetException
Caused by: java.lang.NoClassDefFoundError: nexus/core/Ecosystem
    at nexus.core.ModArtifact$Builder.<init>(ModArtifact.java:210)
    at nexus.core.ModArtifact.builder(ModArtifact.java:204)
    at nexus-kernel//nexus.scan.ModScanner.scanDeep(ModScanner.java:66)
    at nexus-kernel//nexus.core.NexusKernel.scanDirectory(NexusKernel.java:1274)
    at nexus-kernel//nexus.core.NexusKernel.boot(NexusKernel.java:141)
```

闭环推理（每步均有独立证据）：
1. `NexusAgent.appendBootstrapHooks`（V9.6 R5-1 配套，src/nexus/agent/NexusAgent.java:108-116）
   把白名单类提取上 **bootstrap classloader**；白名单含
   `nexus/core/ModArtifact($…)​.class` 但 **不含 `nexus/core/Ecosystem.class`**。
2. `ModArtifact$Builder` 字段初始化器（ModArtifact.java:210）
   `public Ecosystem ecosystem = Ecosystem.UNKNOWN;` —— 引入了对 Ecosystem 的
   **解析期**依赖（Builder 一构造即触发；v95 时代无此字段初始化形态，R5-1 验证时
   的"JDK-only 类单端到端验证"因此通过——白名单验证时点早于该字段引入）。
3. nexus-kernel URLClassLoader 装载的 ModScanner → ModArtifact.builder() 按
   parent-first 委派命中 **bootstrap 副本** ModArtifact（栈帧无 loader 前缀 =
   bootstrap 侧），其 Ecosystem 引用在 bootstrap 上不可见且 bootstrap 绝不向下
   委派 → NCDFE。
4. premain 兜底 catch（"铁律：agent 故障绝不击穿宿主进程"）吞掉异常——服务端
   继续健康运行（GUI/网络/RCON 全 PASS），但 **NexusKernel.boot 后半段（mods
   扫描 → nexus-probes 线程 → nexus-report.json → NEXUS-ROUND-SUMMARY）整链
   未执行**：jcmd Thread.print（14:16:14，R02 JVM pid 5879）证实 **线程清单中
   无 nexus-probes 线程**（对照组：nexus-channels-listener 等 R5-1 前置子系统
   正常在线）。
5. master_test_runner_v8.sh [5/8] 等满 900s → SUMMARY=0 → verify_round 73 槽
   全 ABSENT_FROM_REPORT → FAILED。**R02 已于 14:31 FIN 复现同灭：F=0/L=0/X=73/T73
   （probes summary: 0，等满 900s；run.out:110 同栈）——双轮同栈证据闭环**；R03 起
   [1/8] 已启动，R03-R16 全部注定同样结局（同 dist、同代码路径，除非修复重启）。

**旁证（排除项）**：dist/nexus-loader.jar 内 `nexus/core/Ecosystem.class`
**存在**（4033B，13:52）——非打包丢失，纯白名单可见性问题；Ecosystem 为纯
JDK-only enum（源码 0 import）；acceptance_v8 12/12 PASS、F9 PASS、负面门禁
0 触发、F3-GUI 4/4 证据 PASS——现有验收面 **不覆盖 kernel 扫描路径**，形成
"验收全绿 + 混沌全灭"的系统性盲区。

## 2. Round 7 派发清单（16 子代理任务建议表，主代理可直接采用）

| # | 任务 | 目标槽位族 | 攻坚点 | 预期收益槽数 |
|---|---|---|---|---|
| R7-1 | （主代理独占）Ecosystem 白名单一行修复 + dist 重建 + 混沌重启 | 全部 73×16 槽（harness 面） | `NexusAgent.appendBootstrapHooks` keep 正则追加 `\|nexus/core/Ecosystem(\$?.+)?\.class`（JDK-only ✓）→ build.sh 重建（JDK=tools/jdk21）→ acceptance_v8 复验 → 重启主控（本报告 §1 为唯一根因，一行即解） | **解锁 1168 槽记账面** |
| R7-2 | 白名单闭包自检（防再犯） | 同上 | 工具/单测：对白名单每个 class 解析常量池外部引用，验证引用集 ⊆ 白名单 ∪ JDK（javap -c 或 ASM ClassReader 只读）；固化进 code_review.sh 门禁 | 防回退 |
| R7-3 | acceptance_v8 第 13 门：kernel 扫描端到端 | 验收面盲区 | 验收场景加"dummy mod 入 mods/ → premain → NEXUS-MOD 行出现 + nexus-report.json 生成"断言（当前 12/12 全不触该路径——R01 事故实证盲区） | 门禁面 |
| R7-4 | 主控早停：harness 自毁识别 | 运行面 | master_test_runner_v8.sh [5/8] 探测循环内加"NEXUS-MOD 行数=0 且 t>300s → 写 failures.txt + 提前 break 下一阶段"（现在 R03-R16 每轮白烧 ~20min×15≈5h 算力） | 算力止损 |
| R7-5 | 当前 doomed 运行的处置决策 | 运行面 | R03-R16 注定全灭（§1 第 5 步）；建议主代理权衡：放行烧完（留 R02-R16 同栈证据）vs 止损停控（R7-4 落地后重启）。盯梢代理无权 pkill——决策权在主代理 | — |
| R7-6 | premain 失败可见化 | 观测面 | premain 兜底 catch 内追加写 `nexus-boot-failed.txt`（含栈）+ HostCommandBridge 注册 `/nexus diag` 子命令回显；R01 的栈埋在 run.out:110（stderr 混排）盯梢首拍未察觉，R02 才定位 | 观测面 |
| R7-7 | nexus-probes 线程心跳 | 观测面 | probeThread 内定期 `NEXUS-PROBE-BEAT` 行（对照 SENTINEL-BEAT 模式）；线程死亡前 finally 写 NEXUS-ROUND-SUMMARY: ERROR=…——runner 立即可辨 vs 等满 900s | 观测面 |
| R7-8 | verify_round ABSENT×N 分级 | 记账面 | ABSENT_FROM_REPORT 占比 ≥50% 时升级为 harness 级 FATAL（独立计数），不逐槽计 FAILED——避免家族统计被自灭污染（本轮 R01 家族分布 OTHER×73 即此污染） | 记账面 |
| R7-9 | Builder 初始化瘦身（根治面） | 根治面 | `ModArtifact$Builder.ecosystem` 字段初始化改 lazy/显式赋值，或评估 ModArtifact 移出 bootstrap 白名单（hooks 仅用其数据面？勘验 R5-1 引用点）——bootstrap 侧类图最小化 | 根治面 |
| R7-10 | JDK_GL 回退链排疑 | v9.6-round5b 变更面 | 引擎 a59cd6b6 主变更是 runner 侧 JDK 选择；本轮 dist 13:52 与回退链无交互（JDK21 全程在位，ps 实证）——出书面排除结论即可，避免 Round 7 误派 | 排除项 |
| R7-11 | 修复后混沌复跑 + v95 同比回填 | 全 16 轮 | R7-1 落地后首轮即本表 §0 的对照表回填：R01 目标恢复 ≥F39/X34 基线并观察三家族（ichunutil/SOUND_EVENTS/newEventChannel）消失——V9.5/V9.6 修复证据的唯一机会 | +~60 槽（v95 R01 面） |
| R7-12 | BUKKIT_API 亚族证据（R6-14 承接） | v95 NSME 12 例 | 修复后 `--dispatch` 复扫（R6-14/SA-6.14 的 12 例证据预研在自灭面上无法闭环） | 12 例证据 |
| R7-13 | chaos_monitor 自灭模式识别 | 工具面 | 快照加 "HARNESS-WIPEOUT" 判定（probes summary=0 + ABSENT×N）：R01/R02 实测形态固化 + 单测 | 工具面 |
| R7-14 | scenario 编译观测项 | 并行项 | 14:16 有独立 javac（out/scenario × Harness/MiniBay/Panorama/ScenarioA/B/C，nsme 场景）与本事故无关（R6-4 桥验收工作面）——记录免误归因 | 排除项 |
| R7-15 | GUI/F8/RCON PASS 的语义标注 | 文档面 | R01 记录中 F3-GUI 4/4、proto=767、RCON OK 与 0/0/73 并存——验收面须标注"这些门不证明 kernel 扫描健康"（R7-3 的文档面镜像） | 文档面 |
| R7-16 | 本报表实测-推演对照回填 + 收尾 | 治理面 | R7-1 修复后：R01 新结果 vs §0 表逐格回填；v95 基线家族分布复扫对比；round7_dispatch_plan.md §3 预期列兑现核销 | 治理面 |

## 3. 预期（修复后首轮 R01 推演）

| 情形 | R01 预期 | 判定 |
|---|---|---|
| 仅 R7-1 落地 | 恢复 v95 形态：F≈39±3 / X≈34±3 / T73 | 探测链复活即回到 v95 基线 |
| + V9.5/V9.6 修复生效 | F 应 > 39（ichunutil×12、SOUND_EVENTS×4、newEventChannel×4 已在树——若这三家族从 FAILED 清单消失即为修复实证） | **修复证据判定的唯一充分条件** |
| 仍 0/0/73 | 存在第二个 bootstrap/白名单级缺口（R7-2 闭包自检未过） | 回到 §1 排查面 |

## 4. REQUESTS（转主代理）

1. **R7-1 一行修复即刻派发**（白名单加 Ecosystem）——当前 16×64 主线在烧注定
   全灭的轮次（R02 起每轮 ~20min），修复价值随时间线性流失。
2. **当前运行处置权在主代理**：盯梢代理保持零干预；若决定止损，建议先让 R02
   FIN（~14:30，双轮同栈证据闭环）再停控。
3. R01 的 73×ABSENT_FROM_REPORT 建议在汇总记账中标 "HARNESS-WIPEOUT（R6-13
   归因）"，不计入模组家族统计（否则 OTHER×73 污染 R6-15/R6-16 的对照面）。
4. R6-14（SA-6.14 BUKKIT_API 预研）与 R6-15（六签名回归）两项在自灭面上无法
   出证据——建议顺延一轮，等 R7-1 修复后的复跑数据。
