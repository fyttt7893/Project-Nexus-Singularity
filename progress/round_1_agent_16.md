# Round 1 Agent 16 — 文档同步 V9.7（真实客户端截图验证设计）

STATUS: DONE（文档面；verify_docs missing=0）

## CHANGES（仅拥有文件；零 git 操作、零代码改动、零游戏测试）

1. `docs/real_client_gui_proof.md`（**新增**，V9.7 设计文档）
   - §1 背景与边界：v9.6 GUI 证据对象 = ClientHarness 桩 TitleScreen（四 obf 宿主
     `guiProofOk=false`，`results/dual_end/summary.json`），`ANALYSIS_REPORT.md` §6.1
     边界 → v9.7 以真实 Mojang 客户端关闭。
   - §2 三件套职责表：`scripts/fetch_real_client.py`（piston-meta → client jar +
     libraries + assets，SHA1 幂等，产出 classpath.txt/launch.properties）、
     `scripts/real_client_gui_test.sh`（五阶段、退出码 0/1/2/64、环境变量）、
     `tools/xwd2png.py`（XWD1 大端头 → Pillow PNG，nonblank 仅打印）。
   - §3 执行流水线 `[1/5]`..`[5/5]`（Xvfb `-fbdir`、javaagent 启动参数全量、5s 轮询
     早停标记、PROOF 后 8s 截图）。
   - §4 目标重映射机制：`mixin.env.remapRefMap`（= `MixinEnvironment$Option.REFMAP_REMAP`）
     → `MixinConfig` 载入 refmap JSON → `RemappingReferenceMapper.of` 绑定
     `RemapperChain` → PREPARE 期 `DeclaredTarget.of(String)` → `MixinInfo.remapClassName`
     → `MixinConfig.remapClassName` → `MemberInfo.remapUsing(RemapperChain)` →
     `NexusIRemapper.map*`（TitleScreen→fof）；挂载点 `MixinSupport`（init 后、
     addConfig 前、仅混淆宿主）；数据源 `runtime_mappings.tiny` 203 条。
     **如实注记**：树内 title-obf 分片为硬 obf 目标（`remap=false`）且配置无 refmap
     键——无 refmap JSON 时 Mixin 回落默认 mapper，该链不参与目标名解析。
   - §5 红线断言清单（六条零容忍 + 轮询早停标记）；§6 产物/JSON 字段；§7 状态、
     设计缺口与 REQUEST。
   - 全部调用链为 `lib/sponge-mixin.jar`（fabric fork `0.17.5+mixin.0.8.7`）javap
     字节码实测，非引述 Mixin 文档。
2. `CHANGELOG.md`
   - 标题 `v1 → v9.6` → `v1 → v9.7`；口径声明补 v9.7 证据源（tools/resources 实查 +
     javap）；v9.6 标题去掉"· 当前"。
   - 新增顶部条目 `## v9.7（2027-01-02，真实客户端 GUI 证明链 · 当前，Round 1 进行中）`：
     动机、三件套、目标重映射机制（含如实注记）、红线断言清单、`[NEXUS-TITLE-MIXIN]`
     旁证、状态（设计入档、**不宣称 PASS**、设计缺口、门禁 1/3 在途红项定位）。
3. `DOCUMENTATION.md`
   - 标题 v9.6 → v9.7；§2 新增「目标重映射调用链（v9.7 补注）」段；§5.4 补「v9.7
     边界补齐」交叉引用；新增 §5.5「真实客户端 GUI 证明链」（三件套表、产物、
     红线断言清单表、状态如实）。
   - 终态指标节：锚点值按在途复算回填（见 VERIFY），口径注记改为「v9.7 Round 1
     在途快照」并定位门禁 1/3 在途红项文件。
4. `ANALYSIS_REPORT.md`
   - §6.1 诚实边界更新（v9.7 证明链设计入档、真实客户端结论仍待真跑存证）；
     §7 语料清单补 `docs/`、`real_client/` 两目录并补 tools/scripts 行的新组件
     （语料块内文件名不加反引号，避免被当目录校验）；终态指标表由单行粘连
     修复为标准多行表并回填复算值。
5. `tools/verify_docs.py` — **未改动**（规则核查：文件引用/锚点复算/语料块三类
   校验均可运行、错误可读；本轮无需改规则）。

## VERIFY

