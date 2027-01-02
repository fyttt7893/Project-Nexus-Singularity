# Round 3 Agent 8（SA-3.8）— 双端测试依赖声明自动挂载加固

- **STATUS**: DONE
- **Task**: scripts/dual_end_plan.py 的 R6-11 依赖解析缺口加固（mods.toml/neoforge.mods.toml
  dependencies 声明 → 依赖池 modId 定位 → stage_deps.json），堵 waystones->balm 类
  「依赖槽在配额窗口外 → NCDFE ×4」根因。
- **名下文件**: 仅 `scripts/dual_end_plan.py`（+1 个结果产物 `results/dual_end/stage_deps.json`
  由脚本运行生成）。未动 src、未 git、未启动任何游戏进程。

## CHANGES（scripts/dual_end_plan.py，+约 420 行）

### 0. 前置事实核对（以证据定）
- 依赖解析原先**不在** plan.py，而是内嵌在 `scripts/dual_end_test_runner.sh` 的 [0b] heredoc
  （约 197-333 行）；plan.py 此前只做模组集解析 + 资产门禁。本次把解析能力以**可测试的
  Python 函数**落到 plan.py（runner 可直接消费，见 REQUESTS#1）。
- heredoc 版 4 个实缺口（已逐一加固）：
  1. **表头行尾注释未容忍**：`[[mods]] #mandatory`（jei 真实 jar 实测）被 `^\[\[(.*?)\]\]\s*$`
     漏掉 → 整个 mods 表丢失 → `scan_forge` 返回 None → jei 的 mezz_config 依赖**从未被声明**、
     池索引也漏掉 jei；
  2. modId 匹配仅 `fn.lower()` + `key + "-"` 文件名前缀，无别名/displayName 通道；
  3. `mandatory` / `versionRange` 完全未解析（kv 正则只认 `k = "v"` 字符串，读不到
     `mandatory=true` 布尔）→ 可选依赖被当成缺失、版本区间被忽略；
  4. 无传递依赖、无环检测、无缺失记账（未命中仅 print，judge 无从呈现）。

### 1. modId 匹配加固（大小写不敏感 + 别名表 + displayName 索引）
- `_norm_id()`：小写 + 剔除 `_ - .` 等分隔符 → `FarmersDelight`/`farmers-delight`/
  `farmers_delight` 全等价；`_norm_id(e["modId"]) in keys or _norm_id(e["displayName"]) in keys`。
- `MODID_ALIASES`（仅"真实不同名"的常见缩写/改名，分隔符差异由归一化覆盖）：
  `jei↔justenoughitems`、`rei↔roughlyenoughitems`、`tconstruct↔tinkersconstruct`、
  `yacl↔yetanotherconfiglib`、`clothconfig→clothconfiglib`、`ccl↔codechickenlib`、
  `cofhcore↔cofh`、`immersiveengineering↔ie`、`farmersdelight→farmingdelight`。
- **命中顺序严→松**（杜绝跨 mod/跨生态误挂）：① modId/displayName 归一化精确等值 →
  ② 别名兜底（仅当①全池无命中，避免 Mekanism 被 MekanismGenerators 顶替类风险）→
  ③ 文件名前缀预探测（内核 findPoolDependency 同构）**仍需①/②元数据实证** →
  ④ 生态双实证（forge/neoforge 精确匹配）。`resolvedBy` 记录命中通道（modid/alias）。

### 2. mandatory / versionRange 解析
- kv 正则扩为 `_KV_STR`（字符串）+ `_KV_BARE`（裸布尔/数字，容忍行尾 `#mandatory` 注释）。
- `_dep_mandatory()`：mods.toml 的 `mandatory` 布尔优先；neoforge.mods.toml 走 `type=required/optional`。
  **mandatory=false 不计入缺失**，单列 `optionalUnresolved`（命中仍正常并入）。
- `_range_satisfies()`：`[a,b] [a,b) (a,b] (a,b) [a,) [a]` + 精确版 + 逗号并集；
  版本未知/`${file.jarVersion}` 占位符/不可解析区间一律 **fail-open**（不误杀）。
- 多候选时**优先满足区间者**，其次最高版本；仅剩不满足候选时仍并入但打 `versionOk=false`
  （stdout 打 `range-UNSATISFIED`），不静默吞掉版本冲突。

### 3. 传递依赖递归（深度上限 3 + 环检测 + 记忆化）
- `resolve_dependencies()` 递归 `visit()`：modset=depth0，直接依赖 depth1…上限
  `DEP_MAX_DEPTH=3`（`--dep-max-depth`，0 等价 1=仅直接依赖）。
- **环检测**：递归栈 `stack` 含 (normModId, eco)，命中即记 `cycles`（含自环），不无限递归。
- **记忆化**：`(normModId, eco)` → 已解析状态，跨 mod 共享依赖只定位/并入一次，
  `byMod` 保留多归属（`shared=true`）；超上限依赖记 `depthLimited`（不静默丢弃）。

