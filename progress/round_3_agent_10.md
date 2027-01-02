# SA-3.10 V8SelfTest 自检门禁加固 —— Round 3 进度

- 代理：SA-3.10（Round 3）
- 拥有文件（仅改此一份；`SelfTestRunner.java` 存在但未动——它是 nexus-kernel 隔离类加载器空间的旧
  SelfTest 本体，与本门禁无耦合，见 REQUESTS #3）：
  - `src/nexus/selftest/V8SelfTest.java`（151 → 551 行）
- JDK：`/home/z/my-project/tools/jdk21`（java 21.0.13.1）
- 红线遵守：未手写 ASM 修改 net/minecraft 类、未 git 操作、未启动真实游戏（IRemapper 项仅把真实 client
  jar 当字节码资源挂入隔离加载器，其自身既定语义）。

## STATUS

DONE——无参 `V8SelfTest` 即统一门禁；任务给定编译 **EXIT=0**，任务给定运行命令 **EXIT=0**，
**`V8SELFTEST: PASS (5/5)`**（约 15s）。负路径实证：任一子项 FAIL → 其余项照跑 + `V8SELFTEST: FAIL (4/5)` +
退出码 1；真实资产缺失 → 该项 SKIP + `V8SELFTEST: PASS (4/4) skipped=1` + 退出码 0。

## CHANGES（`V8SelfTest.java`）

1. **入口**：`main` 无参（或 `selftest [workDir]`）→ `runAll(work)` 统一门禁；`f11 <workDir>` 旧语义原样
   保留（仅 F11 往返，退出码 0/1，`runF11`/`probe`/`selftestSummary`/`writeJarEntry` 全部未动）；
   其它参数 → Usage + 退出码 1（与旧行为一致）。workDir 缺省 `/tmp/v8selftest<ts>/`。
2. **接入 Round 1/2 自检（每项一行 `[V8SELFTEST] <name>: PASS|FAIL|SKIP (detail)`，失败不阻断其它项）**：
   - `srg-remapper`：`nexus.translate.ForgeSrgRemapper.selfTest()` **进程内反射直调**（`Class.forName` +
     `getMethod("selfTest")`，InvocationTargetException 解包）；解析其单行 `[SRG] selftest PASS|FAIL|WARN`：
     PASS→PASS(detail `checks=N`)、FAIL→FAIL、**WARN→SKIP**（其自身 main 把 WARN 当环境缺口退出码 0，
     门禁按"未验证"诚实记 SKIP 而非 PASS，见 REQUESTS #1）；类缺失/抛异常/无法识别 → FAIL。
   - `bukkit-api`：`nexus.bukkit.BukkitApiSelfTest.main`（子 JVM）。
   - `iremapper-target-remap`：`IRemapperTargetRemapSelfTest.main`（子 JVM），**SKIP 语义保留**：
     `-Dnexus.selftest.clientJar` 显式给出 → 原样透传；未设 → 自动探测 `real_client/1.21.1/client-1.21.1.jar`
     （存在则真实运行）；缺失或显式设为空串 → 不传属性，子进程自报 `IREMAPPER-TARGET-REMAP SELFTEST: SKIP`
     → 本项 SKIP。显式指向不存在文件 = 配置错误 → 子进程 FAIL → 本项 FAIL（不被误判为 SKIP）。
   - `jarjar-real-corpus`：`JarJarRealCorpusSelfTest.main`（子 JVM，参数 = cwd 仓库根；真实语料缺失时其自身
     退化为合成语料，语义不变）。
   - `f11-transpile-roundtrip`：本类 `f11 <workDir>/f11`（子 JVM），把原有 F11 往返也纳入门禁，使无参入口
     从"仅 Usage"变成完整门禁。
3. **main 入口项为何走子 JVM**：这些入口在 FAIL 路径 `System.exit(1)`（IRemapper 项任何结果都
   `System.exit`），进程内直调会让首个失败项终止整个门禁，无法满足"失败不阻断其它项"；JDK21 无可用
   SecurityManager 拦截 exit。子进程只继承 `java.class.path`（已验证 JVM 会把 `lib/*` 展开为绝对/相对 jar
   清单写入该属性）、cwd、环境变量与全部 `nexus.*` 系统属性（`-D` 透传，含 `nexus.side` 等）；java 可执行
   取 `ProcessHandle.current().info().command()`，回退 `java.home/bin/java`。
