# R7-4 premain 失败可见化 + nexus-probes 心跳 (SA-7.4)

## STATUS: DONE

任务: (round7_plan R7-6/R7-7) NexusAgent premain 兜底 catch 落地 nexus-boot-failed.txt；NexusKernel probeThread 15s NEXUS-PROBE-BEAT + finally 终态行。NexusKernel 独占段，混沌主线零干扰（仅 src 两处 + /tmp 验证，未触碰 build/dist/logs/git）。

## REQUESTS
- [x] 读 NexusAgent.premain catch 段 / NexusKernel probeThread 结构
- [x] NexusAgent: catch 追加写 <nexus.home 或 cwd>/nexus-boot-failed.txt（时间戳+完整栈+宿主未保护说明；写失败静默）——目录解析与 NexusKernel.resolveHome 同约定（系统属性优先→agentArgs→cwd）
- [x] NexusKernel probeThread: 每 15s NEXUS-PROBE-BEAT <done>/<total>（NexusLogger.result；done 数日志快照中 NEXUS-MOD 判定行——与 runProbes 零耦合；total=host+quarantine+unreadable）
- [x] probeThread finally: 异常终态 NEXUS-ROUND-SUMMARY: ERROR=<一句话+done/total+建议查 boot-failed>（正常=runProbes 既有 SUMMARY 不重复发，harness 前缀 grep 两态皆命中）
- [x] /tmp 纯 JVM 自测: 17/17 PASS（见下）
- [x] 编译验证: 全树 javac 7777 文件 OK + agent 单编 OK（JDK21，输出 /tmp，未动 build/）
- [x] 报告 ≤120 词

## 改动（名下文件仅两段）
- `src/nexus/agent/NexusAgent.java`: premain catch 追加 writeBootFailedFile(agentArgs,t) + 新私有方法（追加写，UTF-8，CREATE+APPEND，全Throwable静默）
- `src/nexus/core/NexusKernel.java`: probeThread 重构（beat 子线程/致命捕获/finally 终态行）+ 新包私有静态 countProbedFromSnapshot()（快照计数，匹配 "] [RESULT] [NexusLoader] NEXUS-MOD " 防误计）

## 自测输出（/tmp 最小 JVM，未 boot 真实内核）

### A. R74CoreTest（classpath=全编译树；cwd=/tmp/r74/cwdscratch）
```
PASS T1a 文件标题/时间戳标记
PASS T1b 时间戳
PASS T1c 宿主未保护说明
PASS T1d 完整栈
PASS T2 追加写（2 块共存）
PASS T3 系统属性优先
PASS T4a 写失败静默（无异常逃逸）
PASS T4b 未产生文件
PASS T5 cwd 回退
PASS T6a countProbedFromSnapshot=3（真实方法，噪音/非 RESULT 级不计）, got 3
PASS T7 NEXUS-PROBE-BEAT 3/5 行格式
PASS T8 ERROR 终态行格式（前缀可 grep）
R74CoreTest: pass=12 fail=0
```

### B. R74PremainTest（独立 JVM，classpath 仅 agent 类 → kernel 加载器真实 CNFE，端到端触发兜底 catch；cwd=/tmp/r74/cwd）
```
PASS P1 nexus-boot-failed.txt 落盘（premain 兜底 catch 端到端）
PASS P2 完整栈含真实失败根因（CNFE NexusKernel）
PASS P3 宿主未保护说明
PASS P4 无参 premain cwd 回退落盘
PASS P5 premain 失败后宿主 main 继续执行（铁律）
R74PremainTest: pass=5 fail=0
```
落盘文件样例（homeC 路径，agentArgs 解析）：
```
==== 2027-01-01T14:57:14.358296532Z NexusLoader premain failed ====
host JVM continues unprotected: Nexus compatibility layer did NOT boot (agent failure must never kill the host process)
java.lang.ClassNotFoundException: nexus.core.NexusKernel
	at java.base/java.net.URLClassLoader.findClass(URLClassLoader.java:445)
	...（完整栈含 NexusAgent.boot→premain 帧）
```
BEAT/终态行样例（真实 NexusLogger 输出）：
```
[...] [RESULT] [NexusLoader] NEXUS-PROBE-BEAT 3/5
[...] [RESULT] [NexusLoader] NEXUS-ROUND-SUMMARY: ERROR=RuntimeException: probe-died-sim — nexus-probes thread aborted, 3/5 artifacts judged; check nexus-boot-failed.txt (premain side) and nexus-loader.log for the full stack
```

### C. 编译验证
```
javac -encoding UTF-8 -nowarn -proc:none -cp <lib 30 jars> -d /tmp/r74/full @sources.txt  # 7777 files
javac_exit=0  （NexusAgent+NexusKernel 含全部依赖树）
javac NexusAgent.java → agentonly: AGENT_ONLY_COMPILE_OK
```
