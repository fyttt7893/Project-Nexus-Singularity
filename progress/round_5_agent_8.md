# Round 5 Agent 8 (SA-5.8) — R5-8: RCON CMDS 引号修复 + V4SelfTest 端口竞争

STATUS: DONE

任务：① 修复 runner 脚本 CMDS 未引号（"nexus diag" 拆两条）；② V4SelfTest V4-02 默认 25999 bind 竞争改空闲端口探测；③ 复核 REQUEST ③（nexus-verify ClassNotFound 环境项）；④ 编译验证。

## 改动清单（全部静态+编译验证通过）

1. **scripts/master_test_runner_v8.sh（[7/8] 段，原 357/360 行）**：`CMDS="list nexus-verify nexus diag ..."` + 未引号 `$CMDS` 改为 **bash 数组** `CMDS=(list nexus-verify "nexus diag" chunky luckperms serverredirect)` + `"${CMDS[@]}"`——"nexus diag" 单条下发（rcon_client.py 按 argv 逐条发送，数组元素即单条命令）。静态验证：`bash -n` OK；echo/python argv 干跑实证 6 元素、`argv[2]=[nexus diag]` 单条形态。下游核验：verify_round.py 仅按槽位 cmd（"chunky"/"luckperms"/"serverredirect"/"spark"，全单词条，已遍历 data/round_v{3,4}_*.json 实证）匹配 `>>> cmd` 分段，不依赖 7→6 段变化；acceptance_v8.sh 无 rcon 面。
2. **scripts/dual_end_test_runner.sh**：无 CMDS/`nexus diag`/rcon_client 同款模式（grep 实证），无需改动。
3. **src/nexus/selftest/V4SelfTest.java（V4-02 testChannels，仅动该自检点）**：startListener 前新增空闲端口探测——`ServerSocket` bind 127.0.0.1:0 取端口后关闭，临时覆盖 `-Dnexus.channel.port`（探测值），finally 恢复原值（保存/恢复与 V4-08 nexus.side 同构）；PASS 行增加 "on probed port N" 证据。
   - 编译：JDK21 javac（lib/* classpath + sourcepath）通过。
   - 纯 JVM 运行验证（临时 home，未触碰 25999/25565）：`SELFTEST V4-02 channels: PASS (real TCP loopback on probed port 38989/38007, peer=nexus-server/nexus-kernel, ...)`，全量 V4SelfTest `failures=[]`。两次运行分别落在 38989/38007，不再占用 25999 段。

## REQUEST ③ 复核结论（nexus-verify ClassNotFound，非代码修复，仅记录）

**非 dist jar 类路径问题，且 R4-13 的"verifier 未上加载链"结论不准确**：
- dist/nexus-verifier.jar **确实含** `nexus/verifier/NexusVerifierMod.class`（3136B）；nexus-loader.jar 不含属设计（verifier 是独立 fabric mod，经 bay 加载）。
- master_test_runner_v8.sh:183 已将其拷入 mods/，round_16 nexus-loader.log 实证其 **LOADED + FUNCTIONAL_VERIFIED**（15:43:57，跨版本 getMaterial() 翻译验证通过）。
- 真实根因：CNFE 报错中的 bay 名 `nexus-probe-WorldEdit`（WorldEdit 探测舱）暴露 **NexusKernel.runProbes:311-313 的 verifierLoader 覆写**——`bk.hostBridge().setVerifierLoader(loader)` 对每个 needsHostCapture（isVerifier||fabric||forge||bukkit-like）构件都会执行，最后一个 bukkit 构件（WorldEdit，15:44:09 探测、FAILED_DIAGNOSED，但 setVerifierLoader 在 loadPlugin 之前）覆盖了 verifier 自己的 bay；RCON nexus-verify 经错误 bay 解析 → CNFE。
- 命令注册→分发→宿主输出链路本身正常（错误文本本身即经 RCON 完整回传）。

## REQUESTS

1. **NexusKernel 属主**：`runProbes` 中 `setVerifierLoader(loader)` 改为仅 `isVerifier` 构件设置（或已设不覆盖），否则任何后加载的 bukkit/fabric/forge 构件都会劫持 nexus-verify 的翻译验收载体（round_16 实证：verifier FUNCTIONAL_VERIFIED 但 RCON 报 CNFE）。
2. **master_test_runner_v4.sh 属主**：v4:224-225 存在同款未引号 `CMDS="... nexus diag ..."` + `$CMDS` 展开拆条问题，建议照 v8 数组形态修复（不在本任务名下文件，未动）。
3. **master_test_runner.sh 属主**：139-146 行以空格拼接 JSON 槽位 cmd 成 CMDS 字符串——当前槽位 cmd 全为单词条（chunky/luckperms/serverredirect/spark）无实害，但未来多词 cmd 会拆条，建议同改数组形态（未动）。
