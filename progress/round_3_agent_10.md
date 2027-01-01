# Round 3 Agent 10 (SA-3.10) — R3-10 Mixin 冲突调和织入侧接线（R2-10 REQUESTS 落地）

STATUS: DONE

## 任务
1. 织入跳过：MixinSupport 配置注册路径在 Mixins.addConfiguration 之前判定 Guard 禁用态，被禁配置跳过注册 + MIXIN-SKIP(<config>) 日志（时序注释：boot 次序约束）。
2. decidedBy 标签：Guard/Handler 决策记录加 decidedBy（priority|builtin|order|user）字段 + 自检断言。
3. 按指纹删除 API：Handler.removeDecisionByFingerprint(String modFingerprint)（重装清理精细面）+ 自检。
4. selfTest 扩展（目标 23+6）+ 纯 JVM 跑 selfTest 贴输出。
5. 编译验证三文件（MixinSupport / MixinConflictHandler / MixinConflictGuard）。

## 现状分析（执行前）
- MixinSupport.addConfig 是全仓唯一 Mixins.addConfiguration 入口（内核分片 boot 期注册；第三方配置当前不经此注册——SA 侧接线为 R2-10 REQUESTS 1，仍挂起）。
- boot 次序（NexusKernel）：L88 ConflictResolver.init（上一会话持久化决策装载）→ L113 MixinSupport.boot()/addConfig → L141 扫描 → L151-155 Guard.collect/analyze + Handler.reconcile。注册门禁可见面 = 上一会话持久化决策；首轮会话内 auto 败方在注册后才产生（内核分片恒为仲裁胜方——内建优先序）。
- ConflictResolver 无通用删除 API（仅 enableMixin 覆盖配置级键形；disableMixin 硬编码 decidedBy="user-menu"）→ removeDecisionByFingerprint 需反射桥。
- Guard.pruneStaleDisables 目标级陈旧分支预留一行接线位（R2-10 REQUESTS 3b）。

## 改动清单

### src/nexus/mixin/MixinSupport.java（554 → 626 行，叠加不回退 R1-1 重写）
- `addConfig`（private → 包内）：R3-10 织入跳过门禁——**在 Mixins.addConfiguration 之前**判定 `MixinConflictGuard.isRegistrationBlocked(name)`；命中即 `SKIPPED_CONFIGS.add` + 单行 `MIXIN-SKIP(<config>):` RESULT 日志后 return（绝不进入 sponge transformer 会话）。幂等账本重构：REGISTERED_CONFIGS 仅记注册成功面，SKIPPED_CONFIGS 记决策跳过面（会话内粘滞，菜单 enable 回滚下一启动生效——与 Guard 重装清理「至少启动一次即清除」契约一致）。
- **时序契约注释**（方法 javadoc 三条）：①注册即入场（会话内无配置粒度摘除面，判定必须前置）；②boot 次序 L88→L113→L141→L151-155（门禁可见 = 上一会话持久化决策；首轮会话内败方退出面在 Guard.isDisabled 消费方 + SA 侧接线）；③矩阵未知配置（内核分片）按持久化配置级键直查。
- 新增：`SKIPPED_CONFIGS` 字段、`skippedConfigs()`（public 报告面）、`registeredConfigsSnapshot()`/`resetRegistrationForSelfTest()`（包内自检专用，Guard.resetMatrixForSelfTest 同型）；boot 成功日志附 skipped 面；类注释 R3-10 段。

### src/nexus/mixin/MixinConflictGuard.java（1055 → 1122 行）
- 新增 `isRegistrationBlocked(String configName)`（public）：矩阵已知 → isDisabled 全语义（配置级 + 目标级精化）；矩阵未知（内核分片/boot 早期）→ 持久化配置级键直查（`MIXIN_TARGET|mixin:<configName>|<modId>`，action=DISABLE_MIXIN，modId 无 '|' 无 ',' 双排除防目标级键形误命中；非 .json 配置名不判定放行）。实时语义：菜单 enableMixin 回滚即刻生效。
- `pruneStaleDisables()` 目标级陈旧分支升级（R2-10 REQUESTS 3b 落地）：全当事方离场 → `MixinConflictHandler.removeDecisionByFingerprint(key)` 物理删除 + `MIXIN-DECISION-REMOVED(stale-target):` RESULT 行；删除面不可用时回退旧计数+聚合告警（warn 条件改 staleTargets > staleRemoved）。
- 新增 `lastStaleTargetRemoved` 计数；describeMap 新增 `staleTargetDecisionsRemoved` + `registrationSkipped`（MixinSupport 侧账本）；类注释第 6 层防线。
- 既有公共签名零变更（NexusMenu 反射桥 / GuiNexusConfig / V4SelfTest / NexusKernel 兼容不变）。

