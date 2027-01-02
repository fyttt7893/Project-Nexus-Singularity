# SA-1.9 DropInSandbox 沙箱语义加固 —— Round 1 进度

- 代理：SA-1.9（Round 1）
- 拥有文件：`src/nexus/load/DropInSandbox.java`（唯一改动面，未触碰其他文件，未做 git 操作）
- JDK：`/home/z/my-project/tools/jdk21`

## STATUS

DONE（编译 EXIT=0；纯逻辑冒烟自检 20+ 断言全 PASS；未跑真实游戏）

## 前置核查（要求 1）

通读 `DropInSandbox.java` 与 `NexusClassLoader.java` 后确认现状：

1. **子优先 URL 序已成立**：`NexusClassLoader.toUrls` 把 `urls[0] = jar`（modJar），extras 依次在 `1+i`，即宿主 client.jar / jarjar 附加件恒在 modJar 之后。本轮把该序显式固化为策略 API（`sandboxUrls`）并补审计面（`auditUrlOrder`），不再只靠构造器实现细节。
2. **net/minecraft 白名单外走父委派已成立**：四条 define 路径（P1 loadClass 子优先 / P2 父链 CNFE 后第二路径 / P3 findClass / P4 defineGenerated）全部经 `isVanillaSlot` 守卫，舱内永不 define，请求落宿主/父链。本轮新增 `isParentDelegated` 把该语义收口成可复用谓词，并引入显式白名单（默认空集）作为未来放行入口。

## CHANGES（全部在 DropInSandbox.java，新增逻辑均带中文注释 + `[DROPIN]` 前缀日志，永不抛出到调用方）

### A. 子优先 URL 序 / 白名单父委派
- `VANILLA_BAY_DEFINE_WHITELIST`（默认空集）：net/minecraft.** 舱内 define 的唯一显式入口；空集 = 全家族父委派，`isVanillaSlot` 不变量一字未改。
- `isVanillaBayDefineAllowed(String)`：白名单判定。
- `isParentDelegated(boolean, String)`：`isVanillaSlot && !whitelisted` → 父委派（宿主真类优先）。
- `BayDefineDecision` + `decideBayDefine(...)`：舱内 define 唯一裁决源（非沙箱放行 / 白名单外拒绝 / 白名单内放行但强制 Mixin 管线）。
- `sandboxUrls(Path modJar, Path... extras)`：构造"modJar 首位、extras 在后"的 URL 序；modJar URL 失败返回空序（绝不以 extras 充数破坏子优先首位），单个 extra 失败仅跳过。
- `auditUrlOrder(ClassLoader, String, Path)`：审计既有舱 URL 序，PASS/FAIL 留痕，不改写舱状态。
- `sameJarLocation(URL, Path)`（私有）：file URL 与 Path 的等价判定（`file:///` vs `file:/` 归一 + Path 绝对规范化），避免审计假阴。

### B. SANDBOXED 判定证据字段
- `SandboxEvidence`（不可变）：`binaryClassName` + `jarEntry`（来自哪个 jar 条目）+ `sourceJar` + `kind` + `recordedAtMillis`；`toString` 直接可读。
- `EvidenceLedger`：舱级证据台账，同类去重（首因优先）、容量有界（单舱 256）、线程安全；`cap=0` 为丢弃台账（台账不可用时的降级容器）。
- 静态台账注册表 `BAY_EVIDENCE`（舱名分区，最多 64 份，超限淘汰旧舱并留痕）。
- `noteReplacement(...)`：记一条替换类证据，每类一次 `[DROPIN] EVIDENCE` 日志。
- `collectReplacementEvidence(Path, String)`：扫 jar 全量采集（复用 `LegacyRedirectTable.scanBayJar().vanillaReplacements`）。
- `evidenceFor(String)`：舱证据快照。
- `vanillaReplacementEvidence(Path, String bayName)`：新增带舱名重载（旧签名保留）。
- `SandboxOutcome` 扩展字段：`evidence` / `firstReplacementClass` / `firstReplacementEntry`（旧 3 参构造保留）。
- `sandboxedOutcome` 新增 2 个重载（`(..., String bayName)`、`(..., List<SandboxEvidence>)`），旧 3 参签名原样保留且语义不变；判定内核抽为 `decideOutcome`（证据只随行，不改通过态语义），并落 `[DROPIN] VERDICT`（label/pass/replacementClass/jarEntry/evidenceCount/isolationHeld/diag）。

### C. 舱内 define 的 Mixin 管线
- `mixinPipelineForBayDefine(String, byte[], String)`：`MixinSupport.isActive()` 时走 `MixinSupport.transform`；未激活时原字节码直通并每舱每类留痕一次（`[DROPIN] MIXIN-SKIP`）；管线异常降级返回原字节码。
- `gateBayDefine(...)`：**舱内 define 唯一闸门**（裁决 + 管线合一）；拒绝返回 `null` 并记证据。语义：白名单槽位的 define 不再可能绕过 Mixin 注入（否则真实 TitleScreen 被沙箱副本顶替、Mixin 目标错乱）。