`python3 tools/verify_docs.py`（改档前基线 `checked=225 references, missing=9`
——并行子代理在途落码致 5 项指标漂移；按任务约束只改文档数字匹配代码）。
改档后终态（最后一次回填后立即复跑；在途漂移期间共回填 6 次，均为 exit 0）：

```
  [ok] ANALYSIS_REPORT.md:207 methods.total = 30651（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:208 methods.stateful = 1583（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:209 methods.recorded = 25494（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:210 methods.handwritten = 3571（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:211 coverage.percent = 99.990（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:212 bodies.empty = 3（tools/coverage_checker.py 复算一致）
  [ok] ANALYSIS_REPORT.md:213 files.scanned = 7788（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] ANALYSIS_REPORT.md:214 findings.EMPTY_BODY = 0（…复算一致）
  [ok] ANALYSIS_REPORT.md:215 findings.LITERAL_BODY = 2（…复算一致）
  [ok] ANALYSIS_REPORT.md:216 findings.UOE = 0 / :217 NOT_IMPL = 0 / :218 MARKER = 0（…复算一致）
  [ok] ANALYSIS_REPORT.md:219 findings.EMPTY_CTOR = 1（tools/ast_analyzer.py（JSON 报告） 复算一致）
  [ok] DOCUMENTATION.md:404 files.scanned = 7788（…复算一致）
  [ok] DOCUMENTATION.md:405 coverage.percent = 99.990（…复算一致）
  [ok] DOCUMENTATION.md:406 bodies.empty = 3（…复算一致）
  [ok] DOCUMENTATION.md:407 methods.total = 30651（…复算一致）
  [ok] DOCUMENTATION.md:408 methods.stateful = 1583（…复算一致）
  [ok] DOCUMENTATION.md:409 methods.recorded = 25494（…复算一致）
  [ok] DOCUMENTATION.md:410 methods.handwritten = 3571（…复算一致）
checked=273 references, missing=0
```

exit 0。说明：在途漂移在本轮内持续发生（total 30429→30449→30588→30607→30622→30624→30630→30651，
LITERAL_BODY 1→2），文档锚点以最后一次复算为准；集成期仍需主代理重跑回填
（见 REQUESTS #1）。

## REQUESTS

1. **集成期重算回填**：并行子代理仍在落码，成员/六类计数会继续漂移；集成时重跑
   `python3 tools/verify_docs.py` 并回填两文档终态指标节（锚点不动）。门禁 1/3
   当前在途红项：LITERAL_BODY 2 处 `src/nexus/render/opengl/OpenGLRendererBridge.java`
   （degradedAvailable，行 296）/ `src/nexus/translate/nsme/NsmeBridgeRegistry.java`
   （priority，行 87）、EMPTY_CTOR 1 处 `src/org/bukkit/Registry.java`
   （SimpleRegistry，行 316）——非本代理拥有文件，未改代码。
2. **`scripts/real_client_gui_test.sh` 设计缺口**：复用既有可用 `DISPLAY`（`xdpyinfo`
   成功）时 `FB_DIR=""` → 第 5 阶段截图分支跳过 → `SHOT_OK=0` → 必 FAILED。有显示
   环境需改走 xwd / `tools/ScreenCapture.java` 兜底（无头 CI 不受影响）。
3. `tools/xwd2png.py` 的 `nonblank` 占比仅打印不判定——建议评估纳入判定，封堵
   "空白大截图 >50KB 也算通过"的盲区。
4. 脚本内字面量（`[NEXUS-GUI-PROOF]` / `VerifyError|APPLICATION_ERROR`）与
   `scripts/gate_literals.py` 契约同义但未接单一来源，建议与 master/judge/modpack
   runner 同契约接入。
5. refmap JSON 裁定：`mixin.env.remapRefMap=true` 仅在配置有非默认 refmap JSON
   （`refmap` 键或插件 `getRefMapperConfig()`）时经 `RemappingReferenceMapper`
   接入 `RemapperChain`；当前 title-obf 分片硬 obf 目标 + `remap=false` 不依赖该链。
   若要让 `remap=true` 的 mojmap 目标在真实客户端上走运行时重映射，需补 refmap JSON
   ——接入与否请主代理裁定（文档已如实注记两种状态）。
6. 真跑存证：`real_client/1.21.1/` 缺 `classpath.txt`/`launch.properties`（需先
   `python3 scripts/fetch_real_client.py --version 1.21.1`），树内无
   `real_client_gui.json` 产物；真跑后请回填 CHANGELOG v9.7 状态段（当前"不宣称 PASS"）。
