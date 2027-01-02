# Round 1 Agent 16 — Documentation v9.6 Sync & Verification (Task R1-16)

STATUS: DONE

## 改动清单
1. `CHANGELOG.md`
   - 标题口径 `v1 → v9.5` → `v1 → v9.6`；v9.5 标题去掉"· 当前"。
   - 新增 `## v9.6（2027-01-01，Mixin 配置分片 + 运行时重映射 · 当前，Round 1 进行中）` 条目（对齐 v9.4/v9.5 粒度）：
     - 根因：`resources/nexus.mixins.json` 单配置在 obf 宿主 PREPARE 毒化（真实症状：`MixinApplyError FAILED during PREPARE` / target not found / `Sentinel marker MISSING` / `ReEntrantTransformerError`，无行号；证据锚 `src/nexus/mixin/MixinSupport.java`、`NexusMixinService.java`、`TitleScreenConfigPlugin.java`、`PresenceConfigPlugin.java`）。
     - 修复方向：core/title-obf/title-mojmap/server-obf 四分片动态注册 + `NexusIRemapper` + `runtime_mappings.tiny` + `-Dmixin.env.refMapRemappingFile`。
     - 验证强化：`[NEXUS-GUI-PROOF]` 特征日志 + xvfb 截图双验证、`VerifyError|APPLICATION_ERROR` 负面断言门禁、`NEGATIVE-GATE` 摘要行。
     - 调度：256+ 迭代子代理瀑布式（16 轮 × 16）执行计划。
     - 状态如实标注：Round 1 In Progress，代码尚未入树。
2. `DOCUMENTATION.md`
   - 标题 v9.5 → v9.6；§2 架构节在"MC 类型分离架构"后新增「Mixin 配置分片与运行时重映射（v9.6，Round 1 进行中）」小节（14 行，≤30 行），明确标注并行子代理交付面、尚未入树。
3. `tools/verify_docs.py` — 未改动（核查结论：可运行、错误可读，无 bug 需修，计数逻辑未动）。
   - 运行记录：改档前 `checked=142 references, missing=0` exit 0；改档后 `checked=151 references, missing=0` exit 0。
   - 构建缺失/异常场景实测（--docs 指向 /tmp 合成文档）：缺失文件引用 → `文件引用不存在: <path>（路径不存在）`；锚点越界 → `metric 锚点 X 出现在终态指标章节之外`；数值漂移 → `metric X 不一致: 文档=A 复算=B（来源）`；build/ 继承产物缺失（本仓库 build/ 实际不存在）→ `无法复算（inheritance_checker 输出无法解析出 …（map 未生成？））`；文档缺失 → `FATAL: 文档不存在` exit 2。全部可读，主代理可据此递增修正计数。
   - 本轮未改成员计数：改档时点文档值 28401 总成员 / 1895 手写与复算一致（并行子代理仍在改代码，数值会漂移）。

## REQUESTS
- 集成时需重跑 `python3 tools/verify_docs.py` 并同步成员计数（并行子代理正在改代码，计数在主代理集成阶段统一修正；任务基线口径 28352/1860 与当前树实测 28401/1895 已发生漂移，以集成时复算为准）。
- v9.6 条目中的分片文件名（nexus-core / nexus-title-obf / nexus-title-mojmap / nexus-server-obf mixins.json）与 `NexusIRemapper`、ScreenCapture 截图工具均为 SA-1.1/SA-1.2 交付面，故意未写 `tools/`、`src/` 路径前缀（尚未入树，写了会触发 verify_docs MISSING）；代码落地后集成阶段可补全路径引用。
