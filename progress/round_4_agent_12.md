# SA-4.12 NSME 报告门禁接入混沌主控 —— Round 4 进度

- 代理：SA-4.12（Round 4）
- 拥有文件（仅此一份）：`scripts/master_test_runner_v8.sh`（701 → 776 行）
- JDK：`/home/z/my-project/tools/jdk21`（本次**零 Java/JVM 改动**，冒烟纯 bash+python，未启动游戏）
- 未做 git 操作；冒烟全部在 `/tmp/sa412_smoke` 桩路径，**未触碰** `results/master_v8*` 与真实轮目录
- 注意：混沌主线正在运行（pid 5275，Round 02），本次改动经 rename 原子替换（新 inode），运行中实例继续读旧 inode 不受影响；**接线自下一次主控启动生效**

## STATUS

**DONE** — NSME 报告门禁已接入混沌主控：每轮归档后（`real_client_gui_slot` + cp 归档之后）调用 SA-2.3 的 `scripts/nsme_report.py` 对本轮 `nexus-loader.log` 产出 `results/round_N/nsme_report.json`；`nsmeResolved/nsmeUnresolved` 计数从 JSON 读（缺省 0）进轮末汇总行与 MASTER SUMMARY。`bash -n` 通过；0-JVM 冒烟 7 段全绿（含合成 20 行 `[NSME-RESOLVE]` 正常态 / 无匹配行 / 缺日志 / 缺工具四态 + chaos_monitor 正则兼容性回归）。

## CHANGES（`scripts/master_test_runner_v8.sh`）

1. **L22-25 头部步骤说明 8.5**：登记 NSME 报告门禁步骤与契约（无匹配行 exit 0 继续；`--fail-on-unresolved` 暂不启用）。
2. **L248-292 新增 `nsme_report_slot()` 函数**（紧随 `real_client_gui_slot` 定义之后，L257-258 全局初始化 `NSME_RESOLVED/NSME_UNRESOLVED=0`）：
   - 调用：`python3 scripts/nsme_report.py "$RDIR/nexus-loader.log" --json "$RDIR/nsme_report.json"`（人读全文重定向 → 同目录 `nsme_report.txt`，master 日志只留一行计数，避免 Top-20 表刷屏）；
   - 计数一律从 JSON 读（内嵌 `json.load`，缺失/损坏 → `0 0`），再导出 `NSME_RESOLVED/NSME_UNRESOLVED`；
   - **恒 return 0**（与 `real_client_gui_slot` 同律）：`SKIP(no-tool)`（工具缺失）/ `SKIP(no-log)`（本轮无 loader 日志）/ `WARN rc≠0`（观察模式不判失败）均只进 master_v8.log，不写 failures.txt、不碰退出码面、不中断整轮；
   - `--fail-on-unresolved` 未传入（先观察分布）。
3. **L684-686 调用点**：归档块（`real_client_gui_slot` → `cp nexus-loader.log "$RDIR/…"` → `host.txt`）之后、轮末负面复核之前——保证输入 `$RDIR/nexus-loader.log` 已就位，且 neg_trip 早退时 NSME 证据已落盘。
4. **L715-717 轮末汇总**：`===== ROUND NN FINISHED (host=… proto=…) =====` **保持原格式不动**（它是 `scripts/chaos_monitor.py` `RE_ROUND_FIN` 锚定契约，非本代理名下不可改），计数以独立行追加：`NSME-ROUND NN: nsmeResolved=… nsmeUnresolved=… (json=…/nsme_report.json)`。
5. **L723-754 MASTER SUMMARY python 块**：round/TOTAL 原行字节级不动（`RE_MS_ROUND`/`RE_MS_TOTAL` 锚定契约），块内新增从各轮 `results/round_<N>/nsme_report.json` 读计数（`int(k)` 映射非零填充轮号，缺省 0），循环后追加 digest：`NSME round NN: nsmeResolved=… nsmeUnresolved=…` × N + `NSME TOTAL: … rounds=N`。

## SMOKE（0-JVM；桩根 `/tmp/sa412_smoke`，`scripts/nsme_report.py` 为仓库原件字节拷贝；harness 从**改后脚本**抽取函数/汇总行/python 块执行）

合成日志：`results/round_7/nexus-loader.log` = **20 行 `[NSME-RESOLVE]`**（14 RESOLVED + 6 MISS：SRG_CHAIN_NOT_ARMED×2 / DELETED_ON_HOST×2 / API_GAP×1 / EXHAUSTED×1，含 hint 内嵌 `owners=[…] descs=[…]` 伪键行与 1 条无 hint MISS）+ 噪音行；桩 `summary.csv`（round 7 两行 + round 8 一行）。

