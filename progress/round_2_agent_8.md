# SA-2.8 DropIn 装载路径接线（SA-1.9 REQUESTS 兑现）—— Round 2 进度

- 代理：SA-2.8（Round 2）
- 拥有文件：`src/nexus/load/NexusClassLoader.java`、`src/nexus/load/DropInSandbox.java`（仅此两文件，无 git 操作，未启动游戏）
- JDK：`/home/z/my-project/tools/jdk21`

## STATUS

DONE（编译 EXIT=0；fixture-dropin.jar 纯 JVM 冒烟 18/18 PASS，`SMOKE-ALL-PASS`；非 drop-in 对照舱行为分毫不变）

## 前置核查（要求 1）

通读两文件后确认 Round 1 SA-1.9 的三个策略 API（`sandboxUrls` / `gateBayDefine` / `unloadBay`）在 `src/` 内**零调用点**（纯策略悬空），本轮接线使其在 `NexusClassLoader` 装载路径上真实生效：

- 定义路径收敛面：P1（loadClass 子优先）/ P2（父链 CNFE 后第二路径）的全部 `defineClass` 都汇聚在 `defineThroughPipeline`——闸门只需接这一处即覆盖 P1/P2；P3（findClass 裸定义回退）与 P4（defineGenerated 引擎垫片）保持既有 `isVanillaSlot` 守卫（见 CHANGES 取舍）。
- `unloadBay(ClassLoader, String)` 对 `NexusClassLoader` 舱会回调其 `unload()`——若 `unload()` 反向直接调用 `unloadBay` 将无限互相递归，必须抽不递归子集（见 CHANGES ③）。

## CHANGES

### ① URL 序接线（NexusClassLoader 构造器，SA-1.9 REQUESTS #1 前半）
- 5 参构造器 `super(name, dropInSandbox ? DropInSandbox.sandboxUrls(jar, extraJars) : toUrls(jar, extraJars), parent)`：drop-in 舱 URL 序由策略源 `sandboxUrls` 构造（modJar 首位、extras 在后；modJar URL 失败返回空序、绝不以 extras 充数）。非 drop-in 路径仍走私有 `toUrls`，一字不变（`toUrls` 本身未动）。

### ② 舱内 define 唯一闸门（defineThroughPipeline，SA-1.9 REQUESTS #1 后半）
- `defineThroughPipeline` 入口（findLoadedClass 校验后、JavaVersionTranspiler/ExitGuard 之前）插入 `DropInSandbox.gateBayDefine(dropInSandbox, name, bytes, getName())`：拒绝（返回 null）→ 抛带诊断的 CNFE（替换类不得遮蔽宿主真类）；白名单槽位 → 强制经 `MixinSupport.transform` 管线；非 drop-in 舱 / 非 net.minecraft 槽位 → 原字节码直通（零行为变化）。P1/P2 的全部 define（含 FinalSuperclassBreaker / CastShim 重试，均以 gated 字节为基）不再可能绕过本闸门。
- P1/P2 前置谓词同步升级：`isVanillaSlot` → `isParentDelegated`（= isVanillaSlot 且不在白名单）。**白名单默认空集 → 真值表逐字等价**（drop-in / 非 drop-in 两侧均零行为变化）；未来白名单放行的槽位将由 P1/P2 放行到闸门、强制 Mixin 管线（此前即便登记白名单也会被 P1/P2 先行重定向，白名单形同死代码）。
- 取舍（刻意不动）：P3 `findClass`（URLClassLoader 裸定义回退面）与 P4 `defineGenerated`（引擎垫片注册面）保持 `isVanillaSlot`——白名单槽位的合法 define 只能走 `defineThroughPipeline`（有闸门），裸定义与引擎垫片面对 net.minecraft.** 恒封死（防 T3-L 跨界类型分裂回归）。注释均已标明 SA-2.8 取舍。

### ③ unload 接线（SA-1.9 REQUESTS #3）
- `NexusClassLoader.unload()`：`closed=true` 后、EventBus 反注册前，对 drop-in 舱调用 `DropInSandbox.releaseBayState(getName())`（证据台账清算 + Mixin 跳过留痕按舱清理；先于 `close()`，关舱后 jar 条目不可读）。反注册（EventBus + Forge/NeoForge 四面总线）与 `close()` 由 unload() 既有卸载序承担——即完整 unloadBay 语义。非 drop-in 舱零调用。
- `DropInSandbox` 新增兼容重载 `releaseBayState(String bayName)`（public static，永不抛出）：从 `unloadBay` 抽出的"舱状态清算子集"（不含加载器卸载动作），**防 unload() ↔ unloadBay 互相递归**；`unloadBay` 重构为先调 `releaseBayState` 再走加载器卸载兜底（原步骤 3 并入，仅留痕清理时序提前，无功能影响）。既有公有 API 全部保留（`unloadBay` 签名/语义不变）。
- 已知无害边角：经 `unloadBay` 卸 drop-in 舱时 `releaseBayState` 会被调用两次（unloadBay 一次 + unload() 内一次），第二次仅多一行 `无证据台账` INFO，幂等无副作用。

