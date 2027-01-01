# Round 8 SA-8.14 进度（R8-14/15 合并：worldedit@24w06a IllegalState + fixture 版本门控）

- 任务：① worldedit-bukkit@24w06a IllegalStateException host 版本分支修复；② fixture-autocontent cherry_log（1.20+ 内容）按 host 版本门控（1.16.5 预期 SKIP 而非 FAILED）；③ R03 1.16.5 RCON nexus-verify 空响应勘验（HostCommandBridge 1.16.5 分支）。
- 纪律：不跑 git / 真实游戏 / build.sh / 干扰混沌；只改门控逻辑与 1.16.5 分支；编译验证。
- 状态：进行中。

## 日志
- 15:28Z 开工。读 round8_dispatch_plan.md R8-14/R8-15 行完毕，建本进度文件。
- 勘验（只读归档）：
  - ① R02 栈（round_2/nexus-loader.log:3604/3611）：`WorldEditPlugin.<clinit>:112 <- IllegalStateException: `（空消息假象）
    经 javap 反汇编 worldedit-bukkit-7.2.20.jar 定链：`<clinit> → PaperLib.getMinecraftVersion() < 13 → ISE`；
    `PaperLib → Environment` 构造器以 `\(MC: (\d)\.(\d+)...` 正则解析 `Bukkit.getVersion()`；R01 返回
    "NexusLoader (MC: 1.21.1)" 可解析（21≥13 LOADED）；R02 返回 "(MC: 24w06a)" 快照形态不匹配 →
    minecraftVersion=0 → 0<13 → ISE（消息以 \n 开头，被 EntrypointDiagnostics 首行截断显示为空）。
  - ② R03（1.16.5）：fixture-autocontent ISOLATED_PROBED `[AUTO-CONTENT-INJECT-FAILED for cherry_log]`
    ——ContentInjector 在 1.16.5 上 `BlockBehaviour$Properties factory unresolvable`（注入目标面不可用）；
    cherry_log 原生 1.19.4+，1.16.5/1.18.2 宿主天然缺失 → 版本门控缺失。
  - ③ R03 rcon.log：`nexus-verify` / `chunky` / `serverredirect` 均 `(empty response)`；run.out:4490+
    [NexusVerify] 11×OK 全在 STDOUT fallback —— ConsoleSenderImpl.sendMessage 的现代面
    `Component.literal`（1.19+ API）在 1.16.5 无映射 → null → System.out.println → RCON 面不可见。
    1.16.5 等价面（mappings 实证）：`Component.nullToEmpty(String)->a` + `CommandSourceStack.sendMessage(Component,UUID)->a`。
- 实施（5 处）：
  1. BukkitKernel.getVersion 快照→目标发布版翻译（24w06a→1.20.5 等，未知快照保守保持原值）；
  2. HostCommandBridge.ConsoleSenderImpl.sendMessage 增 1.16.5/1.18.2 legacy 分支；
  3. EntrypointDiagnostics 消息剥前导换行（WorldEdit ISE 空消息假象修复，仅显示面）；
  4. ContentProbe 按宿主版本门控（<1.19.4 → AUTO-CONTENT SKIP 而非 throw；fixture 生成段逻辑，jar 归 build.sh）；
  5. verify_round.py 脚本侧同门控（读 host.txt；AUTO-CONTENT 注入失败 + 宿主 < 1.19.4 → EXPECTED-SKIP 记 LOADED）。
- 状态：完成（三项实施 + 编译/单测/脚本门控回归全过）。

## 实施明细
1. `src/nexus/bukkit/BukkitKernel.java`：`getVersion()` 经 `snapshotToRelease()` 报告版本串——
   快照宿主映射目标发布版（保守序列表：23w31-35→1.20.2、23w41-45→1.20.3、23w51/24w03-14→1.20.5、
   24w18-21→1.21、24w33-40→1.21.2、24w44-45→1.21.4；未知快照原值返回，不猜测）；首次翻译打 INFO。
