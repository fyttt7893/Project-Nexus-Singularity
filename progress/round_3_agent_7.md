# Round 3 · SA-3.7 模组 MC 版本门禁误判修复

## STATUS

DONE — 仅改 `src/nexus/scan/ModScanner.java`（1047 → 1539 行）。两处落地：
（1）`addOneVersionSpec` 分类加固（bracket `"[1.20,)"` 此前被误入 declaredMcVersions
导致 `ModArtifact.supports()` 永不命中——fabric 宿主委托路径"过严"误判的一处根因）；
（2）新增 SA-3.7 版本门禁 API：`ModScanner.VersionGate` 枚举 + `checkVersionGate(artifact, hostVersion)`
+ 策略辅助 `crossesMinorVersion`，覆盖 fabric semver / Forge maven 双方言区间语法，
证据行 `[VERSION-GATE]` 经 NexusLogger 落盘（INCOMPATIBLE 走 RESULT 级可 grep）。
编译退出码 0；纯 JVM 冒烟 **49/49 断言 PASS**；真实语料巡检 72 jar **UNPARSEABLE=0**
（解析器覆盖池内全部真实区间语法）。未启动游戏、未 git 操作、未改 net/minecraft 类。

门禁"不进探测"的内核接线点不在本代理文件权限内（NexusKernel 非我所属），已在 REQUESTS
给出 6 行补丁草案；门禁本体、证据行、判定矩阵均已可独立验证。

## 门禁语义摘要

```
checkVersionGate(ModArtifact a, String hostVersion) -> VersionGate
  COMPATIBLE           宿主 ∈ 任一声明规格（多规格 OR）→ 兼容，不门禁
  INCOMPATIBLE_VERSION 全部声明规格可解析 且 宿主 ∉ 任何规格 → 判不兼容，建议跳过探测
                       （版本不匹配 = 测试配额/装错版本，非加载器缺陷）
  UNDECLARED           元数据无任何 MC 版本约束（fabric 无 depends.minecraft / plugin.yml
                       无 api-version / UNKNOWN 生态）→ 不门禁，原探测路径不变
  UNPARSEABLE          声明规格或宿主版本不可比较（未知区间语法、快照码 24w06a、
                       family 标签 1.16-family、"unresolved"）→ 保守放行 + WARN，绝不误杀
```

**过严防线（本任务"兼容区间内被拒"修复点）**：
- 分类修复：`"[1.20,)"` / `"^1.20"` / `"~1.20"` / `"=1.20"` 此前落入 declaredMcVersions
  被 `supports()` 当精确串比对永不命中 → 现归 versionRanges（bracket 形态 legacy
  `rangeCovers` 可正确判定）；`"1.20.*"`/`"1.20.X"` 归一化为 `"1.20.x"`；`"*"`/空
  按 fabric 语义视为无约束不入列表。
- 通配边界：旧 `matchesVersion("1.20.x", host)` 要求 `host.startsWith("1.20.")`，宿主恰为
  `"1.20"` 时误拒 → 新 `evalWildcard` 逐段数值比较（缺失段按 0），`1.20` 命中 `1.20.x`。
- **Bukkit api-version 是下界不是精确值**（plugin.yml `api-version: 1.16` 在 1.20.4 宿主
  完全合法——Bukkit 真实语义"插件要求至少该 API 版本"）→ 对 `isBukkitLike()` 工件的
  declaredMcVersions 采用 `host >= api` 判定；否则按精确/区间语义。若按精确处理，
  全部旧 API 插件会被误判 INCOMPATIBLE（最危险的过严形态）。
- 不可解析分支可能恰好覆盖宿主：存在任何 UNPARSEABLE 规格时不判 INCOMPATIBLE，整条放行。

**过松防线（本任务"跨大版本硬装崩溃"拦截点）**：
- 宿主版本在全部可解析声明之外 → INCOMPATIBLE_VERSION（如 mc=1.16.5 的 fabric mod 装到
  1.20.4/1.21.1 宿主——BOTH_FAIL 配额案例的事前拦截）。
- `crossesMinorVersion(a, host)` 策略辅助：MC 主版本恒为 1，真正的大版本边界是次版本段
  （1.16.x → 1.20.x）。INCOMPATIBLE 且跨次版本（35/50 真实语料案例）→ 建议硬跳过探测；
  INCOMPATIBLE 但同次版本（15/50，如作者上界保守的 `[1.20,1.20.1]` 装到 1.20.4、
  jei 的 `[1.21, 1.21.1)` 装到 1.21.1）→ 调用方可选择仍探测（翻译引擎大概率可桥接）。