### 4. 缺失记账（供 judge 呈现）+ 兼容性
- `stage_deps.json` schema（**超集向后兼容** runner [1]/[2] 消费的
  `stageFiles[].{file,path,eco,dep,sha1,for}`）：
  `generatedAt / modsetCount / byMod / stageFiles / missingDependencies /
   optionalUnresolved / cycles / depthLimited / stats`。
- `missingDependencies[]` 每项：`{mod, dep, eco, depth, mandatory, versionRange, ordering, side,
  reason, candidates[]}`；`reason` ∈ `not-found | eco-mismatch | modid-mismatch | empty-modid`，
  `candidates` 给出诊断线索（如池内只有 curios-neoforge 而声明 forge）。
- 依赖缺失**不改变退出码**（与内核 "not present in batch" 同态），但进
  `plan.json.dependencies` + `plan.json.warnings`（`DEP-MISSING:/DEP-CYCLE:/DEP-DEPTH-LIMIT:`）。
- `plan.json` 新增 `dependencies` 段（stats/byMod/stageFiles/missingDependencies/…），
  即使 stage_deps.json 被下游覆盖，judge 仍能从 plan.json 取到缺失清单。

### 5. CLI
- `--deps-out <path>`（默认 `results/dual_end/stage_deps.json`；空串=只进 plan.json）
- `--no-deps`（跳过依赖解析）；`--dep-max-depth N`（默认 3，合法 0..8）
- `--dry-run`（兼容参数：计划构建本身即 dry-run，不启动任何进程）
- 依赖解析异常被捕获降级（`DEPS-RESOLVE` 告警），**不改变资产门禁语义**。

## RUN

### R1 py_compile
```
$ python3 -m py_compile scripts/dual_end_plan.py
PY_COMPILE=PASS
```

### R2 合成 fixture 回归（13 项，/tmp/sa38_fix，未触碰仓库 src）
```
PASS T1  传递深度上限3 staged=[('beta', 1), ('gamma', 2), ('delta', 3)] limited=[('epsilon', 4)]
PASS T1b max-depth=1 仅直接依赖
PASS T2  环检测 cyc1<->cyc2 cycles=[{'mod': 'cyc2-1.0.jar', 'dep': 'cyc1', 'eco': 'forge', 'depth': 2, 'mandatory': True}] staged=['cyc2']
PASS T3  别名兜底 Tinkers-Construct->tconstruct（resolvedBy=alias）
PASS T3b 别名 ie->immersiveengineering
PASS T3c displayName 索引 JustEnoughItems->jei（精确层 resolvedBy=modid）
PASS T3d 依赖已在模组集 -> inModset 不重复并入
PASS T4  版本区间优选 libv-1.5（声明 [1.0,2.0)，池内 0.9/1.5）
PASS T5  区间不满足 versionOk=false 仍并入（池内仅 3.0）
PASS T6  mandatory=false 不计缺失（optionalUnresolved 单列）
PASS T7  生态不符 reason=eco-mismatch + candidates（池内仅 neoforge 版）
PASS T8  共享依赖去重（stageFiles 1 条 / byMod 双归属）
PASS T9  stats 一致性
ALL_PASS
```

### R3 真实池 dry-run（默认 16 槽 / 全五宿主，`python3 scripts/dual_end_plan.py --dry-run`）
```
-- R6-11 依赖解析（mods.toml/neoforge.mods.toml -> 依赖池 modId+生态双实证）
   dep-resolve: waystones-forge-1.20.1-14.1.21.jar -> balm-forge-1.20.1-7.3.44.jar (dep=balm, forge, depth=1, sha1=dae7e647fc54, range-OK)
   dep-in-modset: Mekanism-1.20.1-10.4.16.80.jar -> jei-1.20.1-forge-15.75.0.244.jar (dep=jei, forge, 内核同批挂载)
   dep-in-modset: create-1.20.1-6.0.8.jar -> jei-1.20.1-forge-15.75.0.244.jar (dep=jei, forge, 内核同批挂载)
   WARN dep-missing: create-1.20.1-6.0.8.jar -> flywheel (forge, mandatory, range=[1.0.0,2.0), reason=not-found)
   WARN dep-missing: create-1.20.1-6.0.8.jar -> ponder (forge, mandatory, range=[0.8,), reason=not-found)
   WARN dep-missing: Morph-1.16.5-10.2.1.jar -> ichunutil (forge, mandatory, range=[10.7.0,11), reason=not-found)
   WARN dep-missing: jei-1.20.1-forge-15.75.0.244.jar -> mezz_config (forge, mandatory, range=[0.6.10,1.0.0), reason=not-found)
   dep-optional: Mekanism-1.20.1-10.4.16.80.jar -> crafttweaker / curios / jsonthings / wthit（optional，不计缺失）
   dep-optional: jei-1.20.1-forge-15.75.0.244.jar -> mezz_config_gui (forge, optional, range=[0.7.2,0.8)) 未命中（不计缺失）
   依赖解析: 9/16 jar 扫描, 池 35 jar 索引, 声明 12, 并入 1, 模组集内 2, 缺失 4（强制）/5（可选）, 环 0, 深度截断 0 -> results/dual_end/stage_deps.json
```
- waystones->balm 仍精确命中（sha1=dae7e647fc54 = 配额槽 65 记账，range-OK）。
- jei 现被正确扫描（旧版整表丢失），其 mandatory 依赖 mezz_config 进入 `missingDependencies`。
- `results/dual_end/stage_deps.json` 已含 `missingDependencies`（4 条强制缺失，带 reason/candidates）。
- 退出码 2 **来自既存资产缺口**（本沙箱 `mods/` 为空，MITE/BTW-dropin/TConstruct 三 jar 不在任何
  候选池）；`--no-deps` 对照跑缺失清单完全一致 → 与本次改动无关（未新增任何硬性 missing）。

