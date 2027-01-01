# Round 6 Agent 6 (SA-6.6) — Task R6-6: 24w06a 跨版 SRG 两段链（dispatch_plan R6-7，难任务）

- STATUS: DONE
- 输入：results/round6_dispatch_plan.md L73（R6-7 行）+ progress/round_4_agent_3.md
  （R4-3 fabricLike 三重门同域先例 + L4 桥的"与宿主可解析性无关先行入表"模式）
- 名下文件：`src/nexus/translate/ForgeSrgRemapper.java`（resolve* 回退段 + build 期
  3 行入表；与 SA-6.5/SA-6.8 并行，改动全部集中在 R6-6 标注块，无交叠区编辑）

## 1. 事实勘验（映射文件交叉核对，无臆造）

- **f_256750_** = CreativeModeTabs.SEARCH：1.20.1 tsrg 行 66056（obf ceg.g，类行
  ceg=C_243506_）；1.20.1_client L74527 起 `CreativeModeTabs -> ceg`、`SEARCH -> g`；
  **24w06a_server L58351** `CreativeModeTabs -> cou`、`SEARCH -> g`。mojmap 名跨版逐字稳定。
- **m_137492_** = Util.makeDescriptionId(String, ResourceLocation)：1.20.1 tsrg 行 1454
  （obf ac.`a (Ljava/lang/String;Lacq;)Ljava/lang/String;`，ac=Util，acq=ResourceLocation
  @1.20.1）；**24w06a_server L628/L648** `Util -> ac`、`makeDescriptionId(...) -> a`。
- 噪声形态实证：`acq`@24w06a=ClientboundPlayerCombatKillPacket（obf 短名逐版漂移）→
  desc 翻译必须区分「mod 版 obf」与「宿主 obf」两命名空间（双候选设计依据）。
- 基线复核（改造前）：1.20.1 链 @24w06a 宿主直连键已可解 f_256750_→g / m_137492_→a
  （dual_24w06a.json 的 NSFE 证据是 T3-C 期旧态）——**两段链的增量面 = 无 tsrg 的
  版本**（快照永无 mcp_config）+ 本链 tsrg 代际外的 id + 直连键 miss 的重试。

## 2. 实现（全部在 ForgeSrgRemapper.java）

- **两段链**：SRG id --(1.20.1 tsrg + 1.20.1 client ProGuard 逆译)→ mojmap 名
  --(宿主 ProGuard memberToObf)→ obf(宿主)。挂 resolveMethod/resolveField 回退链
  **尾部**（method ⑥ 级 / field ④ 级之后、recordMiss 之前）——直连键命中零参与，
  优先级不变（D3 断言零 miss 增量）。
- **新表**：`srgMethodToMojmap`（srg 方法名→mojmap 方法名，与宿主可解析性无关，
  hostMember miss 行同入；record accessor 的 f_ 形方法行同入）+ build 期回填
  `bridgeMappingsDir`/`modMappingsRef`（尾部翻译源）。
- **静态跨版桥** `crossVersionBridge(mappingsDir, hostMappings)`：按 (mappings 目录,
  宿主 ProGuard) 懒构建缓存；数据源定位 `locateBridgeSources` 锚定 1.20.1（-D
  nexus.srgBridgeVersion 可覆盖；目录内已有 SA-6.5 的 mcp_config_1.20.4.zip 仍取
  1.20.1——A1 断言），要求 tsrg+client ProGuard 同版配对（obf 名逐版不同）。
- **无链独立解析面** `resolveSrgCrossVersion(...)`（伪场景/后续挂载面消费）。
- **安全设计**：owner/desc 双候选（宿主 obf 优先 / mod 版 obf 优先——整 desc 单一
  命名空间序翻译，防跨命名空间拼形；候选间均为精确键查找，错候选只 miss 不错配）；
  方法 desc 缺失不解析（防跨重载误配）；f_ 形方法名的字段 obf 末级兜底（R4-3 ② 同型）；
  全链 try/catch 绝不抛（R1-6 容错）；桥数据源缺失 warn-once（CROSS_BRIDGE_FAILED）。