**区间语法覆盖**（fabric semver + Forge maven 双方言）：精确 `1.20.4`、通配 `1.20.x` /
`1.20.*` / `1.20.X` / `1.x`、bracket `[1.20,1.21)` / `[1.20,1.21]` / `[1.20,)` / `(,1.21]` /
`[1.16.5]`（单版本=精确）、操作符 `>=` `>` `<` `<=` `=`、空格合取 `">=1.20 <1.21"`（AND，
任一 token 不可解析 → 整条不可解析）、tilde `~1.20`（=1.20..<1.21）/`~1.20.1`（=1.20.1..<1.21.0）、
caret `^1.20`（=1.20..<2.0）、`"*"`（任意）。比较语义：点分段数值、缺失尾段按 0 补齐
（`1.20`==`1.20.0`）、pre/rc/alpha/beta 段取 -1 自然小于正式版（`1.21-pre1` < `1.21`，与
semver 一致）、`+build` 元数据剥离。

**证据行格式**（同 artifact+host 去重）：
```
[VERSION-GATE] <jar> eco=<ecosystem> declared=[...] ranges=[...] host=<v> -> <VERDICT> (<detail>)
```
INCOMPATIBLE → `NexusLogger.result`（`[RESULT]` 级，脚本可 grep）；UNPARSEABLE → warn；
COMPATIBLE/UNDECLARED → info。

## CHANGES（仅 src/nexus/scan/ModScanner.java）

1. **`addOneVersionSpec` 分类加固**（原 1006-1017 行）：区间形态判定扩为
   首字符 `[`/`(` 或前缀 `>=` `<=` `>` `<` `=` `~` `^` → versionRanges；新增
   `WILDCARD_VERSION` 模式（`\d+(\.\d+)*\.[xX*]`），`1.20.*`/`1.20.X` 归一化 `1.20.x`
   入 declaredMcVersions；`"*"`/空不再入列表。消费方核查：declaredMcVersions/
   versionRanges 的全部读者（NexusKernel SCAN 日志/describe、ModArtifact.supports、
   toMap 报告）均为展示/匹配用途，无自测断言依赖旧分类；`refineFabricFamily` 走
   raw JsonElement（flattenVersionSpecs）不受影响。
2. **新增 `VersionGate` 枚举 + `checkVersionGate(ModArtifact, String)`**（public static）：
   如上语义；宿主归一化 `normalizeHostVersion`（拒绝 null/空/"unresolved"/非具体版本形态）；
   `evalLowerBound`（Bukkit 下界）、`evalSpec`（bracket/tokens 分派）、`evalBracket`、
   `boundSatisfied`、`evalTokens`（AND）、`evalToken`（7 种操作符 + 裸精确/通配）、
   `evalWildcard`、`evalTilde`/`evalCaret`/`halfOpenRange`/`bumpSegment`、
   `splitComparable`（剥 `=`/`v`/`+build`，拒绝快照码与单词段）、`cmpVer`（0 补齐比较，
   与既有 `compareMcLoose` 的 -1 补齐语义分离——后者被 refineFabricFamily 依赖，未动）。
3. **新增 `crossesMinorVersion(ModArtifact, String)`**（public static，策略辅助）+
   `concatSpecs` + `VERSION_TOKEN` 模式。
