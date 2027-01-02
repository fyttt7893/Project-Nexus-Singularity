# Round 9 Agent 10 (SA-9.10 / R9-10) — GAP-LEARNED 自愈机制归档 + 移植

- Task: R9-13 派生（勘验 NsmeBridgeConsumption persistedDecisions 跨轮持久化；worldedit@24w06a 移植可行性；chaos2 GAP-LEARNED 行形态）
- Repo: /home/z/my-project/nexus-main | JDK: /home/z/my-project/tools/jdk21/bin/javac（repo 内 tools/ 无 jdk）
- 纪律：禁 git / 真实游戏 / pkill；本文件为首步建账。**未动 dist/**（chaos2 在跑——R9-15 构建竞态红线）。
- Started: 2027-01-01 16:01 · 编译+运行时自检全绿。

## 0. 勘验结论（任务①）

### 0.1 静态链路图（NSME-BRIDGE-GAP-LEARNED 自愈面）
```
每 chaos 轮 = 独立 server JVM（master_test_runner_v8.sh:234 每轮新启 java -javaagent）
 └─ NexusKernel.boot(home)
     ├─ ConflictResolver.init(home) → config/nexus-conflicts.json【落盘✓，persistedDecisions=69 计数面】
     ├─ [R9-10 新增] NsmeBridgeConsumption.init(home) → data/nsme_decisions.json【跨 JVM 学习面】
     │     └─ 幂等恢复：GAP_DEFS 白名单过滤旧引擎 id → LEARNED_GAPS（Set.add 去重）
     │        → 行形态 NSME-BRIDGE-GAP-RESTORED: N gap decision(s) restored from <path>
     ├─ runProbes → FAILED 诊断 → annotateNsmeSubfamily (NexusKernel:~655)
     │     └─ learnFromDiagnostic【消费点1：学习】
     │          ├─ 门槛：NoSuchMethodError / NoSuchFieldError / IncompatibleClassChangeError（NCDFE/ISE 不可学）
     │          ├─ NsmeBridgeRegistry.parse → dispatch（空上下文，仅 configspec-configure/forge-lazy-of 可解析）
     │          ├─ LEARNED_GAPS.add → GAP-LEARNED 行 + [R9-10 新增] persistLearned() 落盘
     │          │    （temp + ATOMIC_MOVE 崩溃安全；排序快照 → 幂等字节面）
     │          └─ 非两族/不可解析 → null（诊断不吞）
     └─ buildLoader（每舱）→ predefineInto(loader)【消费点2：预定义，NexusKernel:~1238】
           └─ memberResolvable 真类优先跳过 → readStub（内核桩字节）→ generateShadow（ASM 影子：
                真实签名成员 + 桩副本）→ defineShadowCluster（R6-3 整巢拓扑序）→ defineGenerated
                → 舱内 mod 字节码命中影子 → NSME/ICCE 消解
```

### 0.2 勘验事实
- **原实现不落盘**：LEARNED_GAPS = `ConcurrentHashMap.newKeySet()`（NsmeBridgeConsumption.java:91 原文
  "JVM 内跨舱存活"）——跨舱✓（同 JVM chaos 多轮语义本就不成立，见下），跨 JVM✗。
- **跨轮实证（误归因证据）**：GAP-LEARNED forge-lazy-of 在 chaos1 R01/R03/R09 各自重新出现
  （results/round_{1,3,9} nexus-loader.log），恰为 create-1.20.1 ICCE 出现轮；R05/R06/R07/R12/R16
  无（该轮 create 非 ICCE 形态）。每轮重学 = 每轮独立 JVM、学习面清零的直接证据。
- **Clumps 自愈归因修正（归档要点）**：R8-15 台账"Clumps×5 GAP-LEARNED 桥记忆化跨轮持久"**误归因**。
  R02 失败签名 = `NCDFE: bow/cis`（Class 层）——learnFromDiagnostic 门槛（NSME/NSFE/ICCE）根本
  学不进；R02/R07 均无 GAP-LEARNED/PREDEFINED 行。真实根因 = HostBridge.dedicatedServer() 局部变量
  遮蔽 hostLoader 字段 + 探针早于 DedicatedServer 构造的竞态窗口（R8-13 progress/round_8_agent_13.md
  已根修：首次捕获即写字段；round8 引擎已含）。v95→v9.6 真实自愈证据面：GAP-LEARNED 仅覆盖
  forge-lazy-of（create-1.20.1）+ configspec-configure（TConstruct）两族，且此前仅同 JVM。
- 落盘面参照：ConflictResolver.persist()（config/nexus-conflicts.json）= 既有范式，本实现同构。

### 0.3 实现（本轮代码，src/nexus/translate/nsme/NsmeBridgeConsumption.java 持久化段）
1. `decisionsFile`（home/data/nsme_decisions.json）+ `init(Path home)`：幂等恢复（重复 init 同 home
   不重读不重复日志；缺文件=冷启动零行；损坏=warn 空面继续；未知 bridgeId 白名单剔除不复活旧引擎决策）。
2. `persistLearned()`：新学习即落盘（temp + ATOMIC_MOVE + REPLACE_EXISTING 回退；排序快照幂等字节面）。
3. `learnFromDiagnostic` 新增 `persistLearned()` 调用点。
4. NexusKernel.boot 接线（ConflictResolver.init 之后，runProbes 之前——首舱即享恢复面）。
5. selfTest 扩展：持久化往返（restore+whitelist+idempotent-reinit；生产 init 已 armed 时跳过；
   快照还原 LEARNED_GAPS 零污染退场）。
- 验证：全树 7792 源 javac 0 错（/tmp/r910_classes，未触 build/dist）；R910SelfTestMain 两次
  selfTest 全 PASS（persistence=true），临时目录零残留。**chaos2 不含本改动**（dist 15:59 早于本实现）。

## 1. worldedit@24w06a 移植可行性（任务②）——不需要移植

- 失败签名（chaos1 R02/R07/R12 恒定）：`ExceptionInInitializerError ← IllegalStateException: `
  （空消息假象）@ `WorldEditPlugin.<clinit>:111/112`——R8-14 定链：PaperLib `Environment` 正则
  `\(MC: (\d)\.(\d+)...` 解析 `Bukkit.getVersion()`，"(MC: 24w06a)" 快照形态不匹配 → version=0 → 0<13 → ISE。
- **ISE 非缺员形态**：无缺失成员可影子化（类可加载、<clinit> 逻辑拒绝版本串）；GAP-LEARNED 门槛
  （NSME/NSFE/ICCE）也解析不了 ISE。影子预定义机制语义面不匹配 → **移植不可行**。
- **且不必要**：R8-14 根修（BukkitKernel.getVersion 快照→发布版翻译 24w06a→1.20.5，保守序列表）
  已入 round8 引擎；chaos2 引擎头实证含 "worldedit快照映射"。自愈移植 = 用非确定运行期学习掩盖
  已根修的确定性版本门控问题。建议 R9-13 主线把"worldedit 2 槽/轮潜在"记为 **R8-14 修复验证项**
  （chaos2 24w06a 轮 worldedit×2 预期 LOADED），非自愈移植项。

## 2. chaos2 GAP-LEARNED 行形态（任务③）

- chaos2 引擎：71069b1a v9.6-round8（dist 15:59:08 重建，含 R8-13 Clumps 根修 + R8-14 worldedit 快照映射）。
- R01（1.21.1，16:01:43 FIN）：GAP-LEARNED 行形态与 chaos1 完全一致——
  `[INFO] [NexusLoader] NSME-BRIDGE-GAP-LEARNED: forge-lazy-of for METHOD net/minecraftforge/common/util/Lazy.of(Ljava/util/function/Supplier;)Lnet/minecraftforge/common/util/Lazy; (will be predefined into subsequent cabins at define time)`
  （logs/round_01_run.out:5090，16:01:36）→ create-1.20.1 ICCE 在 round8 引擎上仍现，forge-lazy-of
  学习照旧；Clumps-6.0.0.28 / worldedit×2 均 LOADED（R01 宿主 1.21.1）。
- 无 GAP-RESTORED 行（本实现晚于 dist 重建，chaos2 不含）——预期 chaos2 全程 GAP-LEARNED 逐轮重学
  形态（与 chaos1 同）；本落盘改动生效于**下一次 dist 重建后**的首个 chaos（届时首boot GAP-RESTORED +
  后续轮 GAP-LEARNED 消声）。
- ROUND 02（24w06a）进行中（chaos2.log 至 "[2/8] 宿主 server.jar = 24w06a"；logs/round_02_run.out 尚为
  chaos1 旧档 14:46，新 JVM 未落盘）——**R02 为 Clumps/worldedit 根修验证轮**，盯梢点移交 R9-16：
  预期 Clumps×5 直 LOADED（无自愈过程）+ worldedit×2 LOADED；GAP-LEARNED 若现仅可能为 forge-lazy-of。

## 3. 交付与红线
- 改动文件 2：src/nexus/translate/nsme/NsmeBridgeConsumption.java（+持久化段+selfTest 扩展）、
  src/nexus/core/NexusKernel.java（boot +1 行 init 接线 + 注释）。
- 未动：dist/、build/、git、真实游戏、pkill（chaos2 进程未触）。
- 下一步（转主代理）：① dist 重建后首个 chaos 验 GAP-RESTORED→GAP-LEARNED 消声链；② chaos2 R02
  24w06a Clumps/worldedit 根修验证归档；③ R8-15 台账 Clumps 归因行修正（HostBridge 竞态，非 GAP-LEARNED）。
