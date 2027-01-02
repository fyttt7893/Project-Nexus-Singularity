# SA-2.9 NexusMenu / GuiNexusConfig 内核分片禁用拒绝回执 —— Round 2 进度

- 代理：SA-2.9（Round 2），兑现 SA-1.10 REQUESTS 2
- 拥有文件（仅此两份改动，未触碰其他文件，未做 git 操作，未启动游戏）：
  - `src/nexus/ui/NexusMenu.java`（513 → 553 行）
  - `src/nexus/gui/GuiNexusConfig.java`（SA-2.9 段 +~115 行；文件同时被另一 Round 2 代理并行追加 AWT 真实窗口面 `main/ConfigCanvas/Robot`，见 COMPILE 备注）
- JDK：`/home/z/my-project/tools/jdk21`

## STATUS

DONE（任务给定 javac 命令 **EXIT=0**（并行改动合入前后各验一次）；纯 JVM 冒烟 **60/60 PASS × 3**（headless，含 4 张 PNG 无头渲染））

## 前置核查（要求 1：两文件的 mixin 禁用入口）

| 入口 | 位置 | 改前行为 | 问题 |
|---|---|---|---|
| 菜单命令 `mixin disable <modId> <config>` | `NexusMenu.mixinCommand` → 直接 `ConflictResolver.disableMixin` + 回 "DISABLED (persisted)" | 对内核分片名照常落盘并回执成功 | 落盘条目被 SA-1.10 门禁忽略并在下次 analyze 对账清除——**回执撒谎**（用户以为禁用生效） |
| 菜单 `mixin list` 状态标签 | `NexusMenu.mixinList` → `ConflictResolver.mixinDisabled` 直查持久化表 | 残留毒化条目会把内核分片标成 `[DISABLED]` | 同上，与门禁实际语义（恒放行）不符 |
| GUI 复选框 | `GuiNexusConfig.buildMixinConflictsTab` → `CheckboxWidget` 回调 `setMixinEnabled(modId, cfg, false)` → 反射 `disableMixin` | 对内核分片名照常落盘 | 同菜单；且 `CheckboxWidget` 无置灰态（文件不归本任务所有） |
| 判定面 | `MixinConflictGuard.isKernelShard(String)`（SA-1.10 新增，public static）：五精确名 + `nexus-title-<profile>.mixins.json` 模式，trim 后资源根级名称精确比较 | — | 作为单一权威判定面复用，GUI 侧经反射桥调用（保持 GUI 包零依赖独立编译不变量） |

实际运行时内核 jar 不经 mods/ 扫描、SA-1.10 又把第三方同名声明排除出矩阵，故内核分片目前**不会**出现在 Mixin Conflicts 页/矩阵；本任务是纵深防御 + 回执诚实（任何把内核名送进禁用入口的路径——命令面 / RCON / 复选框回调 / 未来矩阵变化——均被拒绝）。

## CHANGES

### `NexusMenu.java`
1. **新公开入口 `mixinDisable(String modId, String configName)`**（纯 JVM 可调用，无 AWT）：`MixinConflictGuard.isKernelShard(configName)` → 单行 `NexusLogger.warn("[MIXIN-GUARD] kernel shard <name> cannot be disabled (GUI red-line surface)")`，**不调用 disableMixin（不落盘 = 持久化状态天然回滚）**，回执 `REFUSED: kernel shard '<name>' cannot be disabled (GUI red-line surface; nothing persisted, shard stays registered)`；非内核名走原有 disableMixin + refreshDisabled + "DISABLED (persisted)"。
2. `mixinCommand` 的 `disable` 分支改走 `mixinDisable`（`enable` 分支不变：enable 等价清除毒化条目，放行）。
3. `mixinList`：内核分片租户状态标签改为 ` [KERNEL-SHARD: locked]`（不再按持久化表标 `[DISABLED]`）；尾注追加 "kernel shards are locked and cannot be disabled"。
4. `help()` 追加一行 "(kernel shards nexus*.mixins.json are locked: mixin disable refuses them)"；类注释命令清单同步。
5. 包内常量 `MIXIN_GUARD_PREFIX/SUFFIX`（与 GuiNexusConfig 同文案，脚本 grep 面）。