### R4 真实传递依赖（neoforge，显式 modset）
```
$ python3 scripts/dual_end_plan.py --dry-run --slots 1 \
    --modset sophisticatedbackpacks-1.21.1-3.26.27.2292.jar,waystones-neoforge-1.21.1-21.1.48.jar \
    --plan-out /tmp/sa38_p2.json --deps-out /tmp/sa38_d2.json     # exit 0
   dep-resolve: sophisticatedbackpacks-...jar -> sophisticatedcore-1.21.1-1.5.53.2551.jar (dep=sophisticatedcore, neoforge, depth=1, sha1=d5b352678d53, range-OK)
   dep-resolve: sophisticatedcore-1.21.1-1.5.53.2551.jar -> jei-1.21.1-neoforge-19.76.1.484.jar (dep=jei, neoforge, depth=2, sha1=fddcd847175d, range-OK)
   dep-resolve: waystones-neoforge-1.21.1-21.1.48.jar -> balm-neoforge-1.21.1-21.0.68.jar (dep=balm, neoforge, depth=1, sha1=be8a1146d9d5, range-OK)
   依赖解析: 2/2 jar 扫描, 池 35 jar 索引, 声明 5, 并入 3, 模组集内 0, 缺失 1（强制）/1（可选）
```
- 真实 **depth=2 传递依赖**命中（backpacks→sophisticatedcore→jei-neoforge），
  balm-neoforge sha1=be8a1146d9d5 与 R6-10 记录（槽 66 记账）一致。

### R5 兼容性与降级
- `--help` 正常；`--no-deps` 不写 stage_deps.json；`--deps-out ""` 只进 plan.json。
- 依赖解析异常路径：捕获后追加 `DEPS-RESOLVE` 告警并继续（资产门禁语义不变）。
- runner [1] staging / [2] 客户端 extras 消费的 `stageFiles[].{file,path,eco,dep,sha1,for}`
  键全部保留（`path` 为 ROOT 相对路径，与旧 heredoc 一致）。

## REQUESTS
1. **[runner 接线，非我名下]** `scripts/dual_end_test_runner.sh` 的 [0b] heredoc（197-333 行）
   现在会**覆盖** plan.py 写出的 stage_deps.json（旧弱版解析）。建议其 owner 删除该 heredoc，
   直接消费 plan.py 的 `--deps-out`（默认路径即 `$DEPS_JSON`），或在 [0b] 处改调
   `python3 scripts/dual_end_plan.py --deps-out "$DEPS_JSON" --plan-out "$PLAN_JSON"` 的等价入口。
   过渡期 judge 可改读 `plan.json.dependencies`（不被覆盖，已含 missingDependencies）。
2. **[judge 呈现，非我名下]** `scripts/dual_end_judge.py` 目前完全不读 stage_deps.json/plan.dependencies。
   建议在 per-mod 判定旁渲染 `missingDependencies`（mod → dep / eco / reason / candidates），
   使 "依赖 jar 缺失" 与 "mod 自身失败" 可区分（NCDFE 归因）。
3. **[环境]** 本沙箱 `mods/` 为空且 data/component_pool 缺 MITE-dropin/BTW-dropin/TConstruct 三 jar，
   导致 16 槽 dry-run 退出码 2（既存，与本次改动无关）。若需 exit 0 复跑，需先恢复
   `fetch_round_v8.py` 的落盘（把配额槽 jar 复制进 mods/）。
4. **[可选增强]** fabric.mod.json `depends` 面未纳入（与 R6-11 口径一致，仅 forge/neoforge）；
   若后续双端要覆盖 fabric 家族的传递依赖，可在 `TOML_ENTRIES` 旁加 fabric 解析分支（同一递归框架可直接复用）。
