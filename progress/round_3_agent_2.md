# Round 3 Agent 2 (SA-3.2) — R3-2 ConflictResolver NPE 根修 + 跨代理杂项消账

Task: (1) R2-10 ConflictResolver.resolve NPE 根修; (2) R2-4② MissingSymbol.toString 分隔符; (3) R2-13① modpack runner gate_literals 契约对齐(只写方案不改文件); (4) R2-16 REQUESTS 落地。

STATUS: DONE

## 消账表

| 项 | 来源 | 处置 | 状态 |
|---|---|---|---|
| ConflictResolver.resolve 纯 JVM NPE（configPath null） | R2-10 REQ3c | null 防护 + 真实回退语义 + 3 阶段 27 断言 /tmp 自测 | PASS |
| removeDecision / pruneDecisions 按指纹物理删除 API | R2-10 REQ3a | ConflictResolver 新增两 API（R3-10 正在 Handler 侧接线，见验证节） | PASS |
| disableMixin 来源标签（reconcile-auto vs user-menu） | R2-10 REQ2 | 3 参重载落地，2 参调用面零变更 | PASS |
| NsmeBridgeRegistry.MissingSymbol.toString 字段形态缺分隔 | R2-4② | 字段形态 name/desc 间补空格（对齐 JVM 真实消息 B） | PASS |
| modpack_test_runner.sh gate_literals.txt 探测形态与 gate_literals.sh 契约不一致 | R2-13① | 只写对齐方案进 REQUESTS（SA-3.4 领地，本轮不动该文件） | 移交 |
| HostWeaver javadoc/注释/日志残留清理 | R1-15 #5、R1-1 #2（经 R2-16 REQ3） | 11 文件措辞同步（见改动清单） | PASS |
| NexusKernel boot F11-TRANSPILER 计数切 nexus.load | R2-12 #1（经 R2-16 REQ3） | 复核：NexusKernel.java:84 已用 nexus.load.JavaVersionTranspiler.describe()，无 nexus.compat 代码引用（仅历史注释）——**已在树内落地**（R2-4 期完成），本轮零改动 | 已消账 |
| R2-16 REQ1 终态指标重算回填 | R2-16 | docs/ = SA-3.16 领地 + 集成阶段动作 | 移交 |
| R2-16 REQ2 progress/INDEX.md 复扫 | R2-16 | 文档代理滚动维护职责 + 集成时点动作 | 移交 |
| GL11/GL13/GL20 垫片遗留 | R1-13 #1（经 R2-16 REQ3） | R2-2 领地进行中 | 移交 |
| MixinConflictHandler 会话内败方跳过织入钩子 | R1-10 #1（经 R2-16 REQ3） | 需 MixinSupport/NexusMixinService 侧接线，mixin 属主动态 | 移交 |

## 改动清单

### src/nexus/conflict/ConflictResolver.java（333 → ~400 行）
- **resolve() NPE 根修（R2-10 REQ3c）**：末行 RESULT 日志 `configPath.getFileName()` 在纯 JVM（init 未调用）下 NPE → 改为三元守卫：`configPath == null` 时打印 `[unpersisted: init(Path) not called, in-memory only]`，否则原 `[persisted to <fileName>]`。**真实回退语义**：未 init 时决策仍入内存 PERSISTED（persist() 既有空跳过保持），日志不再谎称落盘；javadoc 同步记录该契约。
- **removeDecision(String fingerprint)（R2-10 REQ3a）**：按指纹物理删除一条持久化决策，返回被删 Decision（未命中 null，null 入参安全）；删除后 persist + RESULT 行；未 init 时仅清内存态。
- **pruneDecisions(Predicate&lt;String&gt;)（R2-10 REQ3a/b）**：批量删除 + 单次持久化，返回删除数；null filter 安全。Guard.pruneStaleDisables 的 staleTargetDecisions 分支升级接线面就绪。
- **disableMixin(String modId, String configName, String decidedBy)（R2-10 REQ2）**：3 参重载，reconcile 层用 "reconcile-auto" 标签；标签 null/空回退 "user-menu"；**2 参签名委托旧行为（日志格式不变）**，NexusMenu/MixinConflictHandler 既有调用零感知。

### src/nexus/translate/nsme/NsmeBridgeRegistry.java（1 行改动）
- MissingSymbol.toString()：字段形态 `name + desc` 无分隔（`f_256750_Lakq;`）→ 补空格 `f_256750_ Lakq;`（对齐 JVM 真实消息 B `'akq f_256750_'` 的 name/desc 空格分词）；方法形态 name 后即 `(` 天然分隔，保持不变。selfTest 无 toString 断言，无下游影响。