### `GuiNexusConfig.java`
1. **`isKernelShard(String)`**（static，包内）：反射桥调 `MixinConflictGuard.isKernelShard`（新增 `ReflectionBridge.call(String method, String a)` 单参重载）；Guard 不可加载/方法缺席时退 **`fallbackKernelShard`**（五精确名 `KERNEL_SHARD_FALLBACK_NAMES` + `nexus-title-<profile>.mixins.json` 模式，与 Guard 同语义；fail-closed：红线面宁可多拒）。
2. **`setMixinEnabled` 改返回 boolean**：`enable=false && isKernelShard` → 单行 `[MIXIN-GUARD]` 日志、不调用 disableMixin、返回 false（供调用方回滚 UI）；其余路径不变（真实生效返回 true，反射不可用 false）。
3. **`buildMixinConflictsTab`**：内核分片租户**不渲染复选框**，改渲染置灰只读行 `[locked] <modId> :: <config> — 内核分片，不可禁用（GUI 红线面）`（COLOR_MUTE；CheckboxWidget 无置灰态且不归本任务所有）；页头新增第三行 "内核分片 nexus*.mixins.json 为 GUI 红线面 · 不可禁用（显示为置灰 [locked] 行）"，TextPanel 高 30→44、ScrollList y+34/h140 → y+48/h126（底边 202 不变，开关区 y=206 不变）。
4. 类注释第 4 条补充 SA-2.9 红线说明。
5. 未采用 "AWT 弹窗" 形态：本 GUI 是无头渲染面（BufferedImage→PNG），`JOptionPane` 在 headless 下抛 HeadlessException；置灰行 + 单行守卫日志是诚实实现。

## COMPILE

- 任务给定命令（原样）：
  `cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa2_9_classes src/nexus/ui/NexusMenu.java src/nexus/gui/GuiNexusConfig.java`
  → **EXIT=0**（NexusMenu$1/$2 + GUI 包 12 个 class 产出）。
- GUI 包零依赖独立编译不变量：`javac -sourcepath src src/nexus/gui/GuiNexusConfig.java`（**无** `-cp lib/*`）→ **EXIT=0**（反射桥策略未破坏）。
- **并行改动备注**：`GuiNexusConfig.java` 在本任务编译后被另一 Round 2 代理并行追加了 AWT 真实窗口面（`main` / `ConfigCanvas` / `captureWithRobot` / `nonblankRatio` / `writeSummary` / `sleepQuietly`，mtime 05:58:09）。已核对 SA-2.9 全部段落完整未被覆盖，并对**合入后**的文件状态重跑同命令 → **EXIT=0**（输出 /tmp/sa2_9_classes_v2）。`git diff --stat` 对该文件显示的 +528 行绝大部分为该并行代理及更早轮次的未提交工作，SA-2.9 自身增量约 +115 行。

## SMOKE

