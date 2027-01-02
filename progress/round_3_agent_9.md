# Round 3 — Agent SA-3.9：客户端崩溃采集与侧别证据加固

STATUS: DONE（编译通过 + 5 组纯 JVM 冒烟全过；仅改动授权的两个文件）

## CHANGES

### src/nexus/load/ClientHarness.java（崩溃采集加固）
背景缺陷：BOTH_FAIL 时 `clientCrashed=false` 但 verdict 非 LOADED_OK——UEH 未装、
System.exit 观测缺失、超时混入笼统失败。加固后报告新增信号字段（全部 additive，
`mod/verdict/env/diagnostic/envEvidence` 旧契约不变，dual_end_judge.py 兼容）：

1. **UEH 装备**：`Thread.setDefaultUncaughtExceptionHandler` 进程级安装（先于 scanDeep/
   jarjar/probe 一切可抛点）。mod 自起线程 / main 线程未捕获异常 →
   `crashed=true` + `crashType/crashMessage/crashThread/crashTrace`（异常链摘要，
   首层 24 帧、每层递减、4000 字符截断）+ `uncaughtExceptions` 计数；并**即时紧急落盘**
   （`reportState=emergency(uncaught-exception)`），进程随后死亡也不丢证据。
   main 线程另设 try/catch 兜底（UEH 之外最后防线，保证报告必达 + 非零退出）。
2. **exit 观测（SecurityManager 已废弃，JDK21 无替代拦截面；三级可重入）**：
   - E1 字节码级（既有）：ExitGuardTransformer 把舱内 System.exit/Runtime.halt
     重写为 `NexusProbeExitException`；
   - E2 进程级（新增）：shutdown hook（COMPLETED 双检锁 + 全程 REPORT_LOCK，可重入）——
     报告未完整落盘即进入 JVM shutdown（反射绕过重写的真 exit、外部 SIGTERM）⇒
     `crashed=true` + `crashType=JVM_SHUTDOWN_BEFORE_REPORT_COMPLETE` +
     `exitBeforeReport=true` + 紧急报告 + **进程级标记文件**
     `client-harness-exit.marker`（reason=exit-before-report-complete，独立于报告解析）；
   - E3 诊断级（新增）：`ProbeResult.diagnostic` 回扫 ExitGuard 痕迹 ⇒
     `exitAttempted=true` + `exitBlockedBy/exitStatus/exitSource`（真实调用点类名）
     + 标记文件（reason=exit-attempt-blocked）。
   - `crashed` 三源合成：未捕获异常 ∨ JVM 提前 shutdown ∨ exit 企图（被拦，
     `crashType=SYSTEM_EXIT_ATTEMPT_BLOCKED`）；且 **crashed=true ⇒ 进程退出码必非 0**
     （runner 仅凭 exit.code 也不漏判）。
3. **超时显式化**：`verdict==ISOLATED_TIMEOUT` ⇒ `timeout=true` + `timeoutMs=20000`
   （常态 `timeout=false, timeoutMs=0`），不再与普通加载失败混同。
4. 报告字段骨架先行（紧急落盘时 schema 完整）；所有跨线程写经 REPORT_LOCK，
   Gson 锁内序列化杜绝 CME。

### src/nexus/load/SideDetector.java（客户端判定三级证据链）
新增 `clientEvidenceChain()`（+ `clientClassPresence()/hostLoader()/probeOn()`）：
无论命中哪条通道（forced / presence-mixin / launch-arg / 类探测），判出 CLIENT 时
三级证据全落 `evidence` 字符串（经 `envEvidence` 进报告）：
- **L1** `-Dnexus.side` 实际值（client=HIT/server/unset/原样）；
- **L2** `sun.java.command` 命中的客户端特征参数集（--username/--accessToken 家族；
  无命中如实记 none）+ 命令串摘要（120 字符缩写）；
