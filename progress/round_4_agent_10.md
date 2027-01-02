# SA-4.10 Round 4 — master_test_runner_v8 真实 GUI 钩子语法与路径实测

- 代理：SA-4.10（Round 4）
- 拥有文件：`scripts/master_test_runner_v8.sh`（**本次零改动**，mtime 仍为 2027-01-02 05:58:48；`bash -n` 通过，701 行）
- JDK：`/home/z/my-project/tools/jdk21`（本次零 Java 改动，javac 不适用）
- 未做任何 git 操作；未启动游戏；未重建 dist；冒烟用替身脚本 + /home/z/.sa410_smoke 沙箱（已删除），未触碰仓库 `results/master_v8/`。
- 混沌主线（pid 5275，/tmp/chaos_v97.log）运行中；本代理只读观察。

## STATUS

DONE — `real_client_gui_slot()` 四条边界静态核对全部符合 SA-2.4 契约；0-JVM 替身冒烟 **29/29 OK**（SKIP / PASS / FAIL rc=1 / rc=2 / 慢失败 / 轮次清理 六组用例）；`bash -n scripts/master_test_runner_v8.sh` 通过。主线实证：ROUND 01 钩子已真实触发并 PASS（`results/master_v8/real_gui_r1/real_client_gui.json`：verdict=PASS proof=1 screenshot=1 shotBytes=479410 crashReports=0 fatalMarkers=0 mixinAppliedFoF=1 elapsedSec=30），`results/failures.txt` 无 real-client-gui 行。

## AUDIT（边界核对表）

钩子位置：`scripts/master_test_runner_v8.sh` L220–L242（定义），L623（唯一调用点，轮末归档前）。子脚本：`scripts/real_client_gui_test.sh`（退出码契约 L17：0=PASS / 1=FAILED / 2=资产缺失）。

| # | 边界 | 要求 | 核对结果 | 证据 |
|---|---|---|---|---|
| 1 | 资产缺失 SKIP 语义 | classpath.txt 缺失 → 打印 SKIP(assets) 且 return 0，不记失败 | **PASS** | L223 `__cp="$ROOT/real_client/$REAL_GUI_VERSION/classpath.txt"`；L226–229 `[ ! -f "$__cp" ]` → `echo "REAL-CLIENT-GUI: SKIP(assets) (missing …)" \| tee -a results/master_v8.log; return 0`。SKIP 路径不 mkdir、不 rm、不写 failures.txt、不调用子脚本 |
| 2 | 工作目录每轮清理 | `results/master_v8/real_gui_r<N>/` 每轮先清，防陈旧 crash-reports | **PASS** | L224 `__work="results/master_v8/real_gui_r${ROUND:-X}"`；L230–231 `mkdir -p results/master_v8; rm -rf "$__work"`（在调用子脚本之前）。路径解析一致：主控 L47 `cd "$ROOT"`，子脚本 L21 `cd "$ROOT"` + L42 把 `--work` 绝对化 → 两侧指向同一目录。失败轮的 evidence 目录保留至本轮结束（下一轮用新 N，不再触碰） |
| 3 | rc≠0 传播 | rc≠0 → failures.txt + 继续本轮收尾，不中断轮次 | **PASS** | L233–234 `bash scripts/real_client_gui_test.sh … >> results/master_v8.log 2>&1 \|\| __rc=$?`；L235–237 rc≠0 → `FAIL REAL-CLIENT-GUI: rc=N (evidence: …)` + `echo "${RND:--} real-client-gui-failed rc=$__rc host=${HOST:--}" >> results/failures.txt`；L241 无条件 `return 0`。调用点 L623 裸调用，主控 `set -uo pipefail`（无 -e）→ 归档/L640 轮末门禁/verify_round 照常执行。全局：L692 `-s results/failures.txt` → 主控末尾 exit 1（失败不被吞） |
| 4 | Xvfb 失败不挂死 | 子脚本自带超时，钩子不得挂死主控 | **PASS（软上限）** | 子脚本 L81–85：Xvfb 帧缓冲等待 `seq 1 40 × sleep 0.5` = 20s 上限 → `kill $XVFB_PID; fail "Xvfb framebuffer unavailable"` → exit 1；L122–139 轮询上限 `TIMEOUT`（钩子传 600s，L221/L234）；L146 截图前 +8s；L164–168 kill → sleep 2 → kill -9 + 清 trap。钩子本身**无外层 `timeout` 包裹**，墙钟上限 ≈ 600+30s 全靠子脚本自律（当前实现已满足）。沙箱无 `xdpyinfo`、主线 env 无 `DISPLAY` → 子脚本 L73 条件恒假，必走 Xvfb 分支（确定性） |
| 5 | 早停轮跳过钩子 | fetch 失败 / no-done / BASE-VERSION 不符 / HARNESS-WIPEOUT / neg_trip 轮不跑真实 GUI | **PASS** | `continue` 点 L285 / L348 / L356 / L371 / L454 / L485 与 `neg_trip` exit 1（L156）均在 L623 之前 |
| 6 | 与轮末负面门禁的关系 | 真实 GUI 失败不走 neg_trip（不终止剩余轮次） | **PASS（设计如此）** | L640–646 门禁 grep 面为 `$RDIR/net $RDIR/client $RDIR/gui`，不含 `results/master_v8/real_gui_r*`；真实 GUI 的崩溃/截图断言由子脚本 L175–181 自负责，结果只经 failures.txt 进入末尾退出码 |
| 7 | rc=2 语义（补充核对） | 子脚本 rc=2 = 资产缺失 **或 JDK 缺失**（L52–53） | **边界说明，非缺陷** | 钩子只对 classpath.txt 做前置 SKIP；若前置通过后子脚本仍返回 2（classpath 竞态消失 / JDK 缺失），钩子记 `real-client-gui-failed rc=2`（保守、不掩盖），不会误记 SKIP。与头注释 L215「rc!=0 → 记 FAILED」一致 |
| 8 | 资源时序 | 真实客户端启动时服务端 JVM 已退出 | **PASS** | L587 `pkill -9 -f "server.jar"` 在 L623 之前；客户端命令行不含 `server.jar`，不会被误杀；`export DISPLAY` 发生在子进程内，不泄漏回主控 |

