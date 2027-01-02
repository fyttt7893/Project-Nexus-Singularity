# Round 7 Agent 9 — ClientHarness jarjar 装配修复（R6-4 REQUEST #1 落地）

- Task ID: R7-9
- **STATUS: DONE**
- Started/Finished: 2027-01-01 14:48–15:02 UTC
- 名下文件：src/nexus/load/ClientHarness.java（唯一改动；ClientHarness 为独立源文件，非脚本内嵌，runner 无需改）
- 纪律遵守：禁 git/真实游戏/build.sh；未动 dist/ 与任何 runner（混沌主线不受扰）；编译与验证均落 /tmp。

## 改动（R6-4 6 行 patch 落地，ClientHarness.java L69-79）

extras 收集循环后、报告装配前新增：

```java
Path home = Paths.get(System.getProperty(
        "nexus.home", Paths.get("").toAbsolutePath().toString()));
java.util.List<Path> jarJarExtras = new ArrayList<>();
JarJarExtractor.collectJarJar(modJar, home, jarJarExtras, new java.util.HashSet<>());
extras.addAll(jarJarExtras);
```

- 与 NexusKernel.buildLoader L883 同语义，同包直调免 import（含 V9.4 递归嵌套提取 + SHA 去重）。
- patch 落点选在 NexusLogger.init 之后：[JARJAR] 清单日志可入 nexus-loader.log（logger pre-init 亦安全，纯增益无行为差异）。
- #R6-4-3 nexus.home 范围裁定：**home 仅作 jarjar 提取根**（<home>/nexus-remapped/jarjar/，cwd 回退）。
  报告/nexus-loader.log 落点保持进程 cwd——dual_end L566 / modpack L752 明文依赖该契约，随 home 走会破 runner。

## 验证（单 JVM，create-1.20.1-6.0.8.jar × client-1.20.4.jar，复用 R6-4 手法）

- **编译**：全量 src（7777 文件）javac -encoding UTF-8 -nowarn -proc:none，build.sh 原版 CP（lib/*.jar 31 项）→ **exit 0**。
- **T2 对照（dist 旧 jar，未打 patch）**：`NCDFE CreateRegistrate ← NCDFE AbstractRegistrate ← CNFE (not in own jars, kernel chain, or host loader)`，verdict=ISOLATED_PROBED exit=1——与 dual_1.20.4.json 逐字同构，复现成功。
- **T3 修复（patched classes）**：
  - `[JARJAR] extracted` 4 槽：Ponder 783841B / **Registrate 164480B** / flywheel 868892B / mixinextras 183573B（字节数与 R6-4 T1 完全一致）+ 递归嵌套 MixinExtras-0.4.1.jar，落 -Dnexus.home=/tmp/r7_9_home。
  - 诊断 **NCDFE/CNFE 清零**（`NoClassDefFoundError`/`ClassNotFoundException` 均不在）；AbstractRegistrate 仅以成功装载帧出现：`client-harness-create//com.tterrag.registrate.AbstractRegistrate.<init>(AbstractRegistrate.java:183) ← CreateRegistrate.<init> ← CreateRegistrate.create ← Create.<clinit>` —— **CreateRegistrate 已装载并在执行**。
  - 新失败 = R6-4 预告的二阶同族失败：`ICCE: Lazy.of must be Methodref constant @NonNullSupplier.lazy`（R6-3 Lazy.of 家族），非本链回归。
- **无 jarjar 回归**：fixture-sideclient patched vs unpatched 同判 NEXUS_LOADED exit=0；新增代码对无 jarjar mod 为干净 no-op。

## REQUESTS

1. **#R7-9-1 → 混沌主代理/主跑者**：下一轮 dual_end（或轻量复跑 client 端）预期锚点——create client 各槽 harness.out 出现 JARJAR-EXTRACTED 行，diagnostic 中 AbstractRegistrate 仅存于成功装载帧（或整段消失），NCDFE 家族清零；1.16.5/1.18.2 预计转 Lazy.of ICCE（R6-3 面），1.20.4/24w06a 预计转 f_256750_ SRG_MEMBER（R6-6/7 面）——均归各自属主，非 jarjar 链回归。
2. **#R7-9-2（承接 R6-4-2，NexusKernel 属主）**：extras 装配知识现仍两处分叉（buildLoader 与 ClientHarness 各自维护）；建议抽公共装配器统一，防下次扩面客户端再掉队。
3. **#R7-9-3（ClientHarness 属主=本代理，已顺手确认）**：报告/log 落 cwd 是 runner 硬契约，不可随 nexus.home 走；已注释固化于源码。后续若要统一，须先改 dual_end/modpack 两家 runner 读取点。