- **L3** `net.minecraft.client.main.Main` / `net.minecraft.client.Minecraft` 在
  内核链/线程上下文/宿主桥 三链的可解析性（initialize=false，无静态初始化副作用）。
STANDALONE 兜底同样附链（证明三级全空才判 standalone）。SERVER 判定路径不变。

## COMPILE
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa3_9_classes \
  src/nexus/load/ClientHarness.java src/nexus/load/SideDetector.java
```
结果：**COMPILE OK**（0 error；仅既有 deprecation/unchecked Note）。
备注：仓库多代理并发编辑，重编译时两次撞上他人文件的中间态
（EntrypointInvoker.classify / NexusKernel.richSections 未落齐），等待后重试即过——
与本次改动无关，最终以稳定源编译通过为准。

## SMOKE（纯 JVM，无真实游戏；cwd 各自隔离，报告/标记文件落 cwd）
运行形态（新编译类前置，dist jar 仅作其余类/资源基线，未改动构建产物）：
```
java -Dnexus.side=client -cp "/tmp/sa3_9_classes:dist/nexus-loader.jar:lib/*" \
  nexus.load.ClientHarness <modJar>
```

| 用例 | mod | 结果（报告字段实测） | 退出码 |
|---|---|---|---|
| A 侧别证据 | dist/fixtures/fixture-sideclient.jar | `env=client`，`envEvidence` 含 `L1[-Dnexus.side=client] \| L2[...client-markers=none cmd=...] \| L3[client classes unresolved on kernel/context/host chains ...]`；`verdict=NEXUS_LOADED crashed=false timeout=false exitAttempted=false reportState=complete`；无标记文件 | 0 |
| B exit 企图（E1+E3） | fixture-sa39-exit.jar（入口 System.exit(3)） | `exitAttempted=true exitBlockedBy=ExitGuard(asm-rewrite) exitStatus=0 exitSource=net.example.exitprobe.ExitProbe`；`crashed=true crashType=SYSTEM_EXIT_ATTEMPT_BLOCKED`；标记文件 `reason=exit-attempt-blocked` | 1 |
| C 看门狗超时 | fixture-sa39-timeout.jar（入口睡 60s） | `verdict=ISOLATED_TIMEOUT timeout=true timeoutMs=20000 crashed=false`；耗时 20.2s | 1 |
| D 未捕获异常（UEH） | fixture-sa39-crash.jar（mod 自起线程抛 ISE） | `crashed=true crashType=java.lang.IllegalStateException crashThread=sa39-mod-worker crashTrace=<含 mod 类帧> uncaughtExceptions=1`；先 emergency 落盘后 complete 落盘 | 1 |
| E 真 exit 逃逸（E2） | fixture-sa39-relexit.jar（反射 System.exit(7) 绕过字节码重写） | JVM 以 7 退出，shutdown hook 产出紧急报告：`crashed=true crashType=JVM_SHUTDOWN_BEFORE_REPORT_COMPLETE exitBeforeReport=true reportState=emergency(jvm-shutdown-before-report)`；标记文件 `reason=exit-before-report-complete`（此前该场景**整份报告缺失**） | 7 |

A–E 冒烟源与产物：/tmp/sa3_9_fixtures/、/tmp/sa3_9_smoke/{a,b,c,d,e}/。
未做：git 操作、ASM 手写 net/minecraft 类、真实游戏启动。

## REQUESTS
1. **建议**：dist/nexus-loader.jar 下次正式构建时纳入本轮两个源文件（冒烟以
   /tmp/sa3_9_classes 前置验证，未动 dist 构建产物）。
2. **可选（非本轮范围）**：scripts/dual_end_judge.py 可增读 `crashed/timeout/
   exitAttempted` 报告字段替代 neg-pattern 扫描的 crash 推断（现 additive，不改也兼容）。
3. ExitGuard 重写会丢失真实 exit status（统一记 0，既有约束）；如需真实 status
   需 EntrypointInvoker/ExitGuardTransformer 侧改动（非授权文件，未动）。
