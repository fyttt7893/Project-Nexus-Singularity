# SA-1.10 MixinConflictHandler/Guard 冲突处置加固 —— Round 1 进度

- 代理：SA-1.10（Round 1）
- 拥有文件（仅此两份改动，未触碰其他文件，未做 git 操作，未跑真实游戏）：
  - `src/nexus/mixin/MixinConflictGuard.java`（1129 → 1462 行）
  - `src/nexus/mixin/MixinConflictHandler.java`（1065 → 1222 行）
- JDK：`/home/z/my-project/tools/jdk21`

## STATUS

DONE（任务给定 javac 命令 **EXIT=0**；纯 JVM selfTest **60/60 PASS × 2 + DOUBLE-RUN PASS**，48 旧 + 12 新）

## 前置核查（要求 1：isRegistrationBlocked / collect / analyze / reconcile 对内核分片的处理）

通读两文件 + 接线点（`MixinSupport.addConfig` L282 门禁、`NexusKernel` L100/131/159-175 时序、
`ConflictResolver` 持久化面、`NexusMixinService.openViaLoaders` 资源解析序）后，确认三条真实误伤路径：

| # | 路径 | 根因 | 后果 |
|---|---|---|---|
| A | **持久化键直查无白名单**：`isRegistrationBlocked("nexus-title-obf.mixins.json")` 在矩阵未知分支按 `MIXIN_TARGET|mixin:<configName>|<modId>` 直查 DISABLE_MIXIN | 菜单 `mixin disable nexus nexus-title-obf.mixins.json`、人工编辑文件、旧版本/同名遮蔽写入的条目，对内核名一律生效 | 下次 boot 内核 title 分片被 `MIXIN-SKIP` → **真实客户端菜单消失**，且唯一接管面（菜单）随之消失，不可自愈 |
| B | **第三方同名声明遮蔽矩阵键**：第三方 jar 含 `nexus-title-obf.mixins.json` → `collect → parseConfig → register` 以内核名入 `BY_NAME` | 该第三方在仲裁中败诉（另一第三方 priority 更高）→ `disableMixin(<第三方>, "nexus-title-obf.mixins.json")` 落盘 → 下次 boot 内核自身 `addConfig("nexus-title-obf.mixins.json")` 门禁查到 `BY_NAME` 第三方条目 → 判禁 | 内核分片被第三方的仲裁败诉态误伤（路径 A 的变体，来源更隐蔽） |
| C | **决策文件畸变条目 NPE**：Gson 对 `{"k": null}` / `{"k": {}}` 不报错（`ConflictResolver.init` 只兜整文件解析失败），`pruneStaleDisables` / `isRegistrationBlocked` / `disabledByTargetDecision` 直接 `d.action` | 读取面 NPE | `analyze()` 在 boot 期抛出 → 扫描链中断 |

另确认：`analyze()` / `detectCollisions()` 的当事方集合来源于矩阵，内核 jar 不经 mods/ 扫描 → 内核分片本就不在矩阵；`isNexusBuiltin` 的配置名前缀规则（`nexus-*`）只对第三方生效，未改（见 REQUESTS 3）。

## CHANGES

### `MixinConflictGuard.java`
1. **内核分片白名单常量**（R5-10 段，含中文注释"内核 title 分片是 GUI 红线面，禁用 = 菜单消失"）：
   - `public static final Set<String> KERNEL_MIXIN_CONFIGS`（nexus.mixins.json / nexus-title-obf / nexus-title-mojmap / nexus-server-obf / nexus-presence 五分片精确名）；
   - `public static boolean isKernelShard(String)`：精确名 **或** 版本化 title 命名模式 `nexus-title-<profile>.mixins.json`（未来新增分片自动入白名单；带路径同名第三方资源不在此列）。
