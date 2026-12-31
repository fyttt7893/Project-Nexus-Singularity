# T3-N VerifyError 运行时证据提取器 + 失败家族聚合增强

## 任务（2026-12-31 14:33 UTC 派发）
1. `scripts/extract_verify_constraints.py`：解析 `results/dual_end/work/*/nexus-report.json`（五宿主），
   正则提取 VerifyError 的 (值类型→期望类型) 约束对（stack[N]/locals[N] 两形态 +
   Incompatible argument to function / Bad local variable type / Bad return type 变体）
   → `results/dual_end/verify_constraints_all.tsv`；同时输出非 VE 家族分类计数
   → `results/dual_end/family_counts.json`
2. `scripts/family_delta.py`：对比两轮 family_counts.json（每家族减少量 + 新增失败清单 mod×host 粒度）
3. 立即跑真实数据产出 TSV（同时是 T3-A 静态分析的验收真值）；与 T3-C/T3-D 手工 TSV 并集去重
4. 家族内聚类：同 (value_type, expected_type) 跨 mod 聚合 → top 20 热点约束对表（本文件）
5. 输出本进度文件

## 独占目录（未越界）
- 新建：`scripts/extract_verify_constraints.py`、`scripts/family_delta.py`
- 新数据：`results/dual_end/verify_constraints_all.tsv`、`verify_constraints_all.json`、
  `family_counts.json`、`family_counts_r1.json`（基线快照）、`verify_constraints_union.tsv`
- 未改 src/、tools/、他人数据文件（T3-D 的 verify_constraints_nonforge.tsv 只读）

## 已完成（全部，2026-12-31 14:40 UTC）
### 1. 脚本用法
```bash
cd /home/z/my-project/nexus-baseline
# 提取（默认含客户端探针报告；--no-client 仅 nexus-report.json）
python3 scripts/extract_verify_constraints.py [--tag rN] [--md] [--top 20]
#   --tag rN  额外快照 family_counts_rN.json（每轮重跑后换 r2/r3...，保住基线供 delta 用）
#   --md      热点表输出 markdown（贴回本文件）
# 两轮对比（修复后重跑双端 → 量化进展）
python3 scripts/family_delta.py --old results/dual_end/family_counts_r1.json \
                                --new results/dual_end/family_counts.json \
                                [--md] [--json out.json] [--fail-on-new]
#   --fail-on-new：出现新增失败时 exit 3，可当门禁
# 完整重跑流水线（主代理）：
python3 scripts/extract_verify_constraints.py --tag r2        # 新基线前先快照旧轮
bash scripts/dual_end_test_runner.sh --hosts 1.16.5,1.18.2,1.20.4,1.21.1,24w06a
python3 scripts/extract_verify_constraints.py --tag r2        # 重提取（覆盖 family_counts.json）
python3 scripts/family_delta.py --old results/dual_end/family_counts_r1.json --new results/dual_end/family_counts.json
```

### 2. 当前数据统计（2026-12-31 14:37 首跑）
- 五宿主 80 artifact：FAILED_DIAGNOSED=55（与 MAIN.md 的 55/80 BOTH_FAIL 对齐）、NEXUS_LOADED=15、RECOGNIZED_ISOLATED=10
- **服务端**失败家族（顶层异常）：NCNFE=24、ITE=16、NSME=11、VERIFY_ERROR=2、ICCE=1、NSFE=1
  - ITE 根因细分：CNFE=10（jei/waystones 构造链缺类）、ICCE=5（Morph-1.16.5）、NSME=1（Mekanism@1.16.5）
- **VerifyError 约束对**：原始记录 服务端2 + 客户端15 条 → 去重 TSV 15 行 → **唯一 (值→期望) 对 = 3**
  - 服务端 VE 仅出现在 1.16.5（Clumps/TConstruct）；客户端探针五宿主全部命中 VE（每对×5 host）
  - 客户端探针（work/*/client/*/client-harness-report.json）是 VE 证据主来源，已默认并入（--no-client 剔除）
- 家族聚合同口径的缺口类清单（family_counts.json:missing_classes，NCNFE+ITE根因CNFE 计）：
  `net.mezzdev.config.api.Configs`×5、`net.blay09.mods.balm.api.Balm`×5、`net.minecraft.entity.Entity`×4、
  `ForgeChunkManager$LoadingValidationCallback`×4、`net.minecraft.command.ICommand`×4、
  `net.minecraftforge.client.model.generators.ModelFile`×4、`SRPCreativeTabs`×4、`net.minecraft.creativetab.CreativeTabs`×4 …

