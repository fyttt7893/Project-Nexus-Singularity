# Round 7 Agent 1 — R7-1 bootstrap 白名单闭包门禁

## STATUS: DONE

## TASK
1. 新建 tools/bootstrap_whitelist_check.py：从 dist/nexus-loader.jar 提取白名单类（NexusAgent keep 正则），只读解析常量池全部类引用；判定 白名单/JDK/try-catch 惰性引用(WARN)/违例(FAIL)。
2. 固化进 scripts/code_review.sh 附加门禁段 [10]：dist 存在跑工具，缺失 SKIP，7/7 语义不变。
3. 自测：dist 跑一次（PASS+WARN）；/tmp 构造违例 jar 验证 FAIL。

## REQUESTS

### 请求 1: tools/bootstrap_whitelist_check.py（新建，名下文件）
- keep 正则优先从 src/nexus/agent/NexusAgent.java 的 Pattern.compile(...) **逐字提取**
  （与运行时语义同源，防双源漂移；源不可读才回退内置 v2 默认值并显式提示）。
- 纯 Python 只读 class 解析（魔数→常量池→方法/字段/Code/异常表/BootstrapMethods，
  完整指令解码含 tableswitch/lookupswitch/wide/invokedynamic），**不起 JVM**（混沌主线纪律）。
- 四级判定（对白名单类常量池引用）：
  - OK-whitelist：∈ 白名单条目；OK-jdk：java./javax./jdk./sun./com.sun. 前缀。
  - **FAIL（解析期可达违例）**：super/接口（链接期 JVM 规范强制）、`<clinit>`（类初始化即执行）、
    `<init>`（实例化即执行——R6-13 Builder 形态）三上下文且未受 NCDFE 可捕获 try-catch
    （catch_type ∈ {any, Throwable, Error, LinkageError, NoClassDefFoundError}）守护；
    另含字段/方法引用描述符 L-类型、catch_type、throws、BootstrapMethods、常量池残留（WARN）。
  - WARN（人工核）：try-catch 守护的方法体引用；未守护方法体/签名级惰性引用
    （任务口径"import 级"——如 SideDetector.filterForEnv → ModArtifact，与 NexusAgent
    源码注释"仅 filterForEnv 非注入路径，懒解析永不触发"一致）。
- 退出码：0=PASS（WARN 不阻断）/1=FAIL/2=jar 缺失等致命错；--json/--jar/--keep-regex/--agent-src。

### 请求 2: scripts/code_review.sh（附加段 [10]，名下文件，7/7 语义不变）
- 新增 `gate10_bootstrap_whitelist`（在 gate9 后调用）：工具缺失→FAIL；dist/nexus-loader.jar
  缺失→SKIP（GATE10_SKIPPED=1 不阻断）；退出码非 0→note_fail 阻断。
- 终态行改拼装 `[8]/[9]/[10]` 三态：`CODE REVIEW: PASS 7/7（…；附加门禁 [8] PASS / [9] … / [10] …）`。
- 头注释同步（红线 7 = 7 道门禁 + **3 道附加门禁**；[10] 文档；语义边界注记更新为
  "[10] 已由 R7-1 落地，R7-3 验收门落地前全绿仍不得外推 kernel 健康"）。

### 请求 3: 自测（全部通过）
- **dist 真跑**：PASS，退出码 0。白名单 6 条目（NexusHooks + SideDetector(+Env/Side) +
  NexusLogger + dedicatedserver.properties）；whitelist 引用 5 / JDK 引用 33；WARN 3 条：
  ① ModArtifact ← filterForEnv getfield×2（未守护·非解析期路径，人工核对）+ 签名（守护）；
  ② HostBridge、③ TranslationEngine ← detect/refreshFromRuntime（全部【try-catch 守护·惰性】，
  对应源码 catch(Throwable ignored)）。
- **违例 jar**（/tmp/r7wl/bad-hooks.jar，手工字节流构造 + 真实白名单类混装）：退出码 1，
  FAIL 2 条——TrapHook `<clinit> new nexus/core/Ecosystem`【未守护】；
  TrapSuper super=Ecosystem（链接期 JVM 规范强制）；SideDetector WARN 并存。
- **v1 复现**（--keep-regex 加回 ModArtifact 对真 dist）：退出码 1，FAIL——ModArtifact$Builder
  `<init> getstatic Ecosystem.UNKNOWN`【未守护】+ ModArtifact `<init>` getfield/putfield 描述符，
  正是 R6-13"Builder 初始化引用 Ecosystem"形态 → 防再犯实证。
- **门禁分支**（sed 提取 gate10 原文逐一验证）：dist 缺失→SKIP+GATE10_SKIPPED=1+不阻断；
  违例 jar→FAILED=1 阻断；4 组 [9]/[10] SKIP 组合终态行全部正确。
- **全量 code_review.sh**：[10] PASS；[6/7] FAIL 为**预存问题**（ANALYSIS_REPORT.md/
  DOCUMENTATION.md 复算漂移：files.scanned 7777→7778、methods.total 30221→30263，
  系并行代理新增 .java 未同步文档所致，与本次改动无关——本任务仅新增 .py/.sh，不涉 src/）。
- 烟雾：`--keep-regex 'nexus/.+\.class'` 解析全部 nexus 类 0 解析失败（解析器健壮性）。

## 产物
- tools/bootstrap_whitelist_check.py（新建，~640 行）
- scripts/code_review.sh（[10] 附加门禁 + 终态行/头注释，其余门禁未动）
- /tmp/r7wl/bad-hooks.jar（违例样本，测试产物）；进度本文件