## SMOKE（0-JVM 三态冒烟）

方法：`sed -n '/^REAL_GUI_VERSION=/,/^}/p'` 抽取**真实钩子源文本**（23 行，非手抄）→ 沙箱 `source`；替身 `scripts/real_client_gui_test.sh` 记录 argv、在 `--work` 留痕、按 `STUB_RC`/`STUB_SLEEP` 退出；沙箱 cwd = 沙箱 ROOT（与主控 L47 同构），`results/*` 全部落在沙箱。产物目录 `/home/z/.sa410_smoke/`（已 `rm -rf`，/tmp 实验目录同已清理，复核无残留）。

```
bash -n hook.sh → OK；bash -n scripts/master_test_runner_v8.sh → OK（701 行）
== [A] SKIP(assets)：classpath.txt 缺失            A1–A7 全 OK（7/7）
   SKIP(assets) 行 + SLOT_RC=0 + AFTER-SLOT-CONTINUED；替身 0 次调用；无 failures.txt；
   预置的 real_gui_r3/…/crash-reports/stale.txt 原样保留（SKIP 路径不清理）
== [B] PASS：替身 rc=0（预置陈旧 crash-reports）   B1–B9 全 OK（9/9）
   替身 argv = --version 1.21.1 --work results/master_v8/real_gui_r3 --timeout 600（恰 1 次调用）
   陈旧 crash-reports 已清；PASS 行带 evidence 路径；子脚本输出进 master_v8.log、不漏到 stdout；无 failures.txt
== [C] FAIL rc=1                                   C1–C5 全 OK（5/5）
   "FAIL REAL-CLIENT-GUI: rc=1 (evidence: …)" + SLOT_RC=0 + 继续；
   failures.txt 恰 1 行：`03 real-client-gui-failed rc=1 host=1.21.1`；evidence 目录保留
== [D] rc=2                                        D1–D2 全 OK（2/2）→ 记 FAILED rc=2（见 AUDIT #7），return 0 继续
== [E] 慢失败（sleep 3 模拟 Xvfb 有界等待）        E1–E2 全 OK（2/2）→ 钩子耗时 3s ≈ 子脚本耗时，无额外挂死，记 FAILED rc=1 继续
== [F] 轮次隔离 r3→r4→r3                           F1–F4 全 OK（4/4）
   r4 轮不触碰 r3 证据；目录仅 real_gui_r3 real_gui_r4；重跑 r3 先清再建；master_v8.log 累计 3 次 PASS
== 结果：PASS=29 FAIL=0
```

另：运行中 bash 脚本编辑偏移实验（/tmp，已清理）——`sed -i`/mv 重命名落盘（新 inode）时运行中的 bash 继续读旧 inode，尾部命令正常；**同 inode 原地覆写**（truncate+rewrite）时运行中的 bash 从旧偏移读新内容，实测出现 `line 2: XXXX…: command not found` 的错位执行。本代理因此**未对运行中的 master_test_runner_v8.sh 做任何写入**。

## REQUESTS

- 主代理：混沌主线退出前，请勿对 `scripts/master_test_runner_v8.sh` 做**原地覆写**（L663–L701 的汇总与退出码逻辑在 for 循环之后才被解释器读取，偏移错位会污染末尾 exit 码）；若必须改，走重命名落盘（新 inode）或等主线结束。
- 可选（非阻塞，待主线结束后再动）：① L135 启动期只清 `results/master_v8.log`，不清 `results/master_v8/`——上次运行轮数更多时旧 `real_gui_rN` 会以孤儿证据残留（无断言读取，仅观感）；② 若希望钩子与子脚本 rc=2 契约严格对齐（rc=2 → SKIP(assets)），需在 L235 前加 3 行分支，但同时会把「JDK 缺失」也归为 SKIP——建议维持当前保守语义；③ 钩子内 `results/master_v8/...` 可改 `$ROOT` 绝对路径（当前依赖 L47 的 cd，已正确）。
- 给 SA-2.4/SA-2.15 的信息：主线 ROUND 01 真实 GUI 已 PASS（30s 到 PROOF，截图 479 KB），后续每轮钩子预计 +40~60s；Xvfb 分支在沙箱内确定性生效（无 DISPLAY/xdpyinfo）。