2. `src/nexus/bukkit/HostCommandBridge.java`：`ConsoleSenderImpl.sendMessage` 增 legacy 分支——
   modern 面（Component.literal+sendSystemMessage，1.19+）null 时走
   `new TextComponent(String)`（1.16.5 obf oe 构造器实证）+ `CommandSource.sendMessage(Component,UUID)`
   （接口 da.a(nr,UUID)，db→dd→da 层级；1.18.2 同面）——RCON 响应面恢复。
3. `src/nexus/bukkit/EntrypointDiagnostics.java`：消息剥前导换行 + 跳纯符号 banner 行，
   取首条有实义行（WorldEdit ISE 空消息假象 → 真实原因句可见）。
4. `fixtures/src/.../ContentProbe.java`（fixture 生成段门控逻辑；jar 归 build.sh，未重建）：
   宿主 < `nexus.content.minHost`（默认 1.19.4，cherry_log 原生下限）→ 返回
   `AUTO-CONTENT SKIP: ...`（NEXUS_LOADED 语义）而非 throw missing content；≥1.19.4 及快照不门控。
5. `scripts/verify_round.py`：读 `results/round_N/host.txt`；fixture-autocontent +
   AUTO-CONTENT-INJECT-FAILED/missing content 诊断 + 宿主 < 1.19.4 → 记 LOADED，
   verdict 列附单 token 标注 `[EXPECTED-SKIP:content-floor-1.19.4>host-X]`
   （保 chaos_monitor.RE_SLOT 7-token 契约）。

## 验证（编译 + 干跑单测 + 脚本回归；未跑游戏/build.sh）
- 全树内核编译 7782 文件 OK（JDK21；期间两次撞兄弟代理 mid-edit 竞态，重试通过）；
  fixture ContentProbe 编译 OK；dist/fixtures jar 未动（mtime 15:24 不变）。
- 单测 `nexus.bukkit.R814GateTest`（/home/z/r814_test，repo 外）ALL OK：
  snapshotToRelease 18 例全过（24w06a→1.20.5、未知快照原值、发布版透传）；
  probe 门控 1.16.5/1.18.2→SKIP、1.21.1→不门控；
  1.16.5 真实 server jar+官方映射：modern literal/sendSystemMessage=null（根因复证）、
  legacy TextComponent=oe + da.a(nr,UUID) 可解析、`new TextComponent("...")` 实构成功；
  1.21.1（bundler 解包）modern literal=wz.b / sendSystemMessage=et.a 可解析（对照组）。
- PaperLib Environment 正则仿真：`(MC: 24w06a)` 不匹配→ISE（R02 根因复证）；
  `(MC: 1.20.5)`（新）→ minor=20≥13 → `<clinit>` PASS——worldedit×2@24w06a 修复路径实证。
- EntrypointDiagnostics 单测：同形 WorldEdit ISE → `IllegalStateException: ** This
  Minecraft version (%s) is not supported...`（原为空串）。
- verify_round 隔离回归（/home/z/r814_vtest，不触归档）：R01/R02 零漂移（8/35/30、8/29/36）；
  R03 fixture 槽 FAILED→LOADED（`ISOLATED_PROBED[EXPECTED-SKIP:...host-1.16.5]`），
  口径 8/36/29/73（F+L+X=T 恒等）。gate_literals --check OK。

## 后续建议
- fixture-autocontent.jar 待下次 build.sh 重建后 probe 侧门控生效（脚本侧门控先行兜底）。
- 真实轮次验证点：24w06a 轮 worldedit×2 预期 LOADED；1.16.5 轮 nexus-verify/chunky/
  serverredirect RCON 响应非空；fixture@1.16.5 记 LOADED[EXPECTED-SKIP]。
- 快照→发布版表仅收录已证序列，未来新快照宿主需补表（未知快照按原值真实失败）。
