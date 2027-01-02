# Round 3 Agent 1 — R3-1 验收断言 F12-GL-MATRIX + master/judge 接入共享字面量契约

- Task ID: R3-1
- STATUS: DONE
- 输入 REQUESTS 来源: progress/round_2_agent_11.md（R2-11 #1 master/judge 接契约）、progress/round_2_agent_14.md（R2-14 #1 F12-GL-MATRIX 断言）

## 改动清单（全部 bash -n / py_compile / 干跑通过，未启动任何游戏，未用 git/build.sh）

### 1. scripts/gate_literals.sh + gate_literals.py（26 → 35 字面量，py/sh 同步）
新增 9 个字面量（均注 src 锚点，行格式严格 `LIT_X='v'`，--check 通过）：
| 字面量 | 值 | src 锚点 | 消费方 |
|---|---|---|---|
| LIT_F12_GL_MATRIX | `[F12-GL-MATRIX]` | OpenGLRendererBridge.java:112/261 | acceptance_v8.sh F12 段 |
| LIT_ROUND_SUMMARY | `NEXUS-ROUND-SUMMARY` | NexusKernel.java:524 | master_v8 [5/8] |
| LIT_NET_STATUS_JSON | `STATUS_JSON=` | HeadlessClient.java:229 | master_v8 [6/8]（含内嵌 python startswith） |
| LIT_NET_EVIDENCE | `NET_EVIDENCE` | HeadlessClient.java:230 | master_v8 展示面 |
| LIT_NET_LOGIN_EVIDENCE | `LOGIN_EVIDENCE=` | HeadlessClient.java:239 | master_v8 [6/8] |
| LIT_NET_NEXUS_HANDSHAKE | `NEXUS_HANDSHAKE=` | HeadlessClient.java:244 | master_v8 [6/8] |
| LIT_CLIENT_VERDICT_PREFIX | `CLIENT-HARNESS verdict=` | ClientHarness.java:109 | dual_end_judge |
| LIT_CLIENT_ENV_LINE | `CLIENT-HARNESS env=client` | ClientHarness.java:74 | dual_end_judge |
| LIT_SIDE_DETECTION_CLIENT | `SIDE-DETECTION-CONFIRMED: env=client` | SideDetector.java:249 | dual_end_judge |

### 2. scripts/acceptance_v8.sh（R2-14 REQUEST 落地）
- 新增 `JDK_GL`（缺省 /home/z/my-project/tools/jdk21，env 可覆盖）/`JAVABIN_GL`/`F12_GL_MATRIX_OUT=logs/f12_gl_matrix.out`；服务端主链路仍用 `$JAVABIN`。
- F12 段（`check "$LIT_F12_OPENGL_BRIDGE"` 后）加两步：先真实运行
  `"$JAVABIN_GL" -cp "dist/nexus-loader.jar:dist/lib/*" nexus.render.opengl.OpenGLRendererBridge`（输出捕获到 logs/f12_gl_matrix.out），
  再 `check "$LIT_F12_GL_MATRIX" "F12: GL matrix + list-family self-test evidence"`。
- java 不存在（`[ -x ]` 失败）或类缺失（ClassNotFound 栈）→ 输出无证据行 → check 判 FAILED（不 SKIP）。
- `check()` 新增可选第 3 参 = 附加 grep 目标（`${3:+"$3"}`）；不传时目标集与旧版完全一致（acceptance_run.out + nexus-loader.log）。
- 清理行（rm -f）与归档（cp results/acceptance_v8/）纳入 f12_gl_matrix.out。

### 3. scripts/master_test_runner_v8.sh（R2-11 REQUEST 落地）
- 头部 `source "$ROOT/scripts/gate_literals.sh"`。
- 特征 grep 全量改契约（语义不变）：`Done (`→`$LIT_SERVER_DONE`；BASE-VERSION 提取改契约前缀 + 参数展开字面剥离（同构 acceptance_v8.sh，旧 `grep -o 'BASE-VERSION: [^ ]*'` 正则形态）+ `$LIT_BASE_VERSION_EVIDENCE`；GUI 负面 2×`grep -q`→`NEGATIVE_MARKERS` 循环；GUI 4 标记内联→`GUI_PROOF_MARKERS` 数组；`NEXUS-ROUND-SUMMARY`→`$LIT_ROUND_SUMMARY`；`STATUS_JSON=`/`NEXUS_HANDSHAKE=`/`LOGIN_EVIDENCE=` 断言、`LOGIN_EVIDENCE` 展示、BRE 交替展示行→`-e` 多模式 `-F`、内嵌 python `startswith('STATUS_JSON=')`→`'$LIT_NET_STATUS_JSON'`；3 处 `grep -qE/-qRE "VerifyError|APPLICATION_ERROR"`→`NEGATIVE_MARKERS` 逐字面量 `grep -qF/-qRF`；neg_trip 与轮末摘要行改 `$LIT_NEGATIVE_GATE_FATAL`/`$LIT_NEGATIVE_GATE_TRIPPED_PREFIX`/`$LIT_NEGATIVE_GATE_OK` 拼接（输出与旧内联逐字一致）。