4. **子进程执行器**：合并 stderr，边透传 stdout 边捕获尾部有界快照（256KB，超限丢最旧）+ 落
   `<workDir>/<item>.log`；判定：exit 0 且含 `SELFTEST: SKIP` → SKIP；exit≠0 或含 `SELFTEST: FAIL` → FAIL
   （detail 带 exit 码 + 子自检总计行摘要 + log 路径）；否则 PASS（detail = 子自检总计行去前缀后的紧凑摘要，
   如 `263 assertions` / `checks=31, mappings=119771, host=1.21.1` / `72 jars, 35 entries`）。
   单项超时 `-Dnexus.selftest.timeoutSeconds`（默认 600，下限 10）→ destroyForcibly + FAIL 继续。
5. **总计**：`[V8SELFTEST] items: a=PASS b=FAIL …` 回顾行 + **`V8SELFTEST: PASS|FAIL (N/M)[ skipped=K]`**
   （N/M = PASS/(PASS+FAIL)，SKIP 不计入分母）；任一 FAIL 退出码 1，否则 0。

## COMPILE

任务给定命令（原样，cwd = 仓库根）：

```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa3_10_classes src/nexus/selftest/V8SelfTest.java
```

→ **EXIT=0**（仅既有的 deprecation/unchecked note：`MiniJson.java`，与本改动无关；`-sourcepath` 连带编译
134 个类到 `/tmp/sa3_10_classes`）。

## RUN

任务给定命令（原样，cwd = 仓库根）：

```
java -cp "/tmp/sa3_10_classes:build/classes:lib/*" nexus.selftest.V8SelfTest
```

→ **EXIT=0**，约 15s。门禁行（完整输出 /tmp/sa3_10_gate.out，3866 行，其中 ~3500 行为 Bukkit 子自检自身的
逐断言输出，经透传 + 落 `/tmp/v8selftest<ts>/bukkit-api.log`）：

```
[V8SELFTEST] === unified kernel self-test gate === work=/tmp/v8selftest17808887672475945376 repo=/home/z/my-project/nexus-main
[V8SELFTEST] java=21.0.13.1 timeout=600s/item
[V8SELFTEST] --- srg-remapper: nexus.translate.ForgeSrgRemapper.selfTest() [in-process, reflective] ---
[SRG] selftest PASS: checks=15 tail=selfloaded-1.21.1(entries=119771); noTsrg=EMPTY_CHAIN; ... tailRestored; cacheStampSeparated
[V8SELFTEST] srg-remapper: PASS (checks=15)
[V8SELFTEST] --- bukkit-api: nexus.bukkit.BukkitApiSelfTest [child JVM] ---
BUKKIT-API SELFTEST: PASS (263 assertions)
[V8SELFTEST] bukkit-api: PASS (263 assertions)
[V8SELFTEST] iremapper-target-remap: client jar auto-detected real_client/1.21.1/client-1.21.1.jar: /home/z/my-project/nexus-main/real_client/1.21.1/client-1.21.1.jar
[V8SELFTEST] --- iremapper-target-remap: nexus.selftest.IRemapperTargetRemapSelfTest [child JVM] ---
IREMAPPER-TARGET-REMAP SELFTEST: PASS (checks=31, mappings=119771, host=1.21.1)
[V8SELFTEST] iremapper-target-remap: PASS (checks=31, mappings=119771, host=1.21.1)
[V8SELFTEST] --- jarjar-real-corpus: nexus.selftest.JarJarRealCorpusSelfTest [child JVM] ---
JARJAR-CORPUS] pass-1: entries=35 decompressed=8103496 bytes cacheHits=0 | pass-2: entries=35 decompressed-delta=0 bytes cacheHits-delta=35 extracted-total=70
JARJAR-CORPUS SELFTEST: PASS (72 jars, 35 entries)
[V8SELFTEST] jarjar-real-corpus: PASS (72 jars, 35 entries)
[V8SELFTEST] --- f11-transpile-roundtrip: nexus.selftest.V8SelfTest [child JVM] ---
[F11-SELFTEST] control (plain loader) failed as expected: UnsupportedClassVersionError: ... class file version 70.0 ...
[F11-SELFTEST] pipeline loaded future class v70 and probe() returned: nexus-v8-f11-probe-ok
[F11-SELFTEST] controlRejected=true pipelineLoaded=true => PASS
[V8SELFTEST] f11-transpile-roundtrip: PASS (controlRejected=true pipelineLoaded=true)
[V8SELFTEST] items: srg-remapper=PASS bukkit-api=PASS iremapper-target-remap=PASS jarjar-real-corpus=PASS f11-transpile-roundtrip=PASS
V8SELFTEST: PASS (5/5)
```