## 3. 自测（/home/z/r6a6/nexus/translate/SelfTestR6A6.java，宿主=24w06a 伪场景）

```
PASS A1 locateBridgeSources pinned 1.20.1 tsrg: mcp_config_1.20.1.zip
PASS A2 paired proguard: 1.20.1_client_mappings.txt
PASS B1 f_256750_ mojmap owner -> g (SEARCH@cou)          ← grep L58351 交叉核对 ✓
PASS B2 f_256750_ obf owner(cou) -> g
PASS B3 m_137492_ mojmap owner+desc -> a (makeDescriptionId@ac)  ← grep L648 ✓
PASS B4 m_137492_ obf owner(ac)+mod 版 obf desc(Lacq;) -> a
PASS B5 m_137492_ desc 缺失 -> null（防跨重载误配）
PASS B6 TagKey.f_203868_() accessor -> b (location@avd)   ← grep L32117 ✓
PASS C1 未知 id f_999999_ -> null / PASS C2 非 SRG 名不劫持 / PASS C3 缺目录 -> null
PASS D1/D2 1.20.1 链 @24w06a 直连键 f_256750_->g / m_137492_->a
PASS D3 直连命中零 miss（尾部未介入——优先级不变）
PASS D4 1.16.5 链(TSRG1) @24w06a m_137492_（代际外 id）-> 尾部两段链 -> a
PASS D5 1.16.5 链 f_256750_（代际外 id）-> 尾部两段链 -> g
INFO D6 1.16.5 链 func_82737_E(Level.getGameTime) = X     ← grep L63277 getGameTime -> X ✓
=== SelfTestR6A6: 16 pass, 0 fail ===
```

## 4. 验证

- 编译：ForgeSrgRemapper + ProguardMappings + TranslationEngine + TinyRemapperIntegration
  + NexusKernel + nsme 包 + 全 src 树（javac 21，`-proc:none`）全部 exit 0。
- 回归：SrgGapReport --selftest **15 checks PASS**（未破坏 SA-3.5 检测器；临时目录
  无 mcp_config 时桥按设计 warn-once 降级，无异常无重试风暴）。
- 桥规模：1.20.1 tsrg + 24w06a server PG → methods=33,717 / fields=21,810（与产线
  1.20.1 链同构；CHAIN_CACHE 共享实例，无重复构建）。
- 未跑真实游戏 / 未用 build.sh / 未动 git / 未干扰混沌（纪律遵守）。

## REQUESTS

1. **产线挂载（TinyRemapperIntegration，非本代理名下文件）**：remapForgeSrgForHost
   在 `findTsrg(modVersion)==null`（快照版 mod，如目标 24w06a 的 SRG 残留引用 jar）
   时当前直接跳过。建议补 8 行回退：tsrg 缺失但 `<modVersion>_client_mappings.txt`
   在位时改用 `ForgeSrgRemapper.crossVersionBridge(home/data/mappings,
   engine.hostMappings())` 构建桥链（或直接对 SRG 形引用走
   `resolveSrgCrossVersion`）+ attachSrgChain——本版已备好全部公开面
   （crossVersionBridge / resolveSrgCrossVersion 均可直接消费）。
2. **srgEra 门**：NexusKernel 侧 `compareMc(modVersion,"1.20.2")<0` 将快照码判为
   非 srgEra（T2-D：快照不参与数值上界比较）——若未来语料出现「目标=快照版且含
   SRG 残留引用」的 jar（spark-1.20.4 同型），冷桥三重门 ③ 需放行该形态。
3. **desc 变体段协调（SA-6.8）**：两段链已内置 owner/desc 双候选（宿主 obf / mod 版
   obf 优先序），与 R1-6 四形态 desc 变体键互补；若 SA-6.8 在 methodGlobalKeys
   变体段扩形态，尾部重试面不变。
4. **锚定版滚动**：桥锚定 1.20.1（任务规格）。若后续登记更新代际 tsrg（如 1.20.4），
   可 -Dnexus.srgBridgeVersion=1.20.4 或改默认——同 id 的 mojmap 名跨版一致，
   换锚定版对既有解析零影响（A1/B* 可复跑验证）。
