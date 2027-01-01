# Round 2 Agent 10 (SA-2.10) — R2-10 MixinConflictHandler 会话内执行面接线（R1-10 REQUESTS 落地）

STATUS: DONE

## 任务
1. 落地 R1-10 REQUESTS（名下范围内）；涉及 MixinSupport/NexusMixinService（SA-2.1 独占）的写 REQUESTS。
2. 自检面：MixinConflictHandler.selfTest()（纯 JVM：auto 保留首个+败方记录 / strict 异常消息含双方与目标 / user 交互通道占位 / 内建优先序）；/tmp 临时 main 跑 selfTest，输出贴本文件。
3. 策略属性：-Dnexus.mixin.conflict 非法值回退 auto + warn 日志（一次）。
4. 编译验证（指定 javac 命令）。

## 分析（执行面缺口定位）
- R1-10 REQ1（会话内跳过织入）：查询面在我名下（Guard.isDisabled 已有，缺 configName-only 查询与会话败方面），接线面（配置注册/PREPARE 钩子）在 MixinSupport/NexusMixinService = SA-2.1 独占 → 我补查询 API + 写 REQUEST（见下）。时序约束：NexusKernel 中 MixinSupport.boot()（L111，先）与 Guard.collect/analyze（L149-155，后）的次序决定注册时查询首轮必看到陈旧态 → REQUEST 指明 PREPARE/apply 期检查或调序。
- 会话内策略属性读取时机：policy() 保持现场读取（无类初始化缓存）为契约并入 selfTest；零冲突分析补单行状态行（原先 guardConflicts 为空时完全沉默）+ 策略来源标注。
- 持久化禁用表重装场景清理（名下落地，Guard.analyze 首步对账）：
  a. 配置级键（disableMixin 写入 `MIXIN_TARGET|mixin:<configName>|<modId>`）：主体 (modId,configName) 不在当前扫描 → enableMixin 清除 + RESULT 日志；
  b. 目标级键（resolve 写入 `MIXIN_TARGET|mixin:<target>|<parties>`）：无按指纹删除 API → isDisabled 精化判定（仅当决策的【其他】当事 mod 仍有任一在当前扫描时才禁用——败方成唯一幸存者即解禁）；全离场陈旧键计数 + 单次聚合 warn + REQUEST 要 prune API。
  契约：清理在启动对账时发生（卸载后至少启动一次即清除；卸载与重装之间未启动则旧决策保留——auto 幂等仲裁语义所需）。

## 改动清单

### src/nexus/mixin/MixinConflictGuard.java（848 → ~1050 行）
- `analyze()` 首步接线 `pruneStaleDisables()`（先于一切 isDisabled 消费）。
- 新增 `pruneStaleDisables()`（public）：持久化禁用表与当前扫描对账。配置级键（识别面：xName 以 .json 结尾 或 decidedBy∈{user-menu, reconcile-auto}）主体不在扫描 → enableMixin 清除 + `MIXIN-DISABLE-PRUNED(stale)` RESULT 行；目标级键全当事方离场 → 计数 + 单次聚合 warn（不可删，REQUEST 已提）；pruned>0 时 refreshDisabled。幂等；纯 JVM（ConflictResolver 未 init）persist 自动跳过。
- `isDisabled()` 目标级分支：改调 `disabledByTargetDecision()`（新 private）替代盲信 `ConflictResolver.mixinDisabledByTarget`——目标级禁用决策仅当【其他】当事 mod 至少一个仍在当前扫描时生效（严格子集收紧：仅解除对手方全离场场景，其余语义不变）。重装场景：对手卸载后败方唯一幸存者自动解禁。
- 新增 `isDisabledConfig(String configName)`（public，插件/注册钩子按配置名单查；未知名 false 放行）。
- `registeredModIds()/registeredConfigKeys()`（private）：BY_NAME ∪ MATRIX 并集（BY_NAME 同名配置遮蔽防御）。
- 注册面收拢：parseConfig 的 BY_NAME+MATRIX 登记块提取为包内 `register(MixinConfig)`（与 selfTest 合成注册共用）；包内 `resetMatrixForSelfTest()`（纯 JVM 自检隔离，生产禁用）。
- describeMap 新增 `staleDisabledPruned` / `staleTargetDecisions` 键；类注释补第 5 层防线说明。
- 既有公共签名零变更（NexusMenu 反射桥 / GuiNexusConfig / V4SelfTest / NexusKernel 兼容不变）。

