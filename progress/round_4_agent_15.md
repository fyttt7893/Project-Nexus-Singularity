# SA-4.15 Round 4 — code_review --selftest 纳入构建门禁（scripts/build.sh）

- 代理：SA-4.15（Round 4）
- 拥有文件（仅改这一份）：`scripts/build.sh`（513 → 524 行，纯插入 +11 行，零删改）
- JDK：`/home/z/my-project/tools/jdk21`（本次零 Java 改动，javac 不适用）
- 未做任何 git 操作；未运行 build.sh（混沌主线持 dist 锁，按要求只做静态修改 + `bash -n`）；未启动游戏。
- 附带只读验证：直接调用 `bash scripts/code_review.sh --selftest`（不经 build.sh、不触碰 dist/、样本根在 /tmp 且退出即清理）。

## STATUS

DONE — `--selftest` 已插入 build.sh 既有 `code_review.sh` 门禁调用之前（锁段之后、门禁之前），输出透传，失败即 `exit 6`（与现有门禁失败同码）。`bash -n scripts/build.sh` 通过。当前树上自检直跑 **SELFCHECK PASS 22/22，rc=0，耗时 2s** → 新门禁不会误伤现有构建；豁免表一旦漂移（误放行 / 误伤）即在此处以 exit 6 终止。

## CHANGES

### `scripts/build.sh`（插入点：原 L82 `echo "== [0/8] 代码审查门禁 …"` 之前）

| 行号（改后） | 内容 |
|---|---|
| L29–73 | dist 混沌互斥锁段——**未改动**（仍位于自检之前；fd 9 排他锁持有至脚本退出，含新增 exit 6 路径） |
| L77 | `mkdir -p "$LIB" "$DIST/lib" "$BUILD/classes"`——未改动 |
| **L82–86** | 新增 5 行注释：SA-4.15 归因、自检与默认门禁共用门 4 同一双引擎实现、/tmp 隔离样本根不触碰源码与 dist/、漂移即 exit 6 |
| **L87** | 新增 `echo "== [0/8] 审查自检前置 (code_review.sh --selftest：豁免表无过匹配)"` |
| **L88–91** | 新增 `if ! bash "$ROOT/scripts/code_review.sh" --selftest; then echo "FATAL: code review selftest failed (exit 6)" >&2; exit 6; fi` |
| L92 | 空行 |
| L93–97 | 既有门禁调用（原 L82–86）——内容未改动，整体下移 11 行 |
| L98–524 | 其余全部下移 11 行，内容未改动 |

设计说明：
1. **插入位置选择**：放在锁段之后而非锁段之前——(a) 遵守「只改插入点、不动锁段」约束；(b) 保持与被保护的门禁调用同侧，构建日志顺序为「锁已持有 → 审查自检 → 审查门禁 → 下载/编译」；(c) 自检本身不触碰 dist/，锁语义不受影响。
2. **调用形式**：与既有门禁调用同形（`bash "$ROOT/scripts/code_review.sh"`，code_review.sh 的 `ROOT` 自 `$0` 推导，cwd 无关）；`--selftest` 作为独立参数传入，命中 code_review.sh L1539 的模式分派（`$1 == --selftest` → 跑自检后 exit 0/1，不走默认门禁路径）。
3. **退出码**：自检 rc≠0 → 打印 `FATAL: code review selftest failed (exit 6)` 到 stderr → `exit 6`，与下一行门禁失败的 exit 6 同码（`set -euo pipefail` 下 `if !` 形式安全，不会提前触发 errexit）。
4. **输出透传**：不捕获、不重定向——`SELFCHECK PASS — n/n` 或 `[BAD]` 明细直接进入构建日志。
5. **依赖面**：仅 python3 + tools/ast_analyzer.py（与默认门禁同一依赖集，`--asm-injection-gate` 模式不写 ast_report.json），无 JDK 需求；实测 2s，构建时长影响可忽略。
6. 已核对 scripts/ tools/ 下无任何消费者解析 build.sh 的 `[0/8]` 阶段标签（master_test_runner_v4/v8 的 `[0/8]` 是各自的资产预取标签，与此无关）。

## COMPILE

```
cd /home/z/my-project/nexus-main && bash -n scripts/build.sh
→ bash -n: OK (syntax)        # 524 行
```

只读运行验证（非 build.sh）：
```
bash scripts/code_review.sh --selftest ; echo rc=$?
→ SELFCHECK PASS — 22/22 项期望符合（…）   rc=0   耗时 2s   [BAD] 计数 0
→ /tmp/review_selftest_<ts>_<pid> 样本根已由 trap EXIT 清理
```
未执行：`bash scripts/build.sh`（任何形式，含 `NEXUS_DIST_LOCK_WAIT=0`）——按任务约束禁止，待混沌主线释放锁后由主代理统一重跑。

## REQUESTS

- 主代理：混沌主线结束后统一跑 `bash scripts/build.sh`，预期日志开头依次出现「dist-lock: 排他锁已持有」→「== [0/8] 审查自检前置」→「SELFCHECK PASS — 22/22」→「== [0/8] 代码审查门禁」。
- 可选（非本代理文件，不越权）：`scripts/master_test_runner_v8.sh` 若有独立于 build.sh 的审查调用点，可同样前置 `--selftest`；本次未动。
