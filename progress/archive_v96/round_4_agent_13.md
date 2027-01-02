# Round 4 Agent 13 (SA-4.13) — R4-13: NEXUS-CHANNELS / 网络验证面一致性检查

STATUS: DONE

任务：通道拓扑梳理、HeadlessClient --nexus 握手帧双向一致性核验、RCON nexus-verify/nexus diag 注册面核验、纯 JVM socket 自测（测试专用端口，绝不绑定 25999/25565）。

## 通道拓扑表（组件/端口/协议形态）

| 组件 | 绑定 | 端口配置面 | 协议形态 |
|---|---|---|---|
| NexusChannels listener | 127.0.0.1:25999（冲突时 +1 重试×20） | -Dnexus.channel.port | Nexus 帧：varint(len)+payload；NexusHandshake(int32 magic 0x4E584853, byte ver=1, utf loaderId, utf modId, utf mcVersion, varint n×{utf id, byte side, utf proto}, utf fp) |
| HeadlessClient --nexus | 连 127.0.0.1:25999（CLI arg2） | CLI | 同上（两端共用 HandshakeCodec）；时序：listener 先发 HS → client 回 HS → listener 发 FULL → client 回 ACK |
| HeadlessClient --status/--login | 连服务端/网关 | CLI（默认 25565/25564） | MC 协议：varint(len)+packet；Handshake(0x00)/Status/Ping(0x01) |
| ProtocolGateway | 127.0.0.1:25564 → target 25565 | -Dnexus.gateway.port | MC 帧字节级翻译（协议号重写/压缩接管/Login Success UUID 转换） |
| ProtocolSpoofingHandler | standalone --spoof-run | CLI | MC 帧 + Status JSON 版本伪装（自带 64MiB 帧长防护） |
| 内置通道 | nexus:main / nexus:registry-sync / nexus:mod-sync（=3，与生产日志 channels=3 一致） | NexusKernel.boot 注册 | 进程内 dispatch + TCP 握手清单 |
| RCON 命令面 | HostCommandBridge → 宿主 Brigadier | — | /nexus-verify（→runNexusVerify→sender.sendMessage→宿主控制台/RCON）；/nexus（→NexusMenu.handleCommand：mods/toggle/override/diag/gui/mixin/channels/conflicts/help） |

## 一致性核验结论
1. 握手帧双向一致：两端共用 HandshakeCodec 常量（MAGIC/PROTOCOL_VERSION/SIDE_*/KIND_*），encode/decode 同类对称；listener-first 三帧交换时序互补；--nexus 默认端口与 DEFAULT_PORT 一致；RegistrySync FULL/ACK 编解码对称（实测非 ASCII UTF-8 字段亦往返一致）。
2. RCON 注册面：/nexus-verify 注册→实现一致（round_16 rcon.log 有真实输出）。/nexus 注册存在，但实现有 3 处不一致（已修复，见下）。

## 修复清单（全部编译通过；7728 文件全量 javac 与 build.sh 同参通过）
- src/nexus/net/HandshakeCodec.java：readFrame/readUtf 加 MAX_FRAME_BYTES(8MiB)/MAX_STRING_BYTES(1MiB) 上限（原实现按未信源 varint 直接 new byte[len]，实测 2GB-1 帧头触发 OutOfMemoryError）。
- src/nexus/net/ProtocolGateway.java：readFrame(comp)/readMcPacket 同源帧长防护；**真 bug**：boundPort 记 requested port 而非 ss.getLocalPort()，listenPort=0 时报告 0 → `HeadlessClient --selftest` 必然 Connection refused（修复后自测通过：753→765 翻译 + ping/pong 往返）。
- src/nexus/net/NexusChannels.java：dispatch 载荷 getBytes() 显式 UTF-8；boundPort 同改 getLocalPort()（显式端口行为不变）。
- src/nexus/bukkit/HostCommandBridge.java：/nexus 结果回送真实命令源（与 /nexus-verify 一致，RCON 不再空 response）；RCON 无斜杠 "nexus" 前缀剥离；注释补 gui/help 子命令。
- src/nexus/ui/NexusMenu.java：裸 "nexus"（RCON 无斜杠）落 help 而非 unknown；"nexus channels" 打印通道 id/owner（旧实现打印 ChannelEntry 对象地址）。

## 纯 JVM 自测（真实 TCP；专用端口 -Dnexus.channel.port=25971；echo 帧测试用 OS 随机端口；未触碰 25999/25565/25564）
测试载体：build/r4_13_test/src/NetConsistencySelfTest.java（保留可重跑）；
运行：java -Dnexus.channel.port=25971 -cp "build/r4_13_test/classes_shadow:build/r4_13_test/classes:build/classes:lib/*" NetConsistencySelfTest
结果：**22 pass / 0 fail**（含：真实 HeadlessClient.nexusHandshake 三帧交换、指纹 MATCH、nexus:main dispatch 送达、帧字节级往返一致、敌意帧头拒绝、/nexus 全子命令面）。关键输出：
```
NEXUS-CHANNELS listener ONLINE on 127.0.0.1:25971 (channels=4, real TCP)   [3 内置+selftest，复现生产 channels=3 来源]
NEXUS_HANDSHAKE=peer=nexus-server/nexus-kernel@unresolved channels=[nexus:main,nexus:mod-sync,nexus:registry-sync,selftest:r4-13] syncEntries=0 peerFingerprint=e3b0c44298fc
NEXUS-REGISTRY-SYNC: fingerprints MATCH with /127.0.0.1:37362 (no resync needed, 0 entries)
PASS nexus:main dispatch delivered (sender=r4-13-probe)
PASS oversized frame header rejected with IOException (no huge allocation)   [修复前: OutOfMemoryError]
GATEWAY_SELFTEST_STATUS={"fake":"nexus-gateway-selftest","serverProtocol":765}  [boundPort 修复后 --selftest 通过]
```
（standalone mcVersion=unresolved 属预期：无内核 boot；生产日志为 1.21.1。）

## REQUESTS
1. scripts/master_test_runner_v8.sh:357（及 v4:224）：`CMDS="list nexus-verify nexus diag ..."` 未加引号展开，"nexus diag" 被拆成两条独立 RCON 命令（"diag" 单独发送必为 Unknown command，round_16 rcon.log 已实证）。请脚本属主改为单条传递 "nexus diag"（如 CMDS 数组或转义引号），否则 diag 验收从未真正走过目标路径。
2. V4SelfTest.V4-02 `NexusChannels.startListener()` 用默认 25999 无自测端口覆盖——与运行中混沌测试同端口段有 bind 竞争风险（自动 +1 重试可掩盖）。建议自测加 -Dnexus.channel.port 覆盖。
3. 备忘（非代码缺陷）：round_16 rcon.log 中 nexus-verify 报 NexusVerifierMod ClassNotFound 为测试环境 verifier 未上加载链所致，命令注册→分发→宿主输出链路本身正常。
