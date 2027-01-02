# Round 8 · SA-8.8 — master_test_runner_v8 [7/8] RCON-SUMMARY 主控消费（SA-7.14 REQUEST #1 落地）

- 日期：2027-01-02 · 子代理：SA-8.8（Round 8）　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21（本任务纯 bash，未起 JVM）
- 拥有文件（仅改这些）：`scripts/master_test_runner_v8.sh`（**仅 [7/8] RCON 段**）+ 本进度文件
- 约束遵守：**未运行主脚本、未 git 操作、未启动游戏**；落盘走「临时文件 + `mv` 原子 rename」（`scripts/.master_test_runner_v8.sh.r8_8.tmp` → 原路径，inode 147979 → 148555，mode 775 保持；运行中的旧实例持旧 inode 不受影响，改动下次启动生效）。

## STATUS

**DONE** — [7/8] 段现把 `rcon.log` 头 8 行 + 末行（`RCON-SUMMARY sent=N received=M`）tee 进 `results/master_v8.log`，并解析该汇总行：`received<sent` 时追加 `"$RND rcon-session-incomplete sent=N received=M host=$HOST"` 到 `results/failures.txt`；rc≠0 的既有 `rcon-session-failed` 记账**逐字保持**。`bash -n` OK；抽出块以桩 rcon_client 做了 9 例行为测试（下文）全部符合预期；`gate_literals.sh --check` OK（49 literals，anchors=11）。

### 接线语义（R8-8）

| 信号 | 来源 | [7/8] 处理 |
|---|---|---|
| `RCON-SUMMARY sent=N received=M` | rcon_client.py:171（`finally` 块恒打印：rc=0 全响应 / rc=1 会话不完整 / rc=2 认证失败 `sent=0 received=0`；仅进程被杀或 python 自身崩溃时缺席） | `grep '^RCON-SUMMARY ' \| tail -1` 取**最后一处**（与 `verify_round._rcon_session` 同口径）→ bash `[[ =~ ]]` 解析 N/M |
| `received<sent` | 汇总行 | `FAIL RCON: session incomplete (received<sent: sent=N received=M; …)` → master_v8.log；`$RND rcon-session-incomplete sent=N received=M host=$HOST` → failures.txt（新增） |
| rc≠0 | rcon_client 退出码 | `FAIL RCON: session failed (rc=R <summary>; see rcon.log)` → master_v8.log（**新增 rc 与汇总串**，旧文案仅 "see rcon.log"）；`$RND rcon-session-failed host=$HOST` → failures.txt（**逐字不变**） |
| rcon.log 转储 | `$RDIR/rcon.log` | `head -8` + （>9 行时省略行 `... (K more lines; full: <path>`）+ 末行，5 空格缩进 `tee -a master_v8.log`（旧实现 `head -8` 只打终端、看不到末行） |

要点：
- 两条 failures 行**可同时出现**（`received<sent` ⇒ `received<len(CMDS)` ⇒ rc=1），各记一个失败事实（进程退出码 vs 会话计数器）；`sent=0 received=0` 的连接/认证失败只有 `rcon-session-failed`（`received==sent` 不计 incomplete，与 verify_round 把 `sent==0` 也视作 incomplete 略有口径差——主控侧 rc≠0 行已覆盖该情形）。
- chaos_monitor 兼容：新行匹配 `RE_FAILURES_LINE`（RND 为 `%02d`），`classify_round_failure` → OTHER（与 `rcon-session-failed` 同族，家族计数口径不变）；转储行 5 空格缩进，对 `RE_STAGE/RE_SLOT/RE_TALLY/RE_ROUND*` 等行首锚定正则零命中（已用 chaos_monitor 模块实跑核对）。
- 行数用 `grep -c ''`（含末行无换行形态；`wc -l` 会少计 1）；≤8 行时末行已含于 head，`tail -n +9 | tail -n 1` 为空不重复。

## CHANGES（`scripts/master_test_runner_v8.sh`，848 → 876 行；diff 仅 678–710 行区间，[7/8] 段外零改动）