负路径 / 变体实证（同一 classpath）：

| 场景 | 结果 | 退出码 |
|---|---|---|
| `-Dnexus.selftest.clientJar=/nonexistent/client.jar`（显式错配） | `[V8SELFTEST] iremapper-target-remap: FAIL (exit=1; checks=1, failed=1, stage=client-jar-missing; log=…)`，其余 4 项照跑 PASS，`V8SELFTEST: FAIL (4/5)` | **1** |
| `-Dnexus.selftest.clientJar=`（空串 = 禁用真实资产） | 子进程 `IREMAPPER-TARGET-REMAP SELFTEST: SKIP` → 本项 `SKIP (real obfuscated client jar unavailable …)`，`V8SELFTEST: PASS (4/4) skipped=1` | 0 |
| `V8SelfTest f11 /tmp/sa3_10_f11_legacy`（旧模式） | `[F11-SELFTEST] … => PASS` | 0 |
| `V8SelfTest bogus`（未知参数） | Usage | 1 |
| `V8SelfTest selftest /tmp/sa3_10_selftest_dir`（指定 workDir） | `V8SELFTEST: PASS (5/5)`，目录内 4 份 `*.log` + `f11/` | 0 |

注：基线核验——四个子自检在接入前各自独立运行均 PASS（ForgeSrgRemapper checks=15 / Bukkit 263 assertions /
JarJar 72 jars, 35 entries / IRemapper checks=31，real_client 资产在仓内存在，故本门禁在本仓真实运行而非 SKIP）。
超时路径（`destroyForcibly` → FAIL 继续）为代码路径，未用真实挂起子进程触发。

## REQUESTS

1. **（语义裁定，本文件属主）ForgeSrgRemapper `WARN` → 门禁 `SKIP`**：其 main 把 WARN（内置表缺失/锚定样本
   不在当前挂载表）视为退出码 0。本门禁选择记 **SKIP**（环境缺口 ≠ 已验证），不计入 N/M 分母、不致红；
   若主控希望 WARN 等同 PASS，改 `runSrgRemapper` 一行即可。
2. **（DOCUMENTATION.md 属主）**：§5 目前只记载 `V8SelfTest f11 <workDir>`；建议补一行无参统一门禁用法
   `java -cp "<classes>:build/classes:lib/*" nexus.selftest.V8SelfTest` 与总计行格式
   `V8SELFTEST: PASS|FAIL (N/M)[ skipped=K]`（grep 锚点：`^V8SELFTEST: (PASS|FAIL) \(\d+/\d+\)`）。
3. **（可选，下轮）`SelfTestRunner` 未纳入**：旧 kernel SelfTest（Mixin 引导/事件总线/V4/V9/T3G，需在隔离类
   加载器内由 `SelfTest` 瘦 main 反射调入）与 V8 门禁是两条线；若要"一把梭"，可在 `runAll` 追加第 6 项
   子进程 `nexus.selftest.SelfTest`，判定同样按 exit 码 + `SELFTEST final: ALL PASS` 行。
4. **（提请知悉）行为边界**：门禁需在仓库根运行（`jarjar` 语料与 `real_client` 探测均相对 cwd；在别处运行
   时 jarjar 退化为合成语料、iremapper 为 SKIP，均为合法绿）。子进程输出体量由各子自检自身决定（Bukkit
   ~3500 行），完整日志落在 workDir；若用于 CI 摘要，只取 `[V8SELFTEST]` 前缀行即可。