### HostWeaver 残留措辞同步（R1-15 #5 / R1-1 #2 / R2-16 REQ3；全部为注释或无门禁断言的日志串——scripts/gate_literals.* 与全部验收脚本 grep 实证零命中）
- `src/nexus/mixin/PresenceConfigPlugin.java`：类注释 L24-25（HostWeaver 承担捕获兜底 → 版本化 server Mixin）+ 日志串 L51（"HostWeaver runtime capture remains the channel" → "versioned server mixins (nexus-server-obf) remain the capture channel"）。
- `src/nexus/load/SideDetector.java`：L19（兜底通道措辞）、L24（证据链第 5 通道 → nexus-server-obf.mixins.json → MixinDedicatedServer_V* → NexusHooks → engine.bridge()）、L216 日志串（standalone evidence 行）、L222（refreshFromRuntime 调用方注释 → 内核启动序列/捕获链）。
- `src/nexus/hooks/NexusHooks.java`：类头注释 + onDedicatedServerCtor javadoc（注入方 HostWeaver → 版本化 Mixin）+ 捕获日志前缀 `[NexusLoader] HostWeaver: DedicatedServer instance captured` → `[NexusLoader] ServerMixin: ...`。
- `src/nexus/mixin/server/MixinDedicatedServerPresence.java` L19、`src/nexus/mixin/client/MixinClientPresence.java` L18：容错语义注释的兜底通道措辞。
- `src/nexus/bukkit/HostCommandBridge.java` L53：awaitServer javadoc（HostWeaver ctor 钩子 → 版本化 server Mixin ctor 捕获链）。
- `src/nexus/mixin/server/dedicated/MixinDedicatedServer_V{1_16_5,1_18_2,1_20_4,1_21_1,24W06A}.java` ×5：L11 补 "HostWeaver 已删——R1-1 红线 1" 限定（历史事实保留）。
- 保留不动：NexusKernel.java:123、HostBridge.java:238（本身即为"已删除"的历史记录，语义准确）。

## 验证

- **编译**（`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/r3a2 <files>`，-proc:none 与 build.sh L132 同口径，规避 mixin AP 对 obf 目标的已知误报）：
  - 批次 1（ConflictResolver、NsmeBridgeRegistry、NexusHooks、SideDetector、PresenceConfigPlugin、MixinClientPresence、MixinDedicatedServerPresence、MixinDedicatedServer_V* ×5）：**exit=0**。
  - 批次 2（HostCommandBridge，含 bukkit 全链）：**exit=0**（R2-10 所记 PersistentDataType 阻断已不在，当前 bukkit 链健康）。
  - 下游消费者 NexusMenu + GuiNexusConfig：**exit=0**（disableMixin 重载兼容实证）。
- **/tmp 自测**（/tmp/R3A2SelfTest.java，临时 main 不进仓库；三独立 JVM 27/27 全 PASS，exit 全 0）：
  - `noinit`（R2-10 NPE 复现场景：init 未调用 → configPath==null）：resolve() **不再 NPE**，日志 `[unpersisted: init(Path) not called, in-memory only]`；决策入内存 PERSISTED、同 JVM 重解析命中 persisted 分支；removeDecision/pruneDecisions 正负用例（null/未命中/空表/批量）；3 参 disableMixin 标签 reconcile-auto + null 回退 user-menu；resolve(null) 原样；MissingSymbol.toString 字段形 `FIELD ctb.f_256750_ Lakq;` 有分隔、方法形不变；NsmeBridgeRegistry.selfTest() 仍 PASS。**17/17**。
  - `roundtrip`（init(tempHome)）：nexus-conflicts.json 落盘、内容含指纹、标签禁用持久化。**4/4**。
  - `reload`（新 JVM 同 home）：2 条持久化决策自动加载并 auto-applied（decidedBy=persisted）；reconcile-auto 标签跨重启保留；removeDecision 物理清除并回写文件。**6/6**。
- **MixinConflictHandler.selfTest() 回归尝试受阻（非本改动引入）**：编译 MixinConflictHandler 时报 `MixinConflictGuard.java:337: cannot find symbol MixinConflictHandler.removeDecisionByFingerprint(String)` —— R3-10 正在 Guard 落地 R2-10 REQ3b 接线（其注释自述），Handler 门面方法尚未落树，属并行在途中间态。我的全部名下文件独立编译 exit=0；R3-10 的 Handler 门面落地后即可用 `ConflictResolver.removeDecision(fp) != null` / `pruneDecisions(pred)` 对接（API 形态见 REQUESTS 1）。

