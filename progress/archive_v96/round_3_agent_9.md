# Round 3 子代理 SA-3.9 | Task ID R3-9
## Rift/Meddle 监听接口精确名单（R1-9 REQUEST #5 落地）

- STATUS: DONE
- 仓库: /home/z/my-project/nexus-main
- 名下文件: src/nexus/load/LegacyRedirectTable.java、src/nexus/load/DropInSandbox.java
- 纪律: 禁 git / 禁真实游戏（合成 jar 静态验证允许）/ 禁 build.sh —— 全程遵守

## 结论摘要

1. **任务规格名 `rift.listener.*` 与 `meddle.api.*` 在真实加载器中不存在**（WebSearch 零命中 +
   真实源码零命中）——未闭环不补。Rift/Meddle 监听接口的**真实形态**已通过 GitHub 一手源码
   确证并落地 KNOWN_INTERFACES/KNOWN_ANNOTATIONS（精确形态）+ classify 前缀补全。
2. Rift（2018 1.13/1.13.2，Runemoro/DimensionalDevelopment）：真实包为
   `org.dimdev.riftloader.*`（加载器核心+入口监听）与 `org.dimdev.rift.*`（API 监听器）；
   入口 = riftmod.json `"listeners"` 指名实现 `InitializationListener` 的类。
   **R1-9 既有 candidate 前缀 `net.rift.*`/`rift.*` 保留**（无证据证实亦无证伪；语料零命中，
   零误报面）。
3. Meddle（2016 1.9/1.10，FyberOptic）：入口为 **`@MeddleMod` RUNTIME 注解**（已在
   KNOWN_ANNOTATIONS，本次源码确证成员集 `{id,name,author,version,depends}`）；MeddleAPI
   独立 mod 的真实包为 `net.fybertech.meddleapi.*`（非 `meddle.api.*`）。

## 语料检索结果（data/heavy_pool + component_pool + components，文件名+全量解包清单 grep）

- 文件名：`rift|meddle|fybertech|liteloader` → **零 Rift/Meddle 时代 jar**（无命中）。
- 条目清单（jar -tf 全量 106 个 jar/zip）：唯一命中 `component_pool/Literally-Nothing.jar`
  的 **riftmod.json**（通用多加载器模组的 Rift 元数据，schemaVersion 1，"listeners" 字段
  形态与真实 Rift 一致）——但 jar 内仅 1 个类（online/zx_spectrum/LiterallyNothing.class，
  非 Rift 监听实现），**不含任何 rift/meddle 监听接口类文件**。
- 其余命中均为子串假阳性（ThirFty/driftwood/snowdrift 等）。
- **结论：本仓语料不含 Rift/Meddle 监听接口实证 → 转向 GitHub 一手源码闭环。**

## Web 检索与一手源码确证（名单+来源表）

### Rift（2018，1.13/1.13.2；Runemoro/DimensionalDevelopment，Chocohead 参与；任务称 Aether/gyll 未见独立旧版仓库）

