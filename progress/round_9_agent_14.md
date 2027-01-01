# Round 9 Agent 14 (SA-9.14 | Task R9-14) — 双端全量五宿主复跑前置核验

状态：DONE（分析+dry-run，未改任何源文件；禁 git/真实游戏/pkill 全程遵守）
执行窗：2027-01-01T16:02Z（混沌第二轮 ROUND 02 host=24w06a 进行中）

## 任务清单
- [x] ① 双端 dry-run 全量（无 --hosts，5 宿主×16 槽）：资产+staging+balm sidecar+DEP-STAGED 行核验
- [x] ② 16 槽全量时长/资源估算 + 混沌并行风险（错峰建议）
- [x] ③ dual_end_judge.py round9 口径复核（gate_literals 接入 / HARNESS-WIPEOUT 未及 dual 面）

## ① dry-run 全量结果（`bash scripts/dual_end_test_runner.sh --dry-run`，exit 0，日志 /tmp/r9_14_dryrun.log）
- **资产门禁 PASS**：5 宿主 server jar 全部 [OK sha1-OK]（1.16.5/1.18.2/1.20.4/1.21.1/24w06a）+ dist/nexus-loader.jar + client jar 1.20.4 + mappings=yes ×5；version_manifest 命中新布局。
- **模组集**：quota round_v4_01.json 前 16 槽，16/16 全部 OK sha1-OK（forge 全员，stage/mods）。
- **依赖解析（R6-11/R6-10 面）**：16 jar 扫描 → 1 依赖定位：`dep-resolve: waystones-forge-1.20.1-14.1.21.jar -> balm-forge-1.20.1-7.3.44.jar (dep=balm, forge, sha1=dae7e647fc54)`（sha1 命中配额 manifest 记账面）。
- **DEP-STAGED 行核验**：`DEP-STAGED(sim) balm-forge-1.20.1-7.3.44.jar (for waystones-forge-1.20.1-14.1.21.jar, dep=balm, forge, sha1=dae7e647fc54)` ——R6-10/R6-11 依赖 stage 链路在 dry-run 面正常出账。
- **sidecar 覆盖（R7-10 面）**：16 有 / 1 缺。**唯一缺失 = balm-forge-1.20.1-7.3.44.jar (dep)** ——SA-9-2（R9-2）sidecar 补写**尚未就位**（data/components、data/component_pool、nexus-quarantine 内 balm 两 jar 均无 .nexus-meta；16 槽模组集 sidecar 经 nexus-quarantine 回落（68/71）补齐）。SIDECAR-MISS(sim) 行已如实告警：forge 跨宿主槽 NSME 风险，主代理全量前须确认 SA-9-2 落地。
- **12 条 dep-unresolved WARN（不阻断）**：create(flywheel/ponder/jei)、Morph(ichunutil)、TConstruct(mantle/crafttweaker)、Mekanism(crafttweaker/curios/jei/jsonthings/wthit)。注意：其中 jei 实为批内自洽（jei 已在 16 槽内，WARN 属文件名探测跳过后的展示性误报，语义无害）；其余为池内真缺，与内核 "not present in batch" 同态。