4. **`gateLog` + `GATE_LOGGED`**（ConcurrentHashMap.newKeySet，(file, host) 去重）：
   `[VERSION-GATE]` 证据行按判定级别落 NexusLogger。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa3_7_classes && mkdir -p /tmp/sa3_7_classes && \
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa3_7_classes src/nexus/scan/ModScanner.java
# 退出码 0（无 warning 输出）；产物 nexus/scan/ModScanner.class + ModScanner$VersionGate.class
#        + 源码链依赖 core/{Ecosystem,ModArtifact,NexusLogger}、scan/{MiniToml,MiniYaml,JarIntrospector}、
#        load/EcosystemDetector（保证验证对象是当前源码而非 build/classes 旧产物）
```

## SMOKE

冒烟源码在仓库外：`/home/z/my-project/sa37_smoke/SA37Smoke.java`（合成 10 个 mod，经**真实
scanDeep 管线**后断言门禁矩阵）与 `SA37Corpus.java`（真实语料巡检，只读）。产物全部在
`/tmp/sa37smoke`（mods/ + nexus-loader.log 证据）。

```
# 合成冒烟（10 jar：fabric >=1.20 <1.21 / [1.20,) / 精确 1.16.5 / %%weird%% / 1.20.* / ~1.20 /
#            无 depends / toml [1.20,1.21) / toml [1.20,1.20.1] / plugin.yml api-version 1.16）
VERSION-GATE SMOKE: PASS (49 checks)      # 退出码 0；完整输出 /tmp/sa37smoke_run.log（120 行）
# 证据日志 /tmp/sa37smoke/nexus-loader.log：29 行 [VERSION-GATE]，其中 12 行 RESULT 级 INCOMPATIBLE
```

判定矩阵（节选，`host` 依次 1.16.5 / 1.20.4 / 1.21.1）：

```
[SMOKE-SCAN] synth-fabric-bracket.jar  eco=fabric declared=[] ranges=[[1.20,)]      # 分类修复：此前 declared=[[1.20,)]
[SMOKE-SCAN] synth-fabric-wildcard.jar eco=fabric declared=[1.20.x] ranges=[]       # 1.20.* 归一化
[SMOKE-SCAN] synth-fabric-range.jar    eco=fabric declared=[] ranges=[>=1.20 <1.21]
[SMOKE-SCAN] synth-toml-range.jar      eco=forge  declared=[] ranges=[[1.20,1.21)]
[SMOKE-SCAN] synth-bukkit-api116.jar   eco=bukkit declared=[1.16] ranges=[]         # 下界语义输入

fabric >=1.20 <1.21 : 1.16.5→INCOMPATIBLE   1.20.4→COMPATIBLE   1.21.1→INCOMPATIBLE
fabric [1.20,)      : 1.16.5→INCOMPATIBLE   1.20.4→COMPATIBLE   1.21.1→COMPATIBLE
toml   [1.20,1.21)  : 1.16.5→INCOMPATIBLE   1.20.4→COMPATIBLE   1.21.1→INCOMPATIBLE
fabric 精确 1.16.5  : 1.16.5→COMPATIBLE     1.20.4→INCOMPATIBLE 1.21.1→INCOMPATIBLE   # BOTH_FAIL 配额案例事前拦截
fabric %%weird%%    : 三宿主全部 UNPARSEABLE（保守放行 + WARN，不误杀）
bukkit api 1.16     : 1.12.2→INCOMPATIBLE   1.16.5/1.20.4/1.21.1→COMPATIBLE           # api-version 下界语义
fabric 1.20.*       : 1.20→COMPATIBLE       1.20.4→COMPATIBLE   1.21.1/1.16.5→INCOMPATIBLE
fabric ~1.20        : 1.20.4→COMPATIBLE     1.21.1→INCOMPATIBLE
fabric 无 depends   : UNDECLARED（不门禁）
宿主 "unresolved" / "1.16-family" : UNPARSEABLE（宿主不可比较 → 放行 + WARN）

# legacy supports() 分类修复回归
bracket [1.20,) supports(1.20.4)=true（修复前恒 false）/ supports(1.16.5)=false
toml    [1.20,1.21) supports(1.20.4)=true / supports(1.21.1)=false
wildcard 1.20.x supports(1.20.4)=true

