# Round 6 Agent 10 — R6-10/R6-11 waystones 依赖 stage 修复

- **STATUS**: DONE
- **Task**: waystones ×4 NCDFE `net.blay09.mods.balm.api.Balm` — balm-forge-1.20.1-7.3.44.jar 已在 data/components，但 runner stage 段未装入模组集（dispatch_plan R6-11，+4 槽预期）

## 根因（以证据定：选项 a — fetch/stage 未把 balm 装进模组集）
1. **NCDFE 证据**：results/dual_end/t3c_forge_failures.json — waystones-forge-1.20.1 在
   1.16.5/1.18.2/1.20.4/24w06a ×4 宿主 `FAILED_DIAGNOSED`，root =
   `ClassNotFoundException: net.blay09.mods.balm.api.Balm (nexus bay nexus-probe-waystones:
   not in own jars, kernel chain, or host loader)`（dual_*.json ×4 joint=BOTH_FAIL 同证）。
2. **窗口错位**：dual_end 缺省模组集 = 配额 manifest（data/round_v4_01.json）前 N 槽
   （dual_end_plan.py resolve_modset）。waystones 在 idx 15（neoforge idx 27），其
   mods.toml 声明依赖 balm 落在 idx 65/66（tag `dependency-of:waystones`）→ 16 槽窗口
   恒不含 balm → balm 从未进入 stage/{mods,plugins}。
3. **挂载链完好（排除选项 b）**：ModScanner.readForgeToml:286-297 解析
   `[[dependencies.<modId>]]` → ModArtifact.modDependencies（ModArtifact.java:48）；
   NexusKernel.buildLoader:886-929 v6 F5 挂载链（BY_MODID 同批精确生态匹配 +
   findPoolDependency `<home>/data/components` 池回退）均在。缺口仅是 stage 无候选：
   balm 不在批内，stage 又只有 data/mappings（无 data/components）→ 池回退亦不可达。
   fetch_round_v8.py 侧无缺口（balm 槽已记 manifest 且 master 流程已复制进 mods/）。
   真实 waystones/balm mods.toml 头实测为健康 `[[mods]]`（此前 `[ods]]` 显示为终端渲染伪影）。

## 修复（名下文件 scripts/dual_end_test_runner.sh；NexusKernel 未动；fetch_round_v8.py 无需改）
- **[0b] 新段（stage 源头）**：对 plan modset 逐 jar 解析 META-INF/mods.toml /
  neoforge.mods.toml `[[dependencies.<modId>]]`（ModScanner/EcosystemDetector 同口径：
  platform 剔除 minecraft/forge/neoforge/java、损坏 `[[mods]]` 表头容忍回退、
  dependencies.* 轮询、''' 多行块奇偶翻页）→ 从 data/components 池按
  文件名前缀候选 + modId+生态双实证定位依赖 jar（严于内核池回退：精确生态匹配，
  杜绝 curios-neoforge 误挂 Mekanism-forge 类跨生态污染）→ 写 stage_deps.json
  （附带配额 manifest sha1 记账）；未命中仅 WARN 不阻断（内核 "not present in batch" 同态）。
- **[1] 服务端 staging**：modset 复制后同批并入依赖 jar 至 $STAGE/mods
  （内核 buildLoader BY_MODID 挂载链由此获得候选）。
- **[2] 客户端端**：ClientHarness 调用追加 extras 参数（byMod 依赖 jar 绝对路径，
  舱内 jar URL 装载）——双端依赖可见性一致；feed 增第 4 列。
- **dry-run**：[0b] 在 dry-run 出口前执行 + staging 模拟打印（DEP-STAGED(sim)）。

## 验证（dry-run，未启动任何游戏进程）
- 解析语义单测 T1-T6 全 PASS（损坏表头/平台剔除/单行 '''/不可定位/异 mod 依赖表不泄漏/双 balm jar modId+eco）。
- 缺省 16 槽 dry-run（全五宿主）exit=0；关键输出：
```
dep-resolve: waystones-forge-1.20.1-14.1.21.jar -> balm-forge-1.20.1-7.3.44.jar (dep=balm, forge, sha1=dae7e647fc54)
依赖解析: 16 jar 扫描, 1 依赖 jar 定位 -> results/dual_end/stage_deps.json
-- dry-run staging 模拟（R6-11 依赖同批并入）: modset 16 + dep jars 1
   DEP-STAGED(sim) balm-forge-1.20.1-7.3.44.jar (for waystones-forge-1.20.1-14.1.21.jar, dep=balm, forge, sha1=dae7e647fc54)
===== DUAL-END DRY-RUN COMPLETE（资产齐备） =====   [exit 0, 无 FATAL]
```
- staging 块隔离实测：`modset staged: 16 files + 1 dep jars`，stage/mods 含
  balm-forge sha1=dae7e647fc54609e66e4f910931be65776352b72（=manifest 槽 65 记账）。
- 30 槽面回归：waystones-neoforge→balm-neoforge（sha1=be8a1146d9d5 ✓ 槽 66 记账）；
  supplementaries→FarmersDelight（池内 modId+eco 实证）；
  create/Mekanism/TConstruct/Morph 声明依赖正确 WARN-unresolved（池内无同生态 jar；
  jei 已在模组集内不重复并入）。显式 --modset 流同样命中 balm。
- 客户端 feed/参数构建实测：第 4 列绝对路径、`deps=1`、空列安全（bash 5.2 set -u）。
- 全量 dry-run 日志：/tmp/r610_final_dryrun.log（64 行，无 FATAL/Error/Traceback）。

## 纪律遵守
- 未 git / 未真实游戏启动（仅 dry-run + 隔离 staging 模拟）/ 未 build.sh / 未干扰混沌
  （进行中的 master_test_runner_v8 pid 17081 未受触碰；dual_end 仅读写 results/dual_end/）。
- 名下文件改动：scripts/dual_end_test_runner.sh（[0b] 新段 + [1] staging + [2] 客户端 extras + 头注释）；
  scripts/fetch_round_v8.py 零改动（stage 源头不在它）；NexusKernel 零改动。

## REQUESTS
- [初始] round6_dispatch_plan R6-11 行确认 → 已按其口径落地（stage 段依赖解析 + balm 同批装入）
- [后续建议] 真实双端复跑（等 master_v8 pid 17081 结束后由主控执行）验证 waystones ×4
  判定迁移（预期 server 端 ≥RECOGNIZED，目标 BOTH_FAIL→DUAL_OK/SERVER_ONLY +4）；
  balm 自身将作为 stage/mods 附带 artifact 被 BY_MODID 挂载（judge 按计划 modset 判定，不受影响）。