```
$ bash -n scripts/master_test_runner_v8.sh            # 改后（安装前后各验一次）
BASH_N=OK
$ bash /tmp/sa412_smoke/harness.sh
== A. 正常轮：20 行 [NSME-RESOLVE]（14 RESOLVED + 6 MISS） ==
   NSME-REPORT: nsmeResolved=14 nsmeUnresolved=6 (json=results/round_7/nsme_report.json txt=results/round_7/nsme_report.txt)
  [OK] slot rc=0（恒 return 0）
  [OK] counts from JSON: nsmeResolved=14 nsmeUnresolved=6
  [OK] json written / txt written
  [OK] json payload resolved=14 unresolved=6 gaps={'DELETED_ON_HOST': 2, 'SRG_CHAIN_NOT_ARMED': 2, 'API_GAP': 1, 'EXHAUSTED': 1}
== B. 无匹配行轮（契约：exit 0 继续，计数 0/0） ==
  [OK] slot rc=0（无匹配行不判失败）   [OK] counts 0/0（缺省 0）   [OK] report says no matching lines
== C. 缺日志轮（SKIP(no-log)，rc=0，计数 0/0） ==
NSME-REPORT: SKIP(no-log) results/round_8/nexus-loader.log absent（本轮无 loader 日志，不判失败）
  [OK] slot rc=0 / counts 0/0 / SKIP(no-log) logged
== D. 缺工具轮（SKIP(no-tool)，rc=0） ==
  [OK] slot rc=0 / SKIP(no-tool) logged
== E. 轮末汇总行（FINISHED 原格式 + NSME-ROUND 追加行） ==
===== ROUND 07 FINISHED (host=1.21.1 proto=767) =====
NSME-ROUND 07: nsmeResolved=14 nsmeUnresolved=6 (json=results/round_7/nsme_report.json)
  [OK] FINISHED 行原格式未变   [OK] NSME-ROUND 07 追加行带计数
== F. MASTER SUMMARY python 块 ==
    round  7: FUNCTIONAL  0 / LOADED  1 / FAILED  1 / TOTAL 2
    round  8: FUNCTIONAL  0 / LOADED  1 / FAILED  0 / TOTAL 1
    TOTAL: FUNCTIONAL 0 / LOADED 2 / FAILED 1 / ROWS 3
    NSME round  7: nsmeResolved=14 nsmeUnresolved=6
    NSME round  8: nsmeResolved=0 nsmeUnresolved=0        ← 无 JSON 轮缺省 0
    NSME TOTAL: nsmeResolved=14 nsmeUnresolved=6 rounds=2
  [OK] round 行原格式未变 / NSME round 7 digest / NSME round 8 缺省 0 / NSME TOTAL 行
== G. chaos_monitor.py 锚定正则兼容（import 真实模块校验） ==
  [OK] round/TOTAL 行与原脚本输出字节级一致（diff 空）
  [OK] RE_ROUND_FIN 仍匹配 FINISHED 行（groups=('07', '1.21.1', '767')）
  [OK] NSME-ROUND 行不被任何锚定正则误吞
  [OK] MASTER SUMMARY NSME digest 行不干扰 RE_MS_ROUND/RE_MS_TOTAL/RE_TALLY

SMOKE_RESULT: FAILS=0

$ python3 scripts/nsme_report.py results/round_7/nexus-loader.log --fail-on-unresolved --top 0 >/dev/null 2>&1; echo $?
3        # 门禁开关本身可用（exit 3），本轮接线刻意未启用——先观察分布
```

安装方式（运行中主控安全）：`cp 改后件 scripts/.tmp && chmod 775 && mv -f` → rename 换新 inode（138887→147979），`bash -n` + `cmp` 复核通过；pid 5275 的 fd 255 仍指旧 inode，继续按原逻辑跑完本轮次序列。

## REQUESTS

1. **【Round 5+ 建议】`--fail-on-unresolved` 启用路径**：定点清除后如需硬门禁，建议加环境开关（如 `NEXUS_NSME_FAIL_ON_UNRESOLVED=1`）再传入，并可按 gap 类别白名单（API_GAP / SRG_CHAIN_NOT_ARMED 等）豁免——本轮按任务要求保持纯观察。
2. **【非本代理名下，供属主参考】`scripts/chaos_monitor.py` 既有现象**：`RE_MS_ROUND` 对主控 `%2d` 单位数行（`FUNCTIONAL  0`，两位空格）本就不匹配（冒烟中实测，与本次改动无关、本次未引入）；若需监控摘要行可把 `FUNCTIONAL (\d+)` 放宽为 `FUNCTIONAL\s*(\d+)`。本轮已保证新增 NSME 行不被任何锚定正则误吞。
3. **【下次混沌主线跑完后的验收点】**：每轮 `results/round_N/nsme_report.json` + `nsme_report.txt` 就位；`results/master_v8.log` 每轮一条 `NSME-ROUND NN: …`；末尾 MASTER SUMMARY 出现 `NSME round …`/`NSME TOTAL` digest。若某轮 NSME 全 0 且 txt 显示 no matching lines，说明该轮日志未带 SA-1.5 结构化行，应查 loader 侧而非本接线。