1. `if ! python3 scripts/rcon_client.py …` → `RCON_RC=0; python3 … || RCON_RC=$?`（同一命令行、同一 `> "$RDIR/rcon.log" 2>&1` 重定向，退出码改为变量捕获）。
2. 新增汇总行解析：`RCON_SUMMARY_LINE` / `RCON_SENT` / `RCON_RECV`（`set -u` 下预置空串）。
3. rc≠0 分支：FAIL 行追加 `rc=` 与汇总串（缺席时 `RCON-SUMMARY absent`）；failures 行不变。
4. 新增 `received<sent` 分支：FAIL 行 + `rcon-session-incomplete` failures 行（带 `sent=/received=`，与 `base-version-mismatch detected=…` / dual_end `rcon-session-failed rc=… sent=… received=…` 的 kv 附加风格一致）。
5. `head -8 "$RDIR/rcon.log"` → `{ head -8; [>9 行省略行]; tail -n +9 | tail -n 1; } | sed 's/^/     /' | tee -a results/master_v8.log`。
6. 段内注释补 R8-8 说明（汇总行来源/rc 语义/两行并存口径/缩进与行数计数理由）。

未改：`CMDS` 数组、`sleep 3`、`[8/8]` 起全部后续段、neg_trip / failures.txt 其它写点、退出码面。

## COMPILE / TEST

```
$ bash -n scripts/master_test_runner_v8.sh && echo OK            # 临时文件与 rename 后各一次
OK
$ diff <orig> <new> | rg '^[0-9]'                                  # 改动区间
678,679c678,693
682c696,710
$ bash scripts/gate_literals.sh --check                            # 只读契约检查
gate_literals CHECK: OK (49 literals, GUI_PROOF_MARKERS=4, NEGATIVE_MARKERS=2, REAL_CLIENT_GUI_VERDICTS=2, anchors=11)

# 行为测试（不跑主脚本）：sed -n '678,710p' 原样抽出消费块 → 测试壳（同 set -uo pipefail，RND=7 HOST=1.20.4）
#   + 桩 scripts/rcon_client.py（按 STUB_RC/STUB_SENT/STUB_RECV/STUB_SHAPE 合成 rcon.log 并退出）
#   目录 /tmp/r8_8_rcon_test/<case>/{results,round_7}，断言 master_v8.log / failures.txt：
A rc=1 sent=9 received=6 (28 行)   → failures: rcon-session-failed + rcon-session-incomplete sent=9 received=6；master_v8.log: 2 条 FAIL + head-8 + "... (19 more lines)" + 末行汇总
B rc=2 sent=0 received=0 (认证失败) → failures: 仅 rcon-session-failed；转储 4 行含末行（≤8 行不重复）
C rc=0 sent=9 received=9            → 无 failures；转储 head-8 + 省略行 + 末行
D python 崩溃无汇总 (rc=1)          → failures: 仅 rcon-session-failed；FAIL 行带 "RCON-SUMMARY absent"
G 恰 9 行 (rc=1 sent=9 received=8)  → head-8 + 末行，无省略行、无重复；incomplete 行正确
H 恰 9 行且末行无换行               → grep -c '' = 9，同 G（wc -l 会得 8 而漏打末行）
I 空日志                            → 仅 rcon-session-failed（absent），转储无内容
$ python3 -c 'import chaos_monitor as cm' 抽核                     # RE_FAILURES_LINE 匹配新行；家族 OTHER；缩进转储行对 8 条行首锚定正则零命中
```

说明：本仓库 `results/` 下尚无任何归档 `rcon.log` 含 `RCON-SUMMARY` 行（round_9 为旧 6 命令形态），该消费路径将在**下次主控启动**的首个轮次自然接入真实数据。

## REQUESTS

1. **（口径确认，非阻塞）** `received<sent` 轮次 failures.txt 会出现两行（`rcon-session-failed` + `rcon-session-incomplete`），按「一失败事实一行」记账且保持旧标签跨轮可比；若主控希望**单轮单行**，只需把 rc≠0 分支改为 `if [ "$RCON_RC" -ne 0 ] && [ -z "$RCON_SENT" -o "$RCON_RECV" -ge "$RCON_SENT" ]`（incomplete 时不再写旧标签），一行改动。
2. **gate_literals.sh 并发编辑瞬态**：10:59:43–11:00:02 期间 `--check` 曾因 `LIT_RCON_DISPATCH_PREFIX='…'"'"''` 解析失败（另一代理 SA-7.14 REQUEST #2 落地中途态），11:00:02 后 CHECK OK（49 literals）；仅记录，无需动作。
3. `verify_round` 把 `sent==0`（连接/认证失败）也标 `RCON-SESSION incomplete`，主控侧该情形仅记 `rcon-session-failed`（rc=2）；如需两侧完全同口径，可在 [7/8] 把条件改为 `received<sent || sent==0`，建议由主控决定是否统一。