### 3. 热点约束对表（TSV 去重后唯一对=3，全部 5 宿主复现）
| # | value_type | expected_type | 行数 | 跨mod | 跨host | 形态 | 涉及mod |
|---|---|---|---|---|---|---|---|
| 1 | `com/blamejared/clumps/entities/EntityXPOrbBig` | `net/minecraft/entity/Entity` | 5 | 1 | 5 | Bad type on operand stack | Clumps-6.0.0.28.jar |
| 2 | `mekanism/common/ReloadListener` | `net/minecraft/server/packs/resources/PreparableReloadListener` | 5 | 1 | 5 | Bad type on operand stack | Mekanism-1.20.1-10.4.16.80.jar |
| 3 | `net/minecraft/block/FlowingFluidBlock` | `net/minecraft/block/Block` | 5 | 1 | 5 | Bad return type | TConstruct-1.16.5-3.3.4.335.jar |

site 明细（T3-A 验收用，verify_constraints_all.tsv）：
1. `Clumps.update(Lnet/minecraftforge/event/TickEvent$WorldTickEvent;)V @161` → 修复靶：
   `ExperienceOrbEntity` 桩必须 extends `net.minecraft.entity.Entity`（1.16.5 视图）
2. `Mekanism.addReloadListenersLowest(Lnet/minecraftforge/event/AddReloadListenerEvent;)V @5` → 修复靶：
   `PreparableReloadListener` 桩必须被 `mekanism/common/ReloadListener` 的继承链实现（forcedInterface）
3. `TConstruct.missingBlock(Ljava/lang/String;)Lnet/minecraft/block/Block; @862` → 修复靶：
   `FlowingFluidBlock` 桩必须 extends `Block` 桩（桩→桩继承，T3-A superRefs 链式求解的直接用例）

### 4. 与 T3-C/T3-D 手工数据差异（2026-12-31 14:37 检查）
- T3-C（Forge）`verify_constraints_runtime.tsv`：**尚不存在**（提取器已做自动探测，落地后重跑即并集）
- T3-D（非Forge）`verify_constraints_nonforge.tsv`：**已存在**，4 数据行（多宿主逗号展开后 13 行）
  - 并集 `verify_constraints_union.tsv`：auto 15 + manual 13 = 28 行，**重合 0 行**
  - 手工独有 3 对：`abu→ICommonPacketListener`（balm/waystones-neoforge）、
    `class_6575→class_5819`（c2me-fabric）、`ModelBuilder→ModelFile`（create-1.21.1）
  - 口径差异：T3-D 列为 value/expected/mod/host/ecosystem（**无 site 列**，host 逗号连接多宿主；
    自动 TSV 为 value/expected/mod/host/site，host 单值）。提取器已容错两种表头并展开多宿主
  - 语料差异：T3-D 的 4 个 mod 不在 dual_end work 目录内（来自其自有语料），故零重合属预期
- 交叉验证亮点：T3-D 手工的 `ModelBuilder→ModelFile`（create）与双端 create 的 NCNFE
  缺失类 `net.minecraftforge.client.model.generators.ModelFile`×4 一致 → 同一桩缺口两处证据

## 发现的问题
1. **客户端探针是 VE 证据主来源**：服务端 1.18.2+ 上 Clumps/TConstruct 先死于 NCNFE（桩类整个缺失），
   VE 到 1.16.5 才露头；客户端探针（EntrypointInvoker）五宿主全报 VE。若只看服务端报告会低估 VE 面。
2. **NCNFE 与 VE 同根**：Clumps 在 1.16.5=VE(Entity 可赋值链断)、1.18.2+=NCNFE(net.minecraft.entity.Entity
   整个没翻译)。superRefs 继承链修复预期同时削减 NCNFE(24)+VE(2)+ICCE(5=Morph)+ITE根CNFE(10) 四个面。
3. 工作树并非干净（任务描述称 @91df4a3 干净，实际见 `M src/nexus/gui/GuiNexusConfig.java`（T3-B 域）、
   `?? progress/T3-H.md`——并行子代理已开工所致，与 T3-N 无冲突，仅提示主代理 commit 前甄别归属。
4. 诊断字段被截断（约 700 字符，栈帧尾部丢失），不影响 Reason/Location 段提取（在截断点之前），
   但 NSME 深层根因栈可能不完整——family 计数不受影响。
5. T3-D 手工 TSV 的 expected/value 类型混用斜杠形态，与 JVM 原始消息一致，无需规范化；但 host 列语义
   （多宿主聚合）与自动 TSV 不同，union 已按展开处理。

## 下一步
1. **主代理重跑双端后**：`--tag r2` 快照 → `family_delta.py --old r1 --new r2` 量化 superRefs 修复效果
   （预期 NCNFE 大降、VE 归零或迁移为新形态——迁移会被"家族迁移"段捕获）
2. T3-C 的 `verify_constraints_runtime.tsv` 落地后重跑提取器刷新 union；若其含 site 列则可直接逐行对拍
3. T3-A 验收：静态约束求解输出的 (子类→超类) 边应覆盖本 TSV 3 对（或说明缺口），用
   `verify_constraints_all.json` 的 occurrences/sides 做逐 site 对拍
4. 若未来诊断出现未被家族表覆盖的新异常（OTHER>0），先查 classify_family 映射再决定是否扩族