## ② 16 槽全量时长/资源估算（混沌并行风险 → 强烈建议错峰）
- **典型时长**：历史全量基线（run_all.log，5 宿主×16 槽，pre-GUI 脚本版）235s；server Done 42/102/18/16/16s、SUMMARY ~2-4s、客户端 ~1s/mod。现脚本新增 GUI 段（每宿主 ~40-90s）+ [0]/[0b]+sidecar 对账一次性 ~60-90s + 每宿主 staging ~5-10s → **全量典型 8-15 分钟**；P95（1.18.2 慢 Done 102s + 单宿主 SUMMARY 迟到）~25-40 分钟。
- **尾部风险**：SUMMARY 不达（近期 dual_1.21.1.json 实例 roundSummary=False）→ 每宿主最多 +TIMEOUT_PROBE 900s；客户端单 mod 上限 300s×16=80min/宿主；GUI JVM 上限 180s。全超时理论天花板 ~9h（不现实，仅兜底标注）。
- **资源**：服务端 JVM -Xmx2200M+Meta768m（RSS 1.5-2.5G）；客户端/GUI JVM 串行小舱 ~0.2-0.4G。机器 **2 核 / 3.9G RAM（可用 ~3.1G）/ 无 swap / 磁盘余 2.1G**（stage 每宿主自清理 world+libraries，磁盘可承受）。
- **混沌并行风险（硬冲突）**：① **端口硬冲突**——chaos(master_v8) 与 dual_end 同用 25565/25575/25999，并行必致其中一方 server bind 失败；② 内存——双 2.2G 堆 > 3.1G 可用且无 swap → OOM-kill 风险，若混沌 server 被 OOM 击杀会伪装成 HARNESS-WIPEOUT，污染 chaos2 盯梢结论；③ 2 核 CPU 争用 → Done 600s 预算可能假超时。**错峰建议**：chaos2 ROUND 01 耗时 ~1m48s、16 轮约 ~30min，预计 ~16:35Z 收尾；主代理全量 dual_end 应在 chaos2 完成后（或明确调度空窗）启动，启动前核 runner.pid 无残留 + 25565 空闲。

## ③ dual_end_judge.py round9 口径复核
- **gate_literals 已接入（R3-1，复核通过）**：L64 `import gate_literals as gates`；BASE_LINE/BASE_EVIDENCE/CLIENT_VERDICT_LINE 均 re.escape(gates.*) 拼接；NEG_PATTERNS=gates.NEGATIVE_MARKERS（VerifyError/APPLICATION_ERROR）；GUI_PROOF_MARKERS=gates.GUI_PROOF_MARKERS（Env=CLIENT / F3 GUI 注入行 / [NEXUS-GUI-PROOF] / Mixin applied to）；控制台输出用 gates.NEGATIVE_GATE_TRIPPED_PREFIX / NEGATIVE_GATE_OK。`gate_literals.py --check` = OK（35 literals）；judge import 正常。判定链（NEG-GATE 最高优先 → SERVER_CRASH → BASE-VERSION → GUI 注入 → CLIENT/BOTH_FAIL → HOST_OK）与退出码（10=负面门禁）与契约一致。
- **HARNESS-WIPEOUT 分级未及 dual 面（已核验记录）**：dual_end_judge.py 与 dual_end_test_runner.sh 源码 grep "WIPEOUT" 均 False；该分级现仅存在于 master_test_runner_v8.sh（自灭跳段 + 连续 2 轮 abort）与 chaos_monitor.py（R7-7）。dual 面缺口：若 harness 自灭（server Done 但 NEXUS-MOD=0/probes=0 → 全 ABSENT_FROM_REPORT/NO_VERDICT），judge 只会判大量 BOTH_FAIL/CLIENT_ONLY + HOST_CLIENT_FAILURES，无自灭标签、无客户端段跳过——既白烧 16×300s 客户端预算，又把基建故障误记为模组失败。**建议主代理 R9 集成后补**：镜像 master_v8 的 WIPEOUT 前置检查（[1] 后若 NEXUS-MOD 行数=0 且 SUMMARY=0 → 宿主标 HARNESS-WIPEOUT、跳过 [2] 客户端段）。
- 附注：--round-summary 仅记录不参与判定链；近期 4 槽 1.21.1 实例 roundSummary=False 仍 HOST_OK，与 R4-1 未竟事项（探测线程收尾）一致，主代理判读 summary 时注意。

## 结论
dry-run 全绿可复跑；**唯一前置缺口 = balm sidecar（SA-9-2 未落地）**；全量须**错峰 chaos2（~16:35Z 后）**；judge round9 口径与 gate_literals 契约一致，HARNESS-WIPEOUT 分级为 dual 面已记录待补项。
