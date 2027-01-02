# Round 7 Agent 5 — R7-5 /nexus diag 回显 boot-failed 与六层捕获诊断（SA-7.5）

- Task ID: R7-5（round7_plan R7-6 的命令面）
- STATUS: DONE
- Started: 2027-01-01 UTC · Finished: 2027-01-01 14:55 UTC
- Scope: /nexus diag 输出聚合——[CAPTURE] HostBridge 六层捕获 + [BOOT] nexus-boot-failed.txt
  回显（读文件+截断 2000 字符）+ [PROBE] PROBE-BEAT 最后心跳（反射容错 NoSuchMethod，
  兼容 SA-7.4 未合入/旧 dist）；RCON 可读（无 ANSI）。纯 JVM 自测 + 编译验证。

## REQUESTS

- [x] 读现状：NexusMenu.diagnostics()/hostBridgeCaptureDiagnostics()（src/nexus/ui/NexusMenu.java）、
      HostBridge.captureDiagnostics()（六层 L1-L6）、HostCommandBridge /nexus 路由
      （子命令统一转发 NexusMenu.handleCommand，"diag" 已注册——命令面零改动）
- [x] [BOOT] nexus-boot-failed.txt 存在时回显内容（定位 home > -Dnexus.home > user.dir；
      截断 2000 字符 + TRUNCATED 标注防刷屏；缺席时单行 not-present）
- [x] [PROBE] PROBE-BEAT 最后心跳：反射读 NexusKernel——canonical 候选名 9 个
      （lastProbeBeat/lastProbeBeatMillis/probeBeatTimestamp/…）逐个 NoSuchMethod 容错，
      再模糊扫名称含 beat+probe/last/heart 的公共静态零参读取方法；未合入 → 降级
      "not available"；附 nexus-probes 线程存活态（R01 全灭根因的可观测面）
- [x] 分段头 [CAPTURE] [BOOT] [PROBE]，纯文本无 ANSI（自测断言输出无 0x1B）
- [x] 纯 JVM 自测：两场景 × 两 classpath（mock beat 面 + 真实内核无 beat 面），全 PASS
- [x] 编译验证（tools/jdk21，-cp "lib/*"）：EXIT=0，仅既有 mixin 处理器 note（基线一致）

## 名下文件（唯一）

- `src/nexus/ui/NexusMenu.java`：diag 实际实现处（HostCommandBridge 仅转发，未动）。
  diagnostics() 尾部 R5-14 六层自检改挂 [CAPTURE] 头 + 新增 bootFailedDiagnostics() /
  locateBootFailedFile() / probeBeatDiagnostics() / readProbeBeatViaReflection() /
  renderBeatValue() / probeThreadState() 六个私有静态方法（全部 catch Throwable 绝不抛出）。

## Work Log

- [14:5x] 建档。勘验：SA-7.4 内核侧（boot-failed 写入 + PROBE-BEAT 读取面）尚未合入
  （全 src grep 零命中）→ 按任务要求走文件探测 + 反射容错，兼容旧 dist。
- [14:53] 实现 + 编译 EXIT=0。
- [14:54] 纯 JVM 自测两轮 ALL-PASS（见 OUTPUT）。
- [14:55] 收口 DONE。

## OUTPUT

### 自测 1：mock beat 面（/tmp/r7a5-mock 提供仅含 lastProbeBeat()=1799000000000L 的
nexus.core.NexusKernel，classpath 前置模拟 SA-7.4 合入后形态）

```
== Nexus Diagnostics ==
side: unknown (not probed yet); mixin=null; probes=[…client…]/[…server…]
channels: listener=offline, registered=0
registry: {hostBlockKeyCount=0, fingerprint=e3b0…855, sample=[]}
conflicts: pending=0, persisted=0
mixin matrix: 0 targets, failures=0
auto-content: {injectedKeys=[], assetsPorted=[]}
[CAPTURE] host bridge capture chain (L1-L6)
hostbridge: TranslationEngine not booted (no HostBridge instance)
[BOOT] nexus-boot-failed.txt: not present (premain path OK, or kernel build without writer)
[PROBE] last-heartbeat: 1799000000000 (epoch-ms 2027-01-03T18:13:20Z)
[PROBE] probe-thread: ALIVE (TIMED_WAITING)
```

### 自测 2：boot-failed.txt 场景（3410 字符，复刻 R01/R02 NCDFE 栈 + 80 行填充）

```
[BOOT] nexus-boot-failed.txt PRESENT: /tmp/r7a5-home…/nexus-boot-failed.txt (3411 bytes, modified 2027-01-01T14:54:15.518129595Z)
[BOOT] --- boot-failed content (max 2000 chars) ---
NEXUS-BOOT-FAILED 2027-01-01T13:58:31Z
premain failed: java.lang.reflect.InvocationTargetException
Caused by: java.lang.NoClassDefFoundError: nexus/core/Ecosystem
    at nexus.core.ModArtifact$Builder.<init>(ModArtifact.java:210)
    at nexus-kernel//nexus.core.NexusKernel.boot(NexusKernel.java:141)
filler-line-0 padding-padding-padding
…(43 行)…
filler-line-43 padding-padding-p
...[TRUNCATED, 3410 chars total, 1410 omitted]
[PROBE] last-heartbeat: 1799000000000 (epoch-ms 2027-01-03T18:13:20Z)
[PROBE] probe-thread: ALIVE (TIMED_WAITING)
```

断言：14/14 PASS——[CAPTURE]/[BOOT]/[PROBE] 头、not-present 行、ALIVE 行、PRESENT 行、
栈回显（NoClassDefFoundError: nexus/core/Ecosystem）、TRUNCATED 标注、回显体 ≤2000 字符
（实测 1952 净字符）、A/B 输出均无 0x1B（RCON 安全）。

### 自测 3：真实内核（当前源码，SA-7.4 未合入——NoSuchMethod 容错旧版面）

```
[PROBE] last-heartbeat: not available (NexusKernel read surface absent / old build)
[PROBE] probe-thread: ALIVE (TIMED_WAITING)
```

14/14 PASS（含 B 场景栈回显/截断/无 ANSI 全绿）。

### 编译

- `tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r7a5
  src/nexus/ui/NexusMenu.java` → **EXIT=0**（仅既有 mixin 处理器 note + implicit-compile
  warning，与 R2-2/R3-3/R4-11 基线一致）
- 追加显式编译 `src/nexus/bukkit/HostCommandBridge.java src/nexus/ui/NexusMenu.java` →
  EXIT=0，0 error（命令面双向完好）

## 备注

- 与 SA-7.4 的合入契约：文件名 `nexus-boot-failed.txt` 落在内核 home（或 -Dnexus.home /
  user.dir，定位顺序见 locateBootFailedFile）；心跳读取面建议名 `lastProbeBeat()`/
  `probeBeatTimestamp()` 等（canonical 列表 + 含 beat 模糊扫描双保险，返回 String/long/Instant
  均可渲染）——任意命名含 beat 且含 probe/last/heart 的公共静态零参方法即被识别。