| 确证接口（内部名） | 用途 | 来源 URL |
|---|---|---|
| org/dimdev/riftloader/listener/**InitializationListener** | **mod 入口监听**（riftmod.json "listeners" 实现面，`void onInitialization()`） | ① https://github.com/DimensionalDevelopment/Rift release v1.0.4-106 sources jar（Rift-1.0.4-106-sources.jar → org/dimdev/riftloader/listener/InitializationListener.java）② https://github.com/FabricCompatibilityLayers/Fabricated-Rift → src/main/java/org/dimdev/riftloader/listener/InitializationListener.java ③ 实际模组 https://github.com/Ivan-Alone/PlayGround-1.13.2（riftmod.json + Client.java `implements InitializationListener`） |
| org/dimdev/riftloader/listener/**Instantiator** | 实例化监听（同包） | 同上 ①②（RiftLoader.java `getListeners(Instantiator.class)` 调用面确证） |
| org/dimdev/rift/listener/**（29 个全量）**: ArgumentTypeAdder, BiomeAdder, BlockAdder, BootstrapListener, BurnTimeProvider, ChunkEventListener, ChunkGeneratorReplacer, CommandAdder, DataPackFinderAdder, DimensionTypeAdder, DispenserBehaviorAdder, EnchantmentAdder, EntityTypeAdder, FluidAdder, ItemAdder, MessageAdder, MinecraftStartListener, MobEffectAdder, PacketAdder, ParticleTypeAdder, RecipeAdder, RecipeSerializerAdder, ResourcePackFinderAdder, ServerTickable, SoundAdder, StructureAdder, TileEntityTypeAdder, ToolEfficiencyProvider, WorldChanger | Rift API 监听器包（全部 interface，逐文件核实） | https://github.com/DimensionalDevelopment/Rift（v1.0.4-106 与 v1.0.4-64 sources jar 双版本核对；端口面 https://github.com/FabricCompatibilityLayers/Fabricated-Rift → src/main/java/org/dimdev/rift/listener/ 同名单） |
| org/dimdev/rift/listener/client/**（9 个）**: AmbientMusicTypeProvider, ClientTickable, EntityRendererAdder, GameGuiAdder, KeyBindingAdder, KeybindHandler, OverlayRenderer, TextureAdder, TileEntityRendererAdder | Rift API 客户端监听器 | 同上 |
| `rift.listener.*` / `net.rift.*`（任务规格名） | — | **未闭环**：WebSearch（多组查询含引号精确串）零命中；Rift 全部公开 tag（v1.0.4-64…106）源码均无此包。不补。 |

补充实证：riftmod.json 的 "listeners" 字段形态（PlayGround 实样）+ RiftLoader.java 源码
"jars containing a 'riftmod.json' at their root"（仓内 ModScanner/EcosystemDetector 既有
verified 记录与本轮一致）。

### Meddle（2016，1.9/1.10；FyberOptic）

| 确证名（内部名） | 用途 | 来源 URL |
|---|---|---|
| net/fybertech/meddle/**MeddleMod** | **mod 入口注解**（RUNTIME @interface，成员 id/name/author/version/depends）——R1-9 已在 KNOWN_ANNOTATIONS，本轮源码确证 | https://github.com/FyberOptic/Meddle → src/net/fybertech/meddle/MeddleMod.java；实际模组声明面 https://github.com/FyberOptic/Blastproof（BlastTweak.java `@MeddleMod(id=...)`）、https://github.com/FyberOptic/HeavyMeddle（HeavyTweak.java） |
| net/fybertech/meddleapi/MeddleClient$**IDisplayGui** | MeddleAPI GUI 监听接口（嵌套形态） | https://github.com/FyberOptic/MeddleAPI → src/main/java/net/fybertech/meddleapi/MeddleClient.java（`public static interface IDisplayGui`） |
| net/fybertech/meddleapi/MeddleClient$**IKeyBindingState** | MeddleAPI 按键状态监听接口 | 同上 |
| net/fybertech/meddleapi/MeddleClient$**ICustomBlockRenderer** | MeddleAPI 方块渲染接口 | 同上 |
| net/fybertech/meddleapi/side/**ClientOnly**、side/**ServerOnly** | MeddleAPI 侧注解（RUNTIME @interface）→ 补入 KNOWN_ANNOTATIONS（meddleapi 前缀入表后注解形态兜底必需） | https://github.com/FyberOptic/MeddleAPI → src/main/java/net/fybertech/meddleapi/side/ClientOnly.java（ServerOnly 同目录） |
| `meddle.api.*`（任务规格名） | — | **未闭环**：WebSearch 零命中；Meddle 生态真实 API 包为 `net.fybertech.meddleapi.*`（MeddleAPI 独立 mod；Blastproof/HeavyMeddle import 面实证），`meddle.api.*` 包不存在。不补。 |

注：Meddle mod 的 Tweaker 类实现 `net.minecraft.launchwrapper.ITweaker`（launchwrapper 域，
不属 meddle 包族，本表不桩化——原版/宿主槽位语义）。

## 代码变更（名下两文件）

### src/nexus/load/LegacyRedirectTable.java
1. `KNOWN_INTERFACES`：1 → 44 项。LiteMod（既有）+ Rift 入口监听 2 + API 监听器 29 +
   client 9 + Meddle 嵌套监听 3（精确名单见上表）。
2. `KNOWN_ANNOTATIONS`：+ `net/fybertech/meddleapi/side/ClientOnly`、`side/ServerOnly`。
3. `classifyPackaged`：RIFT 前缀 + `org.dimdev.rift.` / `org.dimdev.riftloader.`；
   MEDDLE 前缀 + `net.fybertech.meddleapi.`（真实形态；candidate 前缀原样保留）。
   ——与仓内既有认知一致（ModScanner/EcosystemDetector 的 isNonMeddleTweak 早已记录
   "org.dimdev.riftloader // Rift 加载器自身"）。
4. 类头 javadoc 与 Kind 注释更新（真实形态 + 来源标注）。

### src/nexus/load/DropInSandbox.java
- 仅 javadoc（legacyEntryCandidates 的家族覆盖描述更新为确证/candidate 双标注）——行为零变更。

## 合成 jar 探测自检（静态验证，非真实游戏）

合成 jar `/tmp/r3a9_synth/rift_meddle_synth.jar`（7 类 + riftmod.json；全部按一手源码真实形态
编写：Rift 入口接口 + PlayGround 式 Client 实现、@MeddleMod 注解 + HeavyMeddle 式
BlastTweak、MeddleClient$IDisplayGui + BlastGuiHandler 实现）。

驱动 /home/z/r3a9drv/nexus/load/R3A9Probe.java 输出（26 PASS / 0 FAIL）：

```
classCount=7 maxMajor=65
legacyEntries=[net/fybertech/blastproof/BlastGuiHandler, ru/ivan_alone/playground/minecraft/Client]
referencedLegacy=[net/fybertech/meddleapi/MeddleClient$IDisplayGui, net/fybertech/meddleapi/MeddleClient,
                  net/fybertech/meddle/MeddleMod, org/dimdev/riftloader/listener/InitializationListener]
usageHint org/dimdev/riftloader/listener/InitializationListener super=false iface=true
usageHint net/fybertech/meddleapi/MeddleClient$IDisplayGui super=false iface=true
PASS legacyEntries hit: Rift mod Client implements InitializationListener
PASS legacyEntries hit: Meddle mod BlastGuiHandler implements MeddleClient$IDisplayGui
PASS referencedLegacy: InitializationListener / MeddleClient$IDisplayGui / @MeddleMod（注解描述符）
PASS usageHint: 两接口均 implements 位置（非超类）
PASS classify: riftloader.listener / rift.listener.client -> RIFT；meddleapi 嵌套/侧注解 -> MEDDLE
PASS shapeOf: InitializationListener / MinecraftStartListener / client/ClientTickable /
             Instantiator / MeddleClient$IDisplayGui -> INTERFACE（KNOWN_INTERFACES 无位置证据兜底——REQUEST #5 语义）
PASS shapeOf: @MeddleMod / @ClientOnly / @ServerOnly -> ANNOTATION
PASS stubBytes+parseMini roundtrip: INTERFACE 桩名保持 + ACC_INTERFACE 标志位
PASS 负向×5: 接口自身不入 legacyEntries；org.dimdev.other / net.fybertech.other /
             org.spongepowered -> MODERN；无 net.minecraft.* 误报
=== R3-9 PROBE RESULT: 26 PASS / 0 FAIL ===
```

真实语料回归（/home/z/r3a9drv2 R3A9Regression，3 PASS / 0 FAIL，R1-9 基线保持）：
```
MITE-1.6.4-R196.zip:        classes=1186 legacyRefs=0 legacyEntries=[] vanillaRepl=2
BTWMod4-B0000003.zip:       classes=1923 legacyRefs=0 legacyEntries=[] vanillaRepl=1
Literally-Nothing.jar:      classes=1    legacyRefs=0 legacyEntries=[] vanillaRepl=0
（含 riftmod.json 的通用模组零类级误报；BTW vanillaRepl=1 与 R1-9 REQUESTS-3 的 +1 检出一致）
```

## 编译验证

- 任务字面命令：`javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r3a9
  src/nexus/load/LegacyRedirectTable.java` → **EXIT 0**；DropInSandbox.java 同命令 → **EXIT 0**
  （仅 MiniJson 既有 unchecked note）。
- 环境注记：本任务进行中 src/nexus/mixin/*（MixinConflictGuard/Handler/Support，非本任务文件）
  被并行代理持续编辑，-sourcepath 传递依赖一度瞬断；等其稳定后字面命令复验通过，另以
  `-cp "lib/*:build/classes"`（冻结快照）双轨复核两文件均 EXIT 0——本任务两文件自身无错。

## 工作日志

- 通读 R1-9 REQUESTS（#5 为本任务）、LegacyRedirectTable.java 全文、DropInSandbox 相关面。
- 语料三目录全量（文件名 + jar -tf 条目）grep rift/meddle/fybertech/liteloader。
- WebSearch 4 组 + GitHub HTML/raw 一手抓取：DimensionalDevelopment/Rift（repo 树、tags、
  v1.0.4-106/-64 sources+binary jar 下载解包）、Fabricated-Rift、Ivan-Alone/PlayGround-1.13.2、
  FyberOptic/Meddle、MeddleAPI、Blastproof、HeavyMeddle；Miraheze modwiki 被 Cloudflare 拦（改用
  GitHub 一手源码）。GitHub API 匿名限流（改 HTML 树遍历 + release 资产直链）。
- 全部 38+2 个 Rift 监听文件逐一头文件核实 `public interface`；Meddle 三嵌套接口逐行核实。
- 代码落地（两文件）+ 编译 + 合成 jar 26 断言 + 语料回归 3 断言。

## REQUESTS

1. **主代理归档确认**：任务规格名 `rift.listener.*`/`net.rift.*`/`meddle.api.*` 经检索不存在于
   真实加载器（Rift 真实形态 org.dimdev.rift*/riftloader，Meddle 为 net.fybertech.meddleapi.* +
   @MeddleMod 注解）——R1-9 的 candidate 前缀本次**保留未删**（零语料命中、零误报面）；若后续
   轮次需要收紧，删除 `net.rift.`/`rift.`/`meddle.` 三前缀即可（本任务未动，避免行为面越权变更）。
2. **EcosystemDetector/ModScanner（非本任务文件）**：RIFT/MEDDLE 家族的 candidate 注释
   （"net.rift 包 candidate"）可依本表更新为 org.dimdev.* 确证形态；两文件 isNonMeddleTweak
   已含 org.dimdev.riftloader，无需改。
3. Rift mod 入口执行面建议：EntrypointInvoker 并入 legacyEntryCandidates 时（R1-9 REQUESTS-1b
   未落地项），riftmod.json "listeners" 类名（点分）可直接与 scanBayJar 的 legacyEntries
   （斜线形态）互证——PlayGround 实样字段名 "listeners"。