### src/nexus/mixin/MixinConflictHandler.java（707 → 953 行）
- 新增 `Arbitration` 结构化决策记录类（targetClass/method/opaque/keep/decidedBy/drop/decidedAt）+ `ARBITRATION_RECORDS` + `arbitrationRecords()`（public）。
- **decidedBy 标签**（R3-10 任务②）：`deriveDecidedBy(winner, runnerUp)` 与 ARBITRATION_ORDER 裁定序逐维一致——内建胜第三方=builtin、同建制 priority 高者=priority、平秩=order；auto 仲裁行尾追加 `decidedBy=<tag>`（历史子串兼容面 a3/b1/e1 断言不受影响）；user 策略移交一条一记（decidedBy=user、keep=null、drop=[]，不入 ARBITRATIONS 字串面——d 场景「零仲裁增量」语义不变）。
- 新增 `removeDecisionByFingerprint(String modFingerprint)`（public，R3-10 任务③）：精确指纹匹配（= persistedSnapshot 键），命中即删 + persist() 落盘；反射桥实现（ConflictResolver 无公开删除面——访问私有 PERSISTED/persist()，持类锁与 enableMixin/disableMixin 并发面一致；MixinSupport.gotoPhase / GuiNexusConfig 反射桥同型先例），失败 warn + 返回 0 供调用方回退；`fingerprintRemovals` 计数。
- describeMap 新增 `decisionRecords`（结构化记录摘要 ≤20 条）+ `fingerprintRemovals`。
- selfTest 扩展 23 → 38 断言：新增 db1-db5（priority/order/builtin/user 四值场景 + 域完整性）、w1-w5（门禁接线：矩阵未知持久化键跳过注册+MIXIN-SKIP 日志+两账本状态 / 菜单回滚实时翻转 / 矩阵已知败方阻断 / 胜方放行 / 未知与 null 放行）、fp1-fp2（精确删除 + 未知指纹 no-op）、h1-h3（全当事方离场目标级决策物理删除 + 标记日志 + describeMap 面）；清场扩展 MixinSupport 账本复位；类注释 R3-10 段。

## 验证
- 指定编译命令 exit=0（仅 gson jar 预存注解警告，与 R1/R2-10 一致）：
  `/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r3a10 src/nexus/mixin/MixinSupport.java src/nexus/mixin/MixinConflictHandler.java src/nexus/mixin/MixinConflictGuard.java`
- 下游消费者编译验证 exit=0：V4SelfTest / NexusMenu / GuiNexusConfig / NexusClassLoader。
- selfTest 纯 JVM（/tmp/R3A10SelfTestMain.java 临时 main，同 JVM 连跑两遍）：`SELFTEST PASS 38/38` × 2 + `DOUBLE-RUN PASS`（38 = 23 旧 + 15 新，超目标 23+6）。
- 新表面冒烟（/tmp/R3A10Surfaces.java）：isRegistrationBlocked(未知/null/非json键形)=false、removeDecisionByFingerprint(空/未命中)=0、skippedConfigs/decisionRecords/fingerprintRemovals/registrationSkipped/staleTargetDecisionsRemoved 报告键全部就位。

## selfTest 输出（/tmp 临时 main：`java -cp /tmp/r3a10:lib/* R3A10SelfTestMain`，节选 RESULT 日志 + 完整报告）

```
[RESULT] MIXIN-RECONCILE(auto): target=net.st.SelfTestHostA method=tickServer keep=stmoda::stmoda.mixins.json [highest priority (1500, registration order)] drop=[stmodb::stmodb.mixins.json] decidedBy=priority
[RESULT] MIXIN-RECONCILE(auto): target=net.st.SelfTestHostA2 method=tickServer keep=stmodh::stmodh.mixins.json [highest priority (1000, registration order)] drop=[stmodi::stmodi.mixins.json] decidedBy=order
[RESULT] MIXIN-RECONCILE(auto): target=net.st.SelfTestHostD method=tickServer keep=nexus-selftest::nexus-selftest.mixins.json [nexus built-in precedence] drop=[stmodg::stmodg.mixins.json] decidedBy=builtin
[RESULT] MIXIN-SKIP(stskip-kernel.mixins.json): conflict decision active (MixinConflictGuard.isRegistrationBlocked) — config NOT registered into transformer session; re-enable via menu/GUI then reboot
[RESULT] MIXIN-DISABLE-PRUNED(stale): st-gone-mod :: gone.mixins.json not in current scan (...) -> persisted decision cleared
[RESULT] MIXIN-DECISION-REMOVED(stale-target): MIXIN_TARGET|mixin:net.st.SelfTestHostE|stwinmod,stlivemod (all parties absent from current scan; removed by fingerprint)
```