2. **`isRegistrationBlocked` 早退**：`isKernelShard(configName)` 分支先于 `BY_NAME` 与持久化键查询（阻断路径 A/B）；仅剩的 true 分支 `kernelShardBlockedForThirdParty`：**第三方同名声明 + 内核本会话未注册该分片**（以内核为准，防止第三方借内核名把内核按宿主配置刻意不注册的分片——如混淆宿主上的 nexus-title-mojmap——拉入 transformer 会话 PREPARE 毒化）。三重保护确保内核自身注册永不误伤：无同名声明恒放行 / `Thread.holdsLock(MixinSupport.class)`（内核唯一注册点 `boot()` 为 static synchronized）恒放行 / 内核已注册（`MixinSupport.registeredConfigsSnapshot`）放行。持久化表存在内核名 DISABLE_MIXIN 条目时一行 `[MIXIN-GUARD] ... IGNORED` WARN（每名一次）。
3. **`isDisabled` / `isDisabledConfig` 内核早退**：内核名恒 false（analyze/detectCollisions/菜单/GUI/配置插件全路径）；`mixinDisabled` 查询 try/catch（读取抛出 → 未禁用 = 放行 + 单次 WARN）；modId null 安全。
4. **第三方同名声明处置（以内核为准）**：`collect()` 遇第三方 jar 内内核名配置 → `noteKernelNameShadow` + `continue`（不解析）；`register()` 同守卫（selfTest 合成面共用）。效果：不进 `BY_NAME`/`MATRIX`（不遮蔽内核名键、不参与仲裁、不产生禁用键），一行 `[MIXIN-GUARD] third-party mod '<id>' declares mixin config '<name>' named like a kernel shard -> kernel shard wins ...`（每 modId::configName 一行），名字进 `KERNEL_NAME_SHADOWS` 供门禁。
5. **`safePersistedSnapshot()`**（包内）：决策文件损坏安全回退——快照读取抛任何 Throwable → 空表 + 单次 WARN（**不抛异常、全量放行**）；畸变条目（null 键/值、空 action）逐条丢弃 + 单次聚合 WARN。`pruneStaleDisables` / `isRegistrationBlocked` 矩阵未知分支 / `disabledByTargetDecision` 全部改走此面。
6. **`pruneStaleDisables` 加固**：外层 try/catch Throwable（对账失败 → 单次 WARN、计数归零返回 0，绝不阻断 analyze/boot）；新增 **内核分片毒化条目自愈**：配置级键 configName 命中白名单的 DISABLE_MIXIN 条目无论来源一律 `enableMixin` 清除 + `MIXIN-DISABLE-PRUNED(kernel-shard)` RESULT。
7. **`analyze()` 兜底**：当事方收集跳过内核分片名（register 已排除，跨层兜底）。
8. 报告面 `describeMap` 新增 `kernelShardWhitelist` / `kernelNameShadows` / `persistedDecisionsMalformed` / `persistedDecisionsReadFailed`；`resetMatrixForSelfTest` 同步复位同名声明登记面；类注释第 8 条。

### `MixinConflictHandler.java`
1. `detectCollisions`：内核分片名配置永不为仲裁当事方（跨层兜底）。
2. `reconcile` AUTO：败方若为内核分片名 → **拒绝 disableMixin** + 一行 `[MIXIN-GUARD] refusing to disable kernel shard ...`；败方落盘 `disableMixin` 全程 try/catch（持久化面异常只告警，reconcile 绝不崩溃宿主）。
3. `isNexusBuiltin`：内核分片名恒 true（`-Dnexus.mixin.builtinPrefixes` 覆盖亦不能把内核分片降为第三方）。
4. 类注释 R5-10 段 + auto 仲裁序描述更新。
5. **selfTest 48 → 60 断言**（新增 ks1-ks12）：白名单覆盖/模式边界、毒化条目不阻断注册与禁用判定、门禁 WARN、对账自愈 + RESULT、第三方同名排除出矩阵 + `[MIXIN-GUARD]`、同名第三方注册被门禁阻断、真实内核分片恒放行、`isNexusBuiltin` 内核名、describeMap 面、非内核名持久化禁用无回归、畸变条目（反射注入 PERSISTED：null 值 + 空 action）安全回退不抛且对账不触碰；清场补 ks-poison/ks-valid；报告头改 R5-10。

## COMPILE

- **任务给定命令**（原样）：
  `cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_10_classes src/nexus/mixin/MixinConflictGuard.java src/nexus/mixin/MixinConflictHandler.java`
  → **EXIT=0**（两 class 均产出；`-sourcepath` 隐式编译的闭包含 MixinSupport / NexusMixinService / ConflictResolver 等全部通过）。
  - 备注：中途一次同命令 EXIT=1，错误全部位于其他代理正在编辑的 `src/nexus/translate/ForgeSrgRemapper.java` / `nsme/NsmeTopPatternResolver.java`（mtime 秒级新鲜、`warnGapOnce`/`install()` 等符号缺失），与本任务两文件无关；待其收敛后复跑即 EXIT=0。期间用"镜像 sourcepath + dist fat jar 兜依赖"隔离验证本任务两文件零错误（class 产出）。