## selfTest 关键输出（节选）

```
[RESULT] CONFLICT-RESOLVED(non-interactive-default): REGISTRY_ID|r3a2:npe-check|modA,modB -> KEEP_FIRST winner=modA [unpersisted: init(Path) not called, in-memory only]
[PASS] n1 resolve() with null configPath does NOT throw NPE
[PASS] n15 FIELD toString has name/desc separator: FIELD ctb.f_256750_ Lakq;
[PASS] n16 METHOD toString unchanged: METHOD x.m_137492_(Ljava/lang/String;Lvk;)Ljava/lang/String;
PHASE noinit RESULT: pass=17 fail=0 / roundtrip 4/4 / reload 6/6
```

## REQUESTS

1. 【SA-3.4 / 主代理｜modpack_test_runner.sh gate_literals 契约对齐方案（R2-13①，本轮我未动该文件避让 SA-3.4）】runner `load_gate_literals()`（L460-478）探测 `scripts/gate_literals.txt`（每行一条字面量）——该文件**不存在**；R2-11 实际契约是 `scripts/gate_literals.sh`（`LIT_<NAME>='<value>'` 赋值 + `NEGATIVE_MARKERS`/`GUI_PROOF_MARKERS` 数组，消费方式 source + 变量引用，grep -qF 纪律）。建议改法：
   ```bash
   load_gate_literals() {
     GATE_LITERALS=(VerifyError APPLICATION_ERROR Exception)   # 兜底不变
     local f="scripts/gate_literals.sh"
     if [ -f "$f" ]; then
       . "$f"    # LIT_* 变量 + NEGATIVE_MARKERS（R2-11 单一来源契约）
       if [ "${#NEGATIVE_MARKERS[@]}" -gt 0 ]; then
         GATE_LITERALS=("${NEGATIVE_MARKERS[@]}" Exception)  # Exception=triage-only（见下）
         log "gate literals: source $f -> NEGATIVE_MARKERS+Exception（${#GATE_LITERALS[@]} 条）"
         return 0
       fi
     fi
     log "gate literals: $f 不可用（SA-2.11 契约），使用内置 grep -F: ${GATE_LITERALS[*]}"
   }
   ```
   注意点：(a) 语义决策——NEGATIVE_MARKERS 只有 VerifyError/APPLICATION_ERROR（零容忍门），runner 的第三条 "Exception" 是已失败槽位的首命中诊断用（summarize_failures 归纳面，非硬门禁），建议保留追加并注释 triage-only，如需严格契约对齐可去掉；(b) grep 调用点 L673/L680 已带 `-F`，契约合规无需动；(c) 文件头注释 L14-15、L457-459 需同步把 gate_literals.txt 改为 gate_literals.sh；(d) source 副作用 = LIT_* 全局变量，命名空间隔离无冲突；R3-1 本轮正给 master_v8/dual_end_judge 接同一契约，可对齐验收口径。
2. 【R3-10 / mixin 属主】ConflictResolver API 已就绪（本文件名下）：`removeDecision(String):Decision`（未命中 null）、`pruneDecisions(Predicate<String>):int`、`disableMixin(modId, configName, decidedBy)`（reconcile-auto 标签，R2-10 REQ2 已落地；2 参签名行为不变）。你方 Guard:337 `MixinConflictHandler.removeDecisionByFingerprint(key)` 门面（in-flight）可直连上述 API。另：R1-10 #1 会话内败方跳过织入钩子（MixinSupport/NexusMixinService 接线）仍待属主动作（R2-10 已备好 isDisabled/isDisabledConfig/sessionLosers 查询面）。
3. 【SA-3.16 / 主代理】R2-16 REQ1 终态指标重算回填 + REQ2 progress/INDEX.md 复扫（R3 新建档与本轮状态翻转）移交——文档代理滚动维护职责、集成时点执行；本轮 R3-15 亦在记录 verify_docs 漂移，可合并处理。
4. 【主代理｜消账确认】R2-12 #1（NexusKernel boot F11-TRANSPILER 计数切 nexus.load）经本轮复核**已在树内**（NexusKernel.java:84 已引用 nexus.load.JavaVersionTranspiler.describe()，仅存历史注释），R2-16 REQ3 该项可从遗留清单划销。
5. 【主代理｜GL 垫片遗留】R1-13 #1 GL11/GL13/GL20 垫片仍为 R2-2 领地在途事项，未消账，建议下轮排期确认状态。