### 4. scripts/dual_end_judge.py（R2-11 REQUEST 落地）
- `import gate_literals as gates`；`NEG_PATTERNS=gates.NEGATIVE_MARKERS`、`GUI_PROOF_MARKERS=gates.GUI_PROOF_MARKERS`（值/顺序与旧内联完全一致，删最后一份拷贝）。
- `BASE_LINE`/`BASE_EVIDENCE`/`CLIENT_VERDICT_LINE` 改 `re.escape(契约字面量)+捕获组` 拼接（同构 aggregate_v8.py）；`env_client` 两内联串→`gates.CLIENT_ENV_LINE`/`gates.SIDE_DETECTION_CLIENT`；负面摘要行→`gates.NEGATIVE_GATE_*`（逐字一致）。

## 验证（全部干跑，零真实游戏）
1. `bash -n` ×3（gate_literals.sh / acceptance_v8.sh / master_test_runner_v8.sh）+ `py_compile` ×2 + `gate_literals.py --check`：OK（35 literals, GUI=4, NEG=2）。
2. F12 自检 main 真跑（tools/jdk21，repo 根相对 classpath）：exit=0，`[F12-GL-MATRIX]` 命中 2 行（survived= 行 + acceptanceLine()），不落盘 nexus-loader.log（init 未调用，零仓库污染）。
3. `check()` 4 场景：自检产物 PASS / java 缺失产物 FAIL（不 SKIP）/ 2 参旧式调用 FAIL（行为同旧版）/ 主日志命中 PASS。
4. master 逐片段夹具单测 14 项全过：BASE-VERSION 新旧提取法等价（1.21.1）+ 缺行=空、Done 命中、GUI 4/4 标记、负面命中指名 VerifyError、net 三证据、`-e` 展示行、HOST_PROTO 内嵌 python=767、ROUND_SUMMARY、NEGATIVE-GATE 三行输出逐字比对一致。
5. dual_end_judge.py 合成夹具 4 场景回归：HOST_OK(rc0)/HOST_NEGATIVE_GATE(rc10, TRIPPED)/HOST_BASE_VERSION_MISMATCH(rc1)/HOST_GUI_INJECTION_MISSING(rc1) 判定+退出码+负面摘要全对；`--help` 正常（argparse 无回归）。

## REQUESTS
1. **master_test_runner_v8.sh 无参数面**：不支持 `--help`（无解析，任何参数直接进入真实执行），禁真实游戏纪律下无法全量干跑；本任务以 `bash -n` + source 契约 + 全部转换片段夹具单测代替，主代理下轮可在真实验收周期里复核首轮输出。
2. **保留的最后一处 ERE**：`grep -E "^qfapi"`（QSL jar 文件名筛选）属文件选择非特征日志断言，不在契约范围；若要消除需先给文件名族定锚契约。
3. **acceptance JDK 路径**：acceptance_v8.sh 主链路缺省 JDK17 路径（/home/z/my-project/jdk17/...）在本沙箱不存在（历史值保留，env JDK 可覆盖）；F12 自检按任务指定走 tools/jdk21（JDK_GL 可覆盖）。建议主代理统一确认验收宿主 JDK 路径策略。
4. **F12-GL-MATRIX 断言语义**：按 R2-14 原文为"证据行存在性"断言（`[F12-GL-MATRIX] survived=...` 行无论 survived 真假都会打印，java/类缺失才 FAILED）。main 自身的 PASS/FAIL 由 `[F12-ACCEPTANCE] ... => PASS` 行与 exit code 体现——若需"自检必须 PASS"，下轮可加 exit-code 断言（现未加，保持 REQUEST 原语义）。
5. **契约维护纪律重申**（R2-11 #3 延续）：新增断言一律 `grep -qF "$LIT_*"` / `re.escape` 拼接；改 gate_literals.sh 值前核对 src 锚点并跑 `python3 scripts/gate_literals.py --check`。