```
R3-10 MixinConflictHandler pure-JVM self-test: 38/38 checks passed (policy now=AUTO, sessionLosers=5, cleanup=done)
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
[PASS] d5 user: handover log emitted (deferred channel)
[PASS] e1 builtin precedence beats higher-priority third party
[PASS] e2 builtin-loser third party disabled
[PASS] f1 policy live read: strict visible immediately
[PASS] f2 invalid policy falls back to auto (single warn)  (warned 0->1->1)
[PASS] f3 unset property defaults to auto
[PASS] g1 stale disable (mod absent from scan) pruned on analyze  (hadStale=true)
[PASS] g0 target-level DISABLE_MIXIN decision seeded
[PASS] g2 sole survivor NOT suppressed by departed opponent
[PASS] g3 opponent present -> target decision still enforced
[PASS] db1 decidedBy=priority on higher-priority win  (target=... keep=stmoda::stmoda.mixins.json decidedBy=priority drop=[stmodb::stmodb.mixins.json])
[PASS] db2 decidedBy=order on equal-rank tie-break  (keep=stmodh::stmodh.mixins.json decidedBy=order)
[PASS] db3 decidedBy=builtin on builtin precedence win  (keep=nexus-selftest::nexus-selftest.mixins.json decidedBy=builtin)
[PASS] db4 decidedBy=user on policy handover (keep undecided)  (keep=<user-pending> decidedBy=user)
[PASS] db5 every decision record tagged within decidedBy domain  (7 records)
[PASS] w1 blocked config NOT registered (MIXIN-SKIP logged)  (blocked=true)
[PASS] w2 menu enable rollback flips gate in real time
[PASS] w3 matrix-known auto loser blocked (isDisabled semantics)
[PASS] w4 matrix-known winner NOT blocked
[PASS] w5 unknown/null config names pass through (false)
[PASS] fp1 removeDecisionByFingerprint removes exact match  (removed=1)
[PASS] fp2 unknown fingerprint no-op (0, no side effect)
[PASS] h1 stale target-level decision REMOVED by fingerprint
[PASS] h2 removal marker logged
[PASS] h3 describeMap exposes staleTargetDecisionsRemoved  (1)
SELFTEST PASS 38/38
```

## REQUESTS
1. 【SA 侧（EntrypointInvoker / NexusMixinService 归属代理）】第三方 mixin 配置注册接线仍挂起（R2-10 REQUESTS 1）：mod 配置当前不入 Mixins 注册面（仅内核分片经 MixinSupport.addConfig）。建议第三方配置注册统一改走 `MixinSupport.addConfig`（门禁已就位：注册前 isRegistrationBlocked 判定 + MIXIN-SKIP 日志，第三方注册时机天然在 analyze 之后——mod 加载序晚于 Guard.collect/analyze，无首轮陈旧态问题）；或经 IMixinConfigPlugin.shouldApplyMixin 钩子消费 Guard.isDisabled/isDisabledConfig/sessionLosers。注意 addConfig 现为包内可见，跨包接线时提公开包装即可（一行 + 本侧签名不变）。
2. 【ConflictResolver 归属代理】三个沿开放项：(a) R2-10 REQUESTS 2（disableMixin 落盘 decidedBy="reconcile-auto" 标签）——Handler 侧已用结构化 Arbitration.decidedBy（builtin|priority|order|user）自记，ConflictResolver 条目仍 "user-menu"（Guard.pruneStaleDisables 识别面已预兼容两种标签）；(b) R2-10 REQUESTS 3c：resolve() 纯 JVM（未 init）末行 RESULT 日志 NPE（configPath==null）仍开放，selfTest g0 继续按两态处理；(c) removeDecisionByFingerprint 现经反射访问 PERSISTED/persist()——ConflictResolver 落地公开删除 API 后请通知混入侧换直调（替换位在 Handler.removeDecisionByFingerprint 一处，Guard 调用面无需变更）。
3. 【NexusKernel 归属代理（可选，沿 R1-10 REQ3 / R2-10 REQ4）】strict 模式 MixinConflictException 启动横幅仍可选（消息已含全部明细）。
4. 【全仓注意】本轮名下仅 src/nexus/mixin/** 三文件 + 本 progress；全树其余编译阻断点未复验（R2-10 REQUESTS 5 所述 bukkit PersistentDataType 中间态，与 mixin 无关）。
