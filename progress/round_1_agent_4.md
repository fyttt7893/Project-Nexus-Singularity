# Round 1 Agent SA-1.4 (Task R1-4): 严格测试断言强化

STATUS: DONE

## 目标（V9.6 红线 3：负面断言零容忍）
"没崩溃=通过"盲区根除：VerifyError/APPLICATION_ERROR 一出现立即 FAILED + exit 1；GUI 运行必须含 [NEXUS-GUI-PROOF] 与 "Mixin applied to"；crash-reports 非空即 FAILED；摘要输出 NEGATIVE-GATE 行；保留 BASE-VERSION 精确匹配与 Env=CLIENT。

## 改动清单（全部完成，bash -n / py_compile / 离线 smoke 全过）
1. **scripts/master_test_runner_v8.sh**（核心植入）
   - 新增 `neg_trip()`：负面门禁触发 → 打印 `FATAL [NEGATIVE-GATE]` + `NEGATIVE-GATE: TRIPPED (<原因>)` + 记 failures.txt + 杀 server/gateway 进程 + **脚本级 exit 1**（旧实现仅计数/continue）。
   - GUI 槽位（$RDIR/gui/gui.out）：负面门禁先行（VerifyError / APPLICATION_ERROR / crash-reports 非空 → 立即 exit 1）；正向断言 4 标记（Env=CLIENT、F3 GUI 注入成功标记、**[NEXUS-GUI-PROOF]**、**"Mixin applied to"**，grep -qF 逐个断言，缺失记 failures：gui-marker-missing）；新增 GUI_RC 断言（124 超时 / 非零退出码均记 FAILED）。
   - 客户端槽位：harness-sideclient.out / harness-qsl-real.out 产出后立即负面门禁；client crash-reports 非空 → exit 1。
   - 服务端实例：server/crash-reports 非空 → exit 1（服务端停止后检查）。
   - 轮末 V9.5 复扫（net/client/gui）从"仅记 failures"升级为 neg_trip 立即 exit 1。
   - 摘要新增 `NEGATIVE-GATE: OK`（正常跑完）/ TRIPPED 路径在 neg_trip 内提前输出。
   - 保留：BASE-VERSION 精确匹配（$BV != $HOST 即 FAILED）、Env=CLIENT。
2. **scripts/dual_end_judge.py**（同构强化）
   - 新增 `negative_gate_scan()`：GUI 槽位 + client/NN/harness.out + server/client/gui/client-NN crash-reports 零容忍扫描；命中 → HOST_NEGATIVE_GATE + 退出码 10。
   - 新增 `gui_proof_scan()`：独立断言 stage/gui/gui.out 的 4 标记（不信任 --gui-ok 单通道）；缺失 → HOST_GUI_INJECTION_MISSING（--gui-ok=0 路径保留）。
   - client_results：槽位输出含 VerifyError/APPLICATION_ERROR → 该 mod crashed=True（CLIENT_FAIL 联合判定）→ HOST_CLIENT_FAILURES 保留并强化。
   - 退出码：0=HOST_OK；10=负面门禁；1=其他非 HOST_OK（旧实现恒 return 0——judge 层从不反馈失败，已修正）；64=plan 缺失。
   - JSON 新增 negativeGate{tripped,reasons,slotHits} / guiProof{...}；summary.json 新增 negativeGateHosts / guiProofMissingHosts；控制台输出 NEGATIVE-GATE 行。
   - 离线 smoke（合成 stage，未跑真实游戏）：OK→exit 0；GUI 标记缺失→HOST_GUI_INJECTION_MISSING exit 1；harness VerifyError→HOST_NEGATIVE_GATE exit 10；crash-reports 非空→exit 10；gui APPLICATION_ERROR→exit 10；--gui-ok=0 / BASE-VERSION 不匹配路径保留验证通过。
3. **scripts/acceptance_v8.sh**：[4b] 负面门禁（VerifyError/APPLICATION_ERROR + server/crash-reports 非空 → FAIL 计数）+ 摘要 NEGATIVE-GATE 行；离线逻辑 smoke 通过。
4. **宽松分支收紧（任务 5 清单）**
   - master_v8 网络证据：四类（STATUS_JSON=/NEXUS_HANDSHAKE=/经网关 STATUS_JSON=/LOGIN_EVIDENCE=）原先只打印（`|| true` + `|| echo absent`），现硬断言记 failures。
   - master_v8 RCON：会话失败原先仅 echo，现记 failures。
   - master_v8 GUI 超时（RC=124）：原先仅提示，现记 FAILED。
   - dual_end_judge：恒 return 0 → 非零退出（见上）。
   - master_test_runner_v4.sh / master_test_runner.sh(v3)（遗留）：`verify_round | tee` 吞退出码 + 脚本恒 exit 0 → 捕获 PIPESTATUS 记 failures + 终态失败即 exit 1（对齐 v8 红线 5）。
   - scripts/aggregate_v8.py：新增 negativeGate / negativeGateEvents 维度（读 master_v8.log 的 NEGATIVE-GATE 行）。
   - 已审未改：verify_round.py（V9.5 已收紧：RCON 证据门、Loaded-successfully 回退限制、drop-in 沙箱通过态）；test_installer.sh（本就全断言 + exit 1）；run_round*.sh（单轮回放调试工具，非门禁）。

## 设计决策（重要）
- 槽位级负面门禁 grep 面 = GUI/客户端/net 槽位输出 + crash-reports；**不含**服务端 nexus-loader.log/run.out —— 其中 per-mod FAILED_DIAGNOSED 诊断串（含 VerifyError 字样，历史 round_1 有 6 处）属 verify_round/joint_verdict 计数面，混入会把"已知失败模组"升级为"整轮中止"，与计数判定重复（两脚本均注释说明）。历史上 client/net 槽位 16 轮 0 命中，门禁无假阳性。
- [NEXUS-GUI-PROOF] 必须用 grep -qF（方括号是正则元字符，ERE 会变字符类误匹配）。

## REQUESTS
1. **SA-1.1**：请确保 Mixin 应用路径输出字面 `[NEXUS] Mixin applied to <目标>`——master_v8 GUI 槽位与 dual_end_judge 均断言固定子串 "Mixin applied to"（大小写敏感）。
2. **SA-1.2**：TitleScreenHook 请输出字面 `[NEXUS-GUI-PROOF]`，且 --verify-gui 运行需打印 `Env=CLIENT`；dual_end judge 现已独立断言 stage/gui/gui.out 的 4 标记（runner --gui-ok=1 不再充分）；judge 非零退出（1/10）已被 dual_end_test_runner.sh 的 if 分支正确计数（兼容，仅提示文案不同）。
3. **主代理**：在 SA-1.1/SA-1.2 特征日志落地前，GUI 槽位会按设计记 FAIL（预期红灯，非回归）；dual_end 重跑预计现 BOTH_FAIL 家族的 VerifyError 客户端槽会触发 HOST_NEGATIVE_GATE（exit 10）——这正是零容忍语义。