### src/nexus/mixin/MixinConflictHandler.java（418 → ~745 行）
- `sessionLosers()`（public）：本会话 auto 仲裁败方面（modId::configName，排序），供 SA-2.1 注册/PREPARE 钩子决定同会话跳过织入；记账面，实时生效判定以 Guard.isDisabled 为准（含菜单 enable 回滚）。
- AUTO 分支：败方 disableMixin 后同步记入 SESSION_DISABLED；汇总 RESULT 行补 in-session skip 查询指引。
- 读取时机可观测：reconcile 零冲突分支改为无条件单行输出 `MIXIN-RECONCILE(<policy>, <source>): 0 target+method collisions`（source=default/explicit，policySource() 新 private）；policy() 契约注释化（现场读取、无类初始化缓存）。
- describeMap 新增 `sessionDisabled` 键。
- `selfTest()`（public static String，纯 JVM，23 断言）+ 私有助手（recordCheck / syntheticConfig / selfTestCleanup）：场景 a auto 仲裁序+败方记录+会话内即时可查；b 同 priority 登记序稳定排序；c strict 异常消息含双方/目标/方法/接管提示；d user 交互通道占位（零仲裁增量、双方不禁用、移交日志可见）；e 内建优先序胜高 priority 第三方；f 策略属性现场读取即时生效 + 非法值回退 auto 单次告警 + 缺省 auto；g 重装场景清理（陈旧配置级禁用对账清除 / 目标级决策对手离场解禁、对手在场照常执行）。清场恢复属性 + enableMixin 清除合成键 + 矩阵复位；同 JVM 连续两跑均 PASS（可重复）。
- 类注释更新（会话内执行面 + REQUESTS 指针）。

## 验证
- 指定编译命令 exit=0（仅 gson jar 预存注解警告，与 R1-10 一致）：
  `/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r2a10 src/nexus/mixin/MixinConflictHandler.java src/nexus/mixin/MixinConflictGuard.java`
- selfTest 纯 JVM（/tmp/R2A10SelfTestMain.java 临时 main，不进仓库）：`SELFTEST PASS 23/23`（连跑两遍均 PASS）。
- 新表面冒烟（/tmp/R2A10Surfaces.java）：零冲突状态行（default/explicit 两形）、Handler describeMap sessionDisabled、Guard describeMap staleDisabledPruned/staleTargetDecisions、isDisabledConfig(未知)=false、sessionLosers=[] 全部符合预期。
- 自检中发现 ConflictResolver 预存缺口（详见 REQUESTS 3c）：resolve() 纯 JVM（未 init）下 RESULT 日志行 NPE（configPath==null）；条目先落 PERSISTED 后抛出，selfTest 按落库事实继续，两态皆可测。

## selfTest 输出（/tmp 临时 main：`java -cp /tmp/r2a10:lib/* R2A10SelfTestMain`，节选 RESULT/WARN 日志 + 完整报告）

```
[RESULT] MIXIN-DISABLED(persisted): stmodb :: stmodb.mixins.json
[RESULT] MIXIN-RECONCILE(auto): target=net.st.SelfTestHostA method=tickServer keep=stmoda::stmoda.mixins.json [highest priority (1500, registration order)] drop=[stmodb::stmodb.mixins.json]
[RESULT] MIXIN-RECONCILE(auto): 1 collision(s) arbitrated; losers persisted-disabled (config/nexus-conflicts.json), re-excluded next boot; in-session skip: consult MixinConflictGuard.isDisabled / isDisabledConfig / sessionLosers()
[ERROR]  MIXIN-RECONCILE(strict): target=net.st.SelfTestHostB method=stop parties=[stmodc (...1500, redirect), stmodd (...1000, overwrite)] -> boot will abort (fail-fast by user policy)
[WARN]   MIXIN-RECONCILE(user): target=net.st.SelfTestHostB ... -> awaiting user decision (console -Dnexus.menu / NexusMenu / F3 GUI / persisted config/nexus-conflicts.json)
[WARN]   MixinConflictHandler: unknown -Dnexus.mixin.conflict='bogus-<nanotime>' (expected auto|strict|user) -> defaulting to auto   ← 单次（重复读取静默，warned 0->1->1）
[RESULT] MIXIN-DISABLE-PRUNED(stale): st-gone-mod :: gone.mixins.json not in current scan (mod removed or config renamed on reinstall) -> persisted decision cleared
```