### 其他
- 两文件类级 javadoc 增补「SA-2.8 装载路径接线」摘要；`SANDBOX-REDIRECT` / `SANDBOX-SHADOW` 日志文本逐字未改（下游 grep 兼容）。
- 禁令遵守：零手写 ASM 改 net/minecraft 类、零 git 操作、未启动游戏。

## COMPILE

```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa2_8_classes \
  src/nexus/load/NexusClassLoader.java src/nexus/load/DropInSandbox.java
```
- 结果：**EXIT=0**（仅 deprecated/unchecked 提示，无 error）。
- 回归编译（调用方不破）：`NexusKernel.java` / `ClientHarness.java` / `EngineSelfTest.java` 同参编译 → **EXIT=0**（本改动纯增量，唯一新符号 `releaseBayState`，既有签名零变更）。

## SMOKE（纯 JVM，不启动游戏；源码 `/home/z/sa28-smoke/Sa28Smoke.java`）

运行：`java -cp "/tmp/sa2_8_classes:lib/*:/home/z/sa28-smoke" Sa28Smoke`（cwd=仓库根）→ **`SMOKE-ALL-PASS`，passed=18 failed=0，RUN_EXIT=0**。

覆盖（fixture=`dist/fixtures/fixture-dropin.jar`：替换类 `net/minecraft/server/MinecraftServer` + 附加类 `net/example/dropin/DropInAdditive`）：

| 组 | 断言 | 结果 |
|---|---|---|
| A URL 序 | A1 `new NexusClassLoader("smoke", fixture, null, true)` urls[0]==modJar；A2 带 extra 时 modJar 首位 + extra 在后；A3 `auditUrlOrder` PASS | 3/3 PASS（日志实证 `[DROPIN] URL-ORDER: modJar 在首位`） |
| B 替换类 | B1 条目舱内可见（findResource 命中）；B2 `loadClass` 抛 CNFE（舱内永不 define，`SANDBOX-REDIRECT` 留痕）；B3 宿主命名空间不受影响；B4 `gateBayDefine` 对白名单外槽位返回 null；B5 裁决三态一致 | 5/5 PASS |
| C 附加类 | C1 定义在舱内；C2 `id()=dropin-additive-ok`；C3 不泄漏宿主 | 3/3 PASS |
| D unload | D1 证据台账采集 1 条（MinecraftServer）；D2 unload 后 isClosed；D3 台账被清算（`[DROPIN] UNLOAD: 舱 smoke 证据清算 1 条`，releaseBayState 接线实证） | 3/3 PASS |
| E 非 dropin 对照 | E1 `new NexusClassLoader("ctl", fixture, null)` 替换类仍子优先 define（gate 直通，行为不变）；E2 附加类正常；E3 unload 关舱；E4 宿主不受污染 | 4/4 PASS |

## REQUESTS

1. **裁决调用点接线（SA-1.9 REQUESTS #2 仍未消费，非本任务范围）**：drop-in 舱探测收尾处可把旧 3 参 `sandboxedOutcome(...)` 换成 `sandboxedOutcome(..., bayName)`，使 SANDBOXED 自动携带证据台账（旧签名兼容，不接线不回归）。建议由 `runProbes` / `ClientHarness` 所有者承接。
2. **白名单治理提醒（SA-1.9 REQUESTS #4 延续）**：`VANILLA_BAY_DEFINE_WHITELIST` 仍为空集；本轮后 P1/P2 → 闸门链路已通，未来登记白名单即自动强制 Mixin 管线。注意：白名单槽位的 gate 产物还会再经管线内 `MixinConflictGuard.safeTransform`（`MixinSupport.transform` 对非 TRANSFORM_TARGETS 类直通）——若放行名恰为 mixin 目标类需届时评估二次织入。
3. **`com.mojang.*` 替换面边界（未变）**：谓词只覆盖 `net.minecraft.*`，`src/nexus/scan/` 独占限制，仍移交主代理。