- 下游直连消费者（NexusMenu / GuiNexusConfig / MixinSupport / HostBridge / EntrypointInvoker）随闭包编译通过；尝试把 NexusKernel 一并编译时错误全部落在 `src/org/bukkit/**` 旧 stub（`Sound.java` 语法级），预存问题、与本改动无关（新增面纯叠加，既有公开签名零变更）。
- **纯 JVM selfTest**（/tmp/sa1_10_run/R5A10SelfTestMain.java 临时 main，同 JVM 连跑两遍）：`SELFTEST PASS 60/60` × 2 + `DOUBLE-RUN PASS`。新增断言关键实证行：
  - `[MIXIN-GUARD] kernel shard 'nexus-title-obf.mixins.json' has a persisted DISABLE_MIXIN entry -> IGNORED ...`
  - `MIXIN-DISABLE-PRUNED(kernel-shard): ks-poison :: nexus-title-obf.mixins.json ... poisoned persisted entry cleared`
  - `[MIXIN-GUARD] third-party mod 'ksthird' declares mixin config 'nexus-title-fake.mixins.json' named like a kernel shard -> kernel shard wins ...`
  - `[MIXIN-GUARD] same-name registration of kernel shard 'nexus-title-fake.mixins.json' by a third-party mod BLOCKED -> kernel shard wins ...`
  - `MixinConflictGuard: 2 malformed persisted decision entry/entries ignored (null key/decision or blank action; treated as NO decision -> affected mixin configs pass through)`
  - `[PASS] ks12 ... (filtered=true noThrow=true untouched=true pruneReturned=1)`

## REQUESTS

1. **MixinSupport.addConfig javadoc 过时语句（归属 MixinSupport 属主）**：L277-279 "内核分片的菜单禁用由此生效" 自 R5-10 起不再成立——内核分片白名单早退恒放行，菜单对内核名的 disableMixin 会被忽略（门禁 WARN）并在下次 analyze 对账清除。建议改述为"内核分片永不可禁用（GUI 红线面）"。
2. **NexusMenu `mixin disable` 回执（归属 NexusMenu 属主，可选）**：对内核分片名执行 disable 仍回 "DISABLED (persisted)"，与实际语义（忽略 + 清除）不符；建议在 `mixinCommand` 入口用 `MixinConflictGuard.isKernelShard(config)` 拒绝并提示"内核分片是 GUI 红线面，不可禁用"。GuiNexusConfig 的 Mixin Conflicts 复选框同理。
3. **`isNexusBuiltin` 配置名前缀规则（本文件，未改，提请裁定）**：`nexus-*.mixins.json` / `nexus.*` 前缀即判内建——内核分片名已由 R5-10 白名单覆盖，但任意第三方仍可通过把配置命名为 `nexus-foo.mixins.json` 在 auto 仲裁中获得"内建绝对优先"（压过其他合法第三方）。若需收紧，建议改为"仅 modId 命名空间 + 内核分片白名单"，并保留 selfTest e 场景（modId `nexus-selftest`）语义。
4. **ConflictResolver.init 对 `Error` 的兜底（归属 ConflictResolver 属主）**：整文件解析只 `catch (Exception)`；深度嵌套 JSON 的 `StackOverflowError` 仍会从 `init(home)` 抛出阻断 boot。本任务已在 Guard 读取侧补齐 Exception/畸变条目回退，`init` 侧建议 `catch (Throwable)`（或 Gson lenient 之外加深度限制）。
5. **内核自身注册时序契约（已在门禁内三重保护，提请知悉）**：`kernelShardBlockedForThirdParty` 的 true 分支依赖"内核分片注册发生于 `MixinSupport.boot()` 同步区内、且早于 mods/ 扫描"这一 NexusKernel 既有次序（L131 boot → L159 scan → L170 collect/analyze）；`Thread.holdsLock(MixinSupport.class)` + `registeredConfigsSnapshot` 两道判据保证即便次序被调整，内核自身注册也不会被同名声明误伤。若未来 MixinSupport.boot 去掉 `synchronized`，请同步评估该判据。