```
R2-10 MixinConflictHandler pure-JVM self-test: 23/23 checks passed (policy now=AUTO, sessionLosers=5, cleanup=done)
[PASS] a1 auto: reconcile never crashes the host
[PASS] a2 auto: collision detected (target+method)
[PASS] a3 auto: keeps first (highest priority), loser recorded
[PASS] a4 auto: winner NOT disabled
[PASS] a5 auto: loser disabled IN-SESSION (execution plane)
[PASS] a6 auto: loser visible in sessionLosers()
[PASS] b1 auto: equal priority keeps registration order
[PASS] c1 strict: throws MixinConflictException
[PASS] c2 strict: message lists both parties + target + method
[PASS] d1 user: no crash, defers decision
[PASS] d2 user: collisions listed for interactive channel
[PASS] d3 user: NO auto arbitration / no new session loser
[PASS] d4 user: NEITHER party disabled
[PASS] d5 user: handover log emitted (placeholder channel)
[PASS] e1 builtin precedence beats higher-priority third party
[PASS] e2 builtin-loser third party disabled
[PASS] f1 policy live read: strict visible immediately
[PASS] f2 invalid policy falls back to auto (single warn)  (warned 0->1->1)
[PASS] f3 unset property defaults to auto
[PASS] g1 stale disable (mod absent from scan) pruned on analyze  (hadStale=true)
[PASS] g0 target-level DISABLE_MIXIN decision seeded
[PASS] g2 sole survivor NOT suppressed by departed opponent
[PASS] g3 opponent present -> target decision still enforced
SELFTEST PASS 23/23
```

## REQUESTS
1. 【SA-2.1｜MixinSupport/NexusMixinService（round_2_agent_1）】R1-10 REQ1 接线（会话内跳过织入）：第三方 mixin 配置注册/应用面请消费我方查询 API——`MixinConflictGuard.isDisabled(modId, configName)`（实时，含菜单 enable 回滚）、`MixinConflictGuard.isDisabledConfig(configName)`（IMixinConfigPlugin 侧只有配置名上下文时用）、`MixinConflictHandler.sessionLosers()`（本会话 auto 败方记账面）。时序注意：NexusKernel 现序 MixinSupport.boot()（L111）先于 Guard.collect/analyze（L149-155），注册时查询在首轮启动必见陈旧态——建议在 PREPARE/apply 期（配置插件 shouldApplyMixin 同型钩子，内建 PresenceConfigPlugin/TitleScreenConfigPlugin 已有先例）或织入前逐配置咨询，而非仅注册时一次性判定。
2. 【ConflictResolver 归属代理｜decidedBy 标签】（沿 R1-10 REQ2）：`disableMixin` 硬编码 decidedBy="user-menu"——由调和层（reconcile auto）调用时希望标签 "reconcile-auto" 以区分来源。注：我的 pruneStaleDisables 配置级键识别已预兼容该标签（xName.endsWith(".json") 或 decidedBy∈{user-menu, reconcile-auto}），落地后无联动风险。
3. 【ConflictResolver 归属代理｜三个新增】：
   a. 按指纹删除/清理 API（如 `removeDecision(String fingerprint)` 或 `pruneMixinDecisions(Predicate)`）：目标级陈旧决策（全部当事方离场）现只能计数 + warn（isDisabled 精化已保证其无禁用效果），无法从 nexus-conflicts.json 物理清除——文件会随卸载/重装周期只增不减；
   b. 落地 a 后我可把 staleTargetDecisions 分支从"计数+warn"升级为真删除（一行接线位已留在 Guard.pruneStaleDisables 内）；
   c. 预存缺口：`resolve()` 纯 JVM（init() 未调用，selftest/测试上下文）在末行 RESULT 日志 `configPath.getFileName()` NPE（ConflictResolver.java:141）——建议守卫该日志行（configPath==null 时打印 "(unpersisted)"），条目此刻已落 PERSISTED，仅日志崩溃。
4. 【NexusKernel 归属代理（可选，沿 R1-10 REQ3）】strict 模式 MixinConflictException 目前经 agent premain 原样上抛（fail-fast 符合设计）；如需更友好的启动横幅，可在 boot 捕获单独打印（消息已含全部明细，无需拼接）。
5. 【全仓注意】R1-10 REQ4 所列预存错误（ForgeSrgRemapper translateDescToHost / NsmeBridgeFabricMember）已被归属代理修复（本轮复验 exit=0）；当前全树编译阻断点为 src/org/bukkit/persistence/PersistentDataType.java 6 个错误（final DataType 继承/泛型转换——bukkit 领地在飞中间态，与 mixin 无关，本代理未触碰）。我的两文件及全部下游 mixin 消费者（NexusKernel 非 bukkit 部分/NexusClassLoader/NexusMenu/V4SelfTest/GuiNexusConfig）受该文件连坐，非本改动引入。