# 策略辅助
crossesMinorVersion([1.20,1.20.1] @1.20.4)=false（同次版本：可仍探测）
crossesMinorVersion(精确 1.16.5 @1.20.4)=true（跨次版本：建议跳过探测）
```

证据行原文（节选自 /tmp/sa37smoke/nexus-loader.log）：

```
[RESULT] [NexusLoader] [VERSION-GATE] synth-fabric-exact-1165.jar eco=fabric declared=[1.16.5] ranges=[] host=1.20.4 -> INCOMPATIBLE_VERSION (host outside every declared constraint; probe skipped (version quota issue, not a loader defect))
[INFO]   [NexusLoader] [VERSION-GATE] synth-fabric-bracket.jar eco=fabric declared=[] ranges=[[1.20,)] host=1.21.1 -> COMPATIBLE (host within declared MC constraint)
[WARN]   [NexusLoader] [VERSION-GATE] synth-fabric-unknown.jar eco=fabric declared=[%%weird%%] ranges=[] host=1.20.4 -> UNPARSEABLE (unparsed spec(s) [%%weird%%], conservative pass)
[WARN]   [NexusLoader] [VERSION-GATE] synth-fabric-exact-1165.jar eco=fabric declared=[1.16.5] ranges=[] host=unresolved -> UNPARSEABLE (host version not comparable, conservative pass)
```

**真实语料巡检**（`data/component_pool` + `data/heavy_pool` 全量，只读）：

```
[GATE-CORPUS] jars=72
[GATE-CORPUS] host=1.20.4 dist={COMPATIBLE=29, INCOMPATIBLE_VERSION=26}
[GATE-CORPUS] host=1.21.1 dist={COMPATIBLE=31, INCOMPATIBLE_VERSION=24}
[GATE-CORPUS] total INCOMPATIBLE_VERSION decisions=50 (crossMinor=35, sameMinor=15)
[GATE-CORPUS] UNPARSEABLE specs (conservative pass) = 0     # 池内全部真实区间语法均可解析
```

（72 jar 中 55 个声明了版本约束（55×2 宿主 = 110 次判定 = 60 COMPATIBLE + 50 INCOMPATIBLE），
其余 17 个无约束工件为 UNDECLARED 不门禁。逐条判定与宿主加载器自身的
depends 校验语义一致——fabric-loader / NeoForge 对 depends 不满足的 mod 同样拒绝加载；
完整清单 /tmp/sa37corpus_run.log。）

## REQUESTS

1. **内核接线（主代理，NexusKernel 非本代理文件）**：`runProbes` 的 quarantined 循环在
   `buildLoader` 之前插入门禁，INCOMPATIBLE_VERSION 不进探测。草案：
   ```java
   // for (ModArtifact a : quarantined) { hostResourceGate(); 之后、buildLoader 之前：
   if (ModScanner.checkVersionGate(a, baseVersion) == ModScanner.VersionGate.INCOMPATIBLE_VERSION
           && (!ModScanner.crossesMinorVersion(a, baseVersion) || skipCrossMinor)) {
       entries.add(artifactEntry(a, CompatVerdict.RECOGNIZED_ISOLATED,
               "INCOMPATIBLE_VERSION: host " + baseVersion + " outside declared MC constraint; probe skipped"));
       NexusLogger.result("NEXUS-MOD " + describe(a) + " -> INCOMPATIBLE_VERSION (probe skipped)");
       continue;
   }
   ```
   策略开关建议：`skipCrossMinor=true`（跨次版本硬跳过；同次版本仍探测，交翻译引擎桥接）。
   `CompatVerdict` 无 INCOMPATIBLE_VERSION 枚举值（非本代理文件）——要么新增枚举值（推荐，
   报告口径独立于 RECOGNIZED_ISOLATED），要么按上述草案映射 RECOGNIZED_ISOLATED + diagnostic。
   注意 HOST_DELEGATED 路径（fabric 宿主 `a.supports(baseVersion)`）仍走 legacy 判定：
   `>=1.20 <1.21` 等操作符合取区间 legacy `rangeCovers` 无法匹配（ModArtifact 非本代理
   文件）——若希望委托路径同样受益，可改为 `checkVersionGate(...) != INCOMPATIBLE_VERSION`
   或将 ModScanner 的判定引擎下沉到 core 供 ModArtifact 复用。
2. **EcosystemDetector 平行分类**（nexus/load/EcosystemDetector.java:1480-1489 有同款
   `>=`/`<` 前缀分类，UNKNOWN 回填路径的 declaredMcVersions/versionRanges 仍有同样的
   bracket 误分类；影响面小——仅 UNKNOWN 兜底回填工件——建议下轮对齐本修复口径）。
3. **真实语料观察（非缺陷，供配额侧参考）**：池内 jei-1.21.1-neoforge 与 ironchest-1.21
   的 neoforge.mods.toml 真实声明 `minecraft [1.21, 1.21.1)`（已开 jar 核实），宿主 1.21.1
   落在声明之外——门禁判 INCOMPATIBLE_VERSION(crossMinor=false)。若双端测试期望它们在
   1.21.1 宿主可用，属 mod 声明/配额问题而非门禁误判；同次版本策略（REQUESTS-1 开关）
   下仍会进探测。
4. **已知解析器边界（均落保守放行，无误杀风险）**：pre/rc 之间无细分序（`1.21-pre1` 与
   `1.21-pre2` 比较相等，边界场景不影响区间包含判定）；快照宿主（24w06a）不门禁。