- 临时冒烟源（仓库外）：`/home/z/sa2_9_run/nexus/gui/Sa2_9SmokeMain.java` + `/home/z/sa2_9_run/nexus/mixin/Sa2_9MatrixProbe.java`（包内 helper：向 Guard 矩阵注入合成多租户目标 `sa29.Synthetic <- [nexus:nexus-title-obf.mixins.json, sa29third:sa29-third.mixins.json]`，使 GUI 真实走到 locked 行分支）。
- 运行：`java -Djava.awt.headless=true -cp "/home/z/sa2_9_run/classes:/tmp/sa2_9_classes:build/classes:lib/*" nexus.gui.Sa2_9SmokeMain`（home 指向临时目录，`ConflictResolver.init`/`NexusLogger.init` 指向临时目录；无游戏、无 git）。
- 结果：**SA-2.9 SMOKE PASS 60/60**（×2 对本任务编译产物；合入并行改动后再跑 **60/60 PASS**）。关键实证：
  - 菜单：6 个内核名（五精确名 + `nexus-title-futureprofile.mixins.json` 模式）+ 带空白变体全部 `REFUSED`，`ConflictResolver.mixinDisabled=false`，`persistedSnapshot` 为空、`config/nexus-conflicts.json` 未创建；每次尝试恰一行日志：
    `[WARN] [NexusLoader] [MIXIN-GUARD] kernel shard nexus-title-obf.mixins.json cannot be disabled (GUI red-line surface)`
  - 对照组：`mixin disable sa29third sa29-third.mixins.json` 照常 "DISABLED (persisted)" + 文件写入 + `mixinDisabled=true`（守卫有选择性）。
  - GUI：`isKernelShard` 与 `fallbackKernelShard` 对 6 内核名 true、对 `foo.mixins.json` / `nexus-foo.mixins.json`（第三方前缀名）/ `mods/x/nexus-title-obf.mixins.json`（带路径）/ `nexus-title-.mixins.json` / `nexus-title-obf.json` / "" / null 均 false；`setMixinEnabled(nexus, <kernel>, false)` 返回 false 且不落盘；`enable=true` 清除直接毒化的条目；第三方禁用/启用照常。
  - 菜单 `mixin list`：`nexus:nexus-title-obf.mixins.json(1000) [KERNEL-SHARD: locked]`，残留毒化条目不渲染为 `[DISABLED]`。
  - headless `build()`：tab 3 恰 1 行 `[locked] nexus :: nexus-title-obf.mixins.json …`、仅第三方保留复选框、无内核分片复选框；`renderEachTab` 4 张 PNG 落盘（含 `/tmp/sa2_9_gui*/nexus-f3-mixin-conflicts.png`，30 KB）。
  - 日志中出现的 `MIXIN-DISABLED(persisted): nexus :: nexus-title-obf.mixins.json` 为冒烟**刻意绕过菜单/GUI 直调 `ConflictResolver.disableMixin` 制造毒化条目**（T7/T9），非守卫入口产生。

## REQUESTS

1. **`CheckboxWidget` 无置灰/只读态（归属 CheckboxWidget.java 属主）**：若希望内核分片仍显示复选框但置灰不可点，建议给 `CheckboxWidget` 增加 `enabled` 字段（`hitTest`/`onMouseClick` 早退 + 边框/文字用 mute 色），届时 GuiNexusConfig 可把 `[locked]` 文本行换回置灰复选框。
2. **`ConflictResolver.mixinDisabled` 无内核早退（归属 ConflictResolver 属主）**：直查持久化表，残留毒化条目经该 API 仍读作 "disabled"（本任务已在菜单列表侧覆盖标签；GUI 的 `mixinDisabled()` 仅用于 `MixinTenant.disabled`，而内核分片不再渲染复选框，用户不可见）。建议该方法对 `MixinConflictGuard.isKernelShard(configName)` 早退 false，或调用方统一改用 `MixinConflictGuard.isDisabled`（SA-1.10 已有早退）。
3. **GUI 真实窗口面的状态栏接线（归属并行追加 `ConfigCanvas` 的代理）**：新 `ConfigCanvas` 携带 `Consumer<String> status`；若提供公开 hook，建议在点击 `[locked]` 行时经状态栏显示 "内核分片不可禁用（GUI 红线面）"（即任务所述"选择后弹提示"的非模态形态）。
4. **`MixinSupport.addConfig` javadoc 过时语句（SA-1.10 REQUESTS 1，仍开放）**：菜单侧回执已由本任务对齐；该 javadoc 的 "内核分片的菜单禁用由此生效" 仍需 MixinSupport 属主改述。
5. **冒烟矩阵注入依赖 `register()` 对内核命名空间放行（提请知悉）**：`MixinConflictGuard.register` 仅拦第三方同名声明，`modId=nexus` 的内核名可入矩阵——这是 SA-1.10 的既定语义（内核自身注册点），本任务未改。