### D. unload() 清理
- `unloadBay(ClassLoader, String)`：① 先清算舱证据台账（关舱后 jar 条目不可读）并落 `[DROPIN] UNLOAD`（条数 + 首例证据）；② `NexusClassLoader` 实例直接复用其 `unload()`（closed → EventBus 反注册 → Forge/NeoForge 总线反注册 → close，语义不重放不漂移），非该类型按 `URLClassLoader.close()` / `AutoCloseable` / 反射 `unload()→close()` 兜底；③ Mixin 跳过留痕按舱前缀清理。全程 catch-all，不外抛。
- `resetForSelfTest()`：清空静态证据与留痕（自检/测试用）。
- 类级 javadoc 增补「SA-1.9 沙箱语义加固」四点摘要。

### 日志前缀清单（可 grep）
`[DROPIN] URL-ORDER` / `URL-ORDER-AUDIT` / `EVIDENCE` / `EVIDENCE-SUMMARY` / `EVIDENCE-LEDGER-EVICT` / `MIXIN-SKIP` / `MIXIN-PIPELINE` / `VERDICT` / `UNLOAD` / `STATE-RESET`（共 34 处 `[DROPIN]` 字面量）。既有 `SANDBOX-REDIRECT` / `SANDBOX-SHADOW` 文本逐字未改（下游 grep 兼容）。

## COMPILE

```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa1_9_classes src/nexus/load/DropInSandbox.java
```

- 结果：**EXIT=0**（仅 deprecated/unchecked 提示，无 error）。
- 产物：`/tmp/sa1_9_classes/nexus/load/DropInSandbox{,$BayDefineDecision,$EvidenceLedger,$SandboxEvidence,$SandboxOutcome}.class`
- 过程记录：编译期间曾两次被兄弟代理的在途改动阻断（`MixinConflictGuard.isKernelShard`、`ForgeSrgRemapper.warnGapOnce` 缺符号），均为他人文件、未触碰；等待其收敛后同一命令转绿。另做了一次独立验证：`-cp "lib/*:dist/nexus-loader.jar"`（不使用 sourcepath）编译我的文件 → EXIT=0，证明本文件自身无符号问题。

### 冒烟自检（纯逻辑，不跑真实游戏；`/home/z/sa19-smoke/Sa19Smoke.java`）
`SMOKE-ALL-PASS`，覆盖：modJar 首位构造 / 空序降级 / 审计 PASS+FAIL / define 三态裁决 / 父委派谓词 / 闸门拒绝与放行 / Mixin 管线未激活直通不抛 / 证据首记+去重+jar 条目 / 真实 `dist/fixtures/fixture-dropin.jar` 证据采集（实测 1 条：`net/minecraft/server/MinecraftServer`）/ 三种裁决重载（含 HOST-POLLUTED 硬失败与旧 3 参兼容）/ `unloadBay` 清算台账 + 关舱 / `resetForSelfTest` / 真实 `NexusClassLoader(dropInSandbox=true)` 舱：URL 序审计 PASS、`net.minecraft.server.MinecraftServer` 舱内 CNFE（未被 define）、`unloadBay` 后 `isClosed()==true`。

## REQUESTS（需主代理/其他文件所有者承接，我无权改）

1. **接线到 NexusClassLoader（建议）**：`NexusClassLoader.toUrls` 可改调 `DropInSandbox.sandboxUrls(...)`（或在其构造器末尾调 `DropInSandbox.auditUrlOrder(this, getName(), jar)`），并在 P1/P2 的 define 前调用 `DropInSandbox.gateBayDefine(dropInSandbox, name, bytes, getName())`，使"白名单槽位必经 Mixin 管线"成为装载路径上的硬约束（当前为策略 API，四路守卫已保证白名单外不 define）。
2. **裁决调用点接线**：`DropInSandbox.sandboxedOutcome(..., bayName)` 可在 drop-in 舱探测收尾处替换旧 3 参调用，使 SANDBOXED 自动携带证据（旧签名已兼容，不接线也不回归）。
3. **卸载接线**：`runProbes` / `BukkitKernel` 卸载路径可在 `finally` 中改调 `DropInSandbox.unloadBay(loader, bayName)`（内部即 `NexusClassLoader.unload()` + 证据清算）。
4. **白名单治理**：`VANILLA_BAY_DEFINE_WHITELIST` 目前为空集常量；若将来需放行引擎垫片，请在此单一常量处登记（自动强制 Mixin 管线），不要在各 define 路径内联放行。
5. **已知边界（未变）**：谓词只覆盖 `net.minecraft.*`，`com.mojang.*` 替换面不在本类修复面（`src/nexus/scan/` 独占限制，移交主代理）。
