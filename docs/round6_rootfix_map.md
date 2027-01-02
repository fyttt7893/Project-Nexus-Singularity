# V9.7 Round 6 根修映射索引（SA-7.13 入档 2027-01-02；Round 7 文档同步）

> 性质：**纯文档**——本文件只做"失败队列 → Round 6 修法 → 残余 / 下一跳"的指针索引，不含新数字；
> 所有事实取自 `progress/round_6_agent_{1..16}.md` 的 STATUS / CHANGES / REQUESTS 段、集成 commit
> `262963f`（2027-01-02 10:15Z）说明与 `git show --stat`（只读）、以及树内 `dist/` / `results/`
> 时间戳实查。逐条成果全文见 `CHANGELOG.md` v9.7「Round 6 完成」段。未修改 `src/` / `scripts/` /
> `tools/`，零 git 写操作，未启动游戏。

---

## 1. 验证边界（先读）

| 项 | 状态（入档时点实查） |
|---|---|
| 交付级别 | Round 6 的 16 项全部为"规定命令编译 + 纯 JVM 冒烟"级（各代理冒烟在仓库外 `/home/z/sa6_*` 或 `/tmp/sa6_*` 隔离目录，冒烟断言 15–71 项不等），**未启动游戏** |
| dist | `dist/nexus-loader.jar` / `dist/nexus-loader-fat.jar` / `dist/lib/nexus-api.jar` 于 10:12Z 重建（`jar tf` 实查已含 `CommonLevelAccessor` / `RegisterGuiLayersEvent` / `org/bukkit/craftbukkit/CraftServer` 等 Round 6 新类；Round 7 在途期间 fat jar 10:21Z 另有重建，以集成为准） |
| 双端复测 | **未执行**——`results/dual_end/summary.json` generatedAt 仍 09:32:45Z（Round 5 集成后 dist，DUAL_OK 7/14） |
| 混沌复测 | **未执行**——`results/master_v8.log` / `results/summary.csv` 仍 08:24Z（旧 dist 16 轮） |
| 门禁 | commit `262963f` 说明口径"门禁 8/8 全绿"；Round 6 在途红项（`src/nexus/bukkit/BukkitKernel.java` `SwallowedCauseCapture.flush` EMPTY_BODY）已在集成时归零（入档前只读基线 `tools/ast_report.json`：7824 文件 / 31495 成员 / 六类全 0）。Round 7 并行落码另有在途红项（`src/net/minecraft/core/MappedRegistry.java` `wrapAsHolder` LITERAL_BODY），与本索引无关，见 `DOCUMENTATION.md` 终态指标注 |

因此下表"根修"一律指**源码 + 冒烟级闭环**，不代表 dual_end / 混沌槽位已翻转。

## 2. dual_end 1.21.1 09:32Z 失败队列（7 槽）→ Round 6 修法 → 残余

失败队列出处：`results/dual_end/dual_1.21.1.json` / `summary.json`（09:32:45Z）；逐字诊断见
`CHANGELOG.md` v9.7「dual_end 1.21.1 新 dist 复测」段 ③。

| 槽（09:32Z 判定） | 当时首见诊断 | Round 6 修法（SA / 冒烟） | 残余 / 下一跳（入档时点仍在树） |
|---|---|---|---|
| **Botania**（BOTH_FAIL） | 服务端 `VerifyError … BotaniaAPI.<clinit>()V @31: putstatic … 'BotaniaAPI$2' is not assignable to 'csg'`；客户端 `PacketDistributor.<init>` NSME | **SA-6.1 值转换桥**：`src/nexus/translate/TranslationEngine.java` [D] VALUE_CONVERSION——流向宿主 record 槽的 mod 实例改写为运行期生成的 `nexus.bridge.ArmorMaterialBridge.toRecord(Object)` + checkcast，反射读 8 个 SRG 访问器构造真实 `csg`（真实 Botania jar + 1.21.1 client 类路径 31/31，接口宿主负控 7/7）；前置链 = SA-4.4 形态照抄 → SA-5.6 `InterfaceKindFilter` 剔除 implements → SA-6.1 值转换，**VerifyError 根修链闭环** | `ArmorItem.<init>` 1.21.1 首参 `Holder<ArmorMaterial>`（装载/链接通过、执行期 NSME）；`SoundEvents.ARMOR_EQUIP_LEATHER` 跨版字段描述符（equipSound 组件中性化）；`invokeinterface` 接收者形态；客户端 `PacketDistributor.<init>` 与 `BossEvent` 缺类未涉及 |
| **FarmersDelight**（CLIENT_FAIL；服务端 FAILED_DIAGNOSED） | 服务端 `DeferredRegister$DataComponents.registerComponentType` NSME（`ModDataComponents.<clinit>:24`）；客户端 harness 仍 `defineList` NSME | **SA-6.6**：`src/net/minecraft/core/registries/BuiltInRegistries.java` 46 → 153 字段（`PLACEMENT_MODIFIER_TYPE` 根修，DefaultedRegistry / Registry 声明类型按真实类取）+ `src/net/minecraft/world/level/levelgen/placement/PlacementModifierType.java` 接口化；FD 1.21.1 / 1.20.1 两条链 NSFE 消失 | 下一跳 = `Registry.key()` / `m_123023_()` NSME（`src/net/minecraft/core/Registry.java` 当时为 0 方法标记接口，SA-6.6 REQUEST #1；Round 7 并行落码已在工作树补入 `key()` default，未集成）；`registerComponentType` 影子本轮未被定义（SA-5.3 种子被需求但未定义）；客户端 `loadModClient` 路径未经种子预注入——Round 6 未涉及 |
| **ImmersiveEngineering**（CLIENT_FAIL；服务端 FAILED_DIAGNOSED） | 服务端 `IModFileInfo.versionString()` NSME（`IEApi.getCurrentVersion:103`）；客户端 `defineList` / `Ingredient.LIST_CODEC` / `ModelLayerLocation.<init>` / 多处缺类 / VE ×7 | **SA-6.2**：`src/net/neoforged/neoforgespi/language/IModFileInfo.java` default `versionString()`（mods.toml version，缺省 "1.0"）+ `getMods()` + 工厂；`src/net/neoforged/neoforgespi/language/IModInfo.java` class→interface + 7 方法行为级（26/26，真实 IE 字节码 `getCurrentVersion()` 返回 12.4.2）；**SA-6.10** Forge 侧（1.20.1 生态）`enqueueWork` 家族 10 文件（71/71） | Forge 1.20.1 孪生 `src/net/minecraftforge/forgespi/language/IModFileInfo.java` 同形缺口（SA-6.2 REQUEST #1）；`ModContainer.getModInfo()` 仍缺（Mekanism 同受影响）；客户端其余缺口未涉及 |
| **Jade**（CLIENT_FAIL） | `VerifyError … CommonProxy.getBlockPickedResult @11: 'BlockHitResult' is not assignable to 'HitResult'` | **SA-6.15 诊断**（零源码改动）：逐类加载 308 类，SA-4.2/5.8/6.9 的 Level/Entity 族已闭环，残余为十项"桩层次/形态反向 + 成员缺失 + null 静态量 + 外部闭包"清单；overlay 实证十项补齐后 VE 13→0 / ICCE 2→0 / InstE 5→0 / NSME 4→0 / NSFE 3→0 | **十项修复均未落**（`src/net/minecraft/world/phys/HitResult.java` 入档时点仍 `extends BlockHitResult`）；十项全文见 `progress/round_6_agent_15.md` §3 / REQUESTS |
| **EssentialsX**（CLIENT_ONLY；服务端 FAILED_DIAGNOSED） | 服务端 `onEnable:495 → handleCrash → onDisable` NPE（`getServerStateProvider()` null） | **SA-6.4 三层根因**：NPE 为次生——真因 = `NexusServerImpl.getBukkitVersion()` 返回 `1.20.4-nexus` 违反 `<mc>-R<rev>[-SNAPSHOT]` 契约（EssentialsX `VersionUtil` 正则 IAE）；`src/nexus/bukkit/BukkitKernel.java` `bukkitVersionSurface()` 随宿主发布版 + 诊断 `maskedPrimaryNote` + `SwallowedCauseCapture` 回捞被吞主因（真实 jar 17/17，夹具 `results/sa64_smoke/`） | 第 2 层 `org.bukkit.craftbukkit.CraftServer` 已随 10:12Z 重建入 dist；**第 3 层 `src/org/bukkit/ChatColor.java` 缺 `MAGIC`**（SA-6.4 R6-4-2，冒烟实际卡点）Round 6 入档时点开放——Round 7 并行落码已在工作树补入 `MAGIC`，未集成，以集成为准 |
| **GriefPrevention**（CLIENT_ONLY；服务端 FAILED_DIAGNOSED） | 服务端 `FileConfiguration.isBoolean(String)` NSME（`loadConfig:643`） | **SA-6.3**：`src/org/bukkit/configuration/MemorySection.java` 补 is* 家族 +6（根因 = 真实 Bukkit is* 全声明于 MemorySection，JVMS 5.4.3.3 沿超类链解析）；GP / EssentialsX / Dynmap 29 个 config 引用审计 29/29，往返冒烟 30 断言 | config API 之外若再出 NSME 需以实跑诊断为准；`ConfigurationSection` 接口声明（低优先） |
| **Dynmap**（CLIENT_ONLY；服务端 FAILED_DIAGNOSED） | 服务端 `NoSuchFieldError: Class dfy does not have member field 'net.minecraft.core.RegistryBlockID q'`（`initializeBlockStates:159`） | **SA-6.5**：`TranslationEngine.rewriteCalls` 新增 `visitFieldInsn` desc 改写面（标准重映射预算后 desc 仍泄漏 MC 命名空间 → 咨询 `hostFieldDescOverride` → 仅换 desc）；真实 Dynmap 字节 × 1.21.1 类路径 18/18，最终 `getstatic dfy.q:Ljs;` | **owner 泄漏**：同类 `invokevirtual net/minecraft/core/RegistryBlockID.iterator()` 等 7 处为 Spigot 类名 owner（需 Spigot→mojmap 类名表挂进类链面，SA-6.5 REQUEST #2）；mod 自有字段 desc 泄漏（`reg:Lnet/minecraft/core/IRegistry;` ×4） |

另：Mekanism（09:32Z DUAL_OK，`setupHandlers=0` / `clientSetupHandlers=0`）——`EntityRenderersEvent$RegisterLayerDefinitions` 缺类由 **SA-6.11** 消账（两代 `EntityRenderersEvent` + `RegisterGuiLayersEvent` 新建，Mekanism `ClientRegistration` 46 签名解析、`staticSubscribers 6 → 23`）；`clientSetupHandlers` 恒 0 的根因为总线路由（`@EventBusSubscriber` 省略 `bus` 时整类走 GAME，SA-6.11 REQUEST #2）；`ModContainer.getModInfo` / `RegistryBuilder.defaultKey` / `LevelTickEvent$Post` / `Util.makeDescriptionId` / `ResourceKey.createRegistryKey` 五项仍开放。

## 3. 失败队列之外的 Round 6 交付

| SA | 面 | 要点 | 冒烟 |
|---|---|---|---|
| SA-6.7 | 命令注册时机 | 根因 = `runProbes` 逐舱 `finally` 立即 `unload()` → `unregisterAll` 清空订阅 → 批次收尾派发 RegisterCommandsEvent 时监听器已不存在（round_16 `mods registered 0 real command(s)` 实证）；修法 = `src/nexus/forge/ForgeKernel.java` `fireRegisterCommandsStage`（批次级幂等、携带宿主真实 Brigadier dispatcher、两代事件面）+ `src/nexus/core/NexusKernel.java` `forgeBayPinned`（成功舱不 unload / 不 close 直至批次收尾）+ `awaitLifecycle` 主动驱动 | 真实 Jade-1.20.1 jar + 合成 cmdmod 双舱 22/22：`mods registered 2 real command(s) … [jade, sa67probe]` |
| SA-6.8 | RCON 输出 | `src/nexus/bukkit/HostCommandBridge.java`：adventure `Component` → legacy → 既有 `sendMessage(String)` 通道（RC-1 黑洞）；`awaitLateOutput`（RC-2：LuckPerms 异步 executor 输出晚于 RCON 响应组装，缓冲空则 ≤1200ms 轮询 + 60ms 宽限） | 15/15 |
| SA-6.9 | MC 桩边 | `LevelReader` + `SignalGetter, BiomeManager.NoiseBiomeSource`；新建 `src/net/minecraft/world/level/CommonLevelAccessor.java`；`LevelAccessor` + `CommonLevelAccessor`；`Entity` + `EntityAccess, ScoreHolder, SyncedDataHolder` + 显式 `getDisplayName()` | 45/45 + 负对照 8 处 |
| SA-6.10 | Forge FML | `src/net/minecraftforge/fml/event/lifecycle/` 10 文件：`ModLifecycleEvent` / `ParallelDispatchEvent`（`enqueueWork` 两重载行为级）新建，4 个 setup 事件改继承，IMC / GatherData 三事件可投递 | 71/71 + 负对照 5/5 |
| SA-6.11 | 渲染事件桩 | `src/net/neoforged/neoforge/client/event/RegisterGuiLayersEvent.java` + 两代 `EntityRenderersEvent`（嵌套四事件，取代 6 份二进制名冲突平铺件） | 55/55 |
| SA-6.12 | `scripts/rcon_client.py` | round_16 "6/9" 定性为命令表版本错位（非会话截断）；修多包续读 / 单条异常不中断 / 逐条 flush / `RCON-SUMMARY` + 退出码 | mock 6 用例 22 断言 |
| SA-6.13 | `scripts/master_test_runner_v8.sh` | `archive_plugins_slot` 抽函数 + 7 个出口调用（早停轮同样归档 `plugins/` + `plugins_manifest.txt`） | `bash -n` + 0-JVM 23/23 |
| SA-6.14 | `scripts/verify_round.py` | (a) 类 kernel-dispatch 旁证（`[EVIDENCE:dispatch]`，显式否定文案否决）；`--selftest` 16 → 22；round_16 只读复跑 FUNCTIONAL 4 → 5 | 22/22 |
| SA-6.16 | 文档 | Round 5 完成段 + dual_end 09:32Z 复测段 + 1.20.4 GUI 证据升 (A) | `verify_docs --fix` missing=0 |

## 4. R6-16-3 八项对账（SA-6.16 列出的 Round 6 候选缺口）

| 项 | 缺口 | Round 6 结果 |
|---|---|---|
| (a) | `DeferredRegister$DataComponents.registerComponentType(String, UnaryOperator)` 影子 | 未被定义；FD 阻塞点经 SA-6.6 后移至 `Registry.key()` NSME |
| (b) | 客户端 `loadModClient` 路径未经 `predefineInto` 种子预注入 | 16 份进度档均未涉及，仍开放 |
| (c) | `TranslationEngine.visitFieldInsn` desc 改写接线 | **SA-6.5 落地** |
| (d) | ArmorMaterial 值转换桥 | **SA-6.1 落地** |
| (e) | `IModFileInfo.versionString()` | **SA-6.2 落地** |
| (f) | `FileConfiguration.isBoolean(String)` | **SA-6.3 落地** |
| (g) | `BlockHitResult → HitResult` 桩继承边 | SA-6.15 诊断完成（十项清单之首），修复未落 |
| (h) | Mekanism 残余六项 | `RegisterLayerDefinitions` 缺类 → SA-6.11 消账；其余五项开放 |

## 5. Round 7 复测观察点（以 10:12Z dist 跑 dual_end 1.21.1 / 混沌时逐条核对）

1. `[VALUE_CONVERSION] recipe ArmorMaterial ARMED for host 1.21.1` / `converted mod instance vazkii.botania.api.BotaniaAPI$2 -> host record csg`——Botania 服务端 `BotaniaAPI.<clinit>` VerifyError 应消失；下一跳预期为 `ManasteelArmorItem.<init>` 执行期 NSME（Holder 形态）。
2. IE 服务端 `IEApi.getCurrentVersion` 不再 NSME；1.20.1 生态客户端 `ForgeCommonInitializer.commonSetup` 的 `enqueueWork` 应落 `BehaviorProbe … ParallelDispatchEvent.enqueueWork` 留痕而非 NSME。
3. GriefPrevention `loadConfig` 不再 `isBoolean` NSME；Dynmap `BukkitVersionHelperSpigot121` 应出现 `[TRANSLATE] FIELD … desc-rewrite` 行且 `dfy.q` NSFE 消失（随后预期在 `RegistryBlockID.iterator()` owner 泄漏处 NCDFE）。
4. EssentialsX `[BUKKIT]` 诊断行应带 `plugin log tail:`，且主因不再是版本串 IAE——若仍失败，预期回捞行为 `ChatColor.MAGIC` NSFE（R6-4-2；Round 7 并行落码已在工作树补入，以集成为准）。
5. Forge 槽位 `[FORGE] stage=REGISTER_COMMANDS mod=<id> handlers=N verdict=OK`（N > 0）与 `mods registered N real command(s)`；SA-5.12 b-1 类 9 槽（spark ×4 / Jade / Mekanism / Carpet / WorldEdit ×2）是否转 (a) 类。
6. 混沌 `rcon.log` 末行 `RCON-SUMMARY sent=9 received=M`（M < 9 即 rcon-session-failed，不再静默）；`BEHAVIOR-EVIDENCE … dispatch=N`——Round 7+ FUNCTIONAL 与轮 5–16 基线不可直接横向比较（见 `ANALYSIS_REPORT.md` §6 第 9 条）。
7. 早停轮 `results/round_N/plugins/` + `plugins_manifest.txt` 在场（SA-6.13）。

## 6. Round 7 处置指针（Round 8，SA-8.14）

Round 7（SA-7.2..SA-7.16，集成 commit `9b45f65`，15/16 子代理，累计 110）对 §2 失败队列与 §5 观察点的源码级推进：
Botania `ArmorItem.<init>` Holder 形态 → SA-7.9（真实 `ManasteelArmorItem` 构造 36/36）；FarmersDelight `Registry.key()` / `m_123023_()` NSME → SA-7.5，
客户端 defineList 种子缺口 → SA-7.6（NSME 8 → 0）；Jade 十项 → SA-7.1 落码入树（无进度档 / 冒烟存证，Round 8 重派核验）；
EssentialsX `ChatColor.MAGIC` → SA-7.4（并补 `getByChar`，下一缺口 `Material.isTransparent()`）；Dynmap owner 泄漏 → SA-7.7（52 条 Spigot 类名表）；
Mekanism 客户端 → SA-7.2 / SA-7.3 / SA-7.11（`ModelEvent` 两代、逐处理器总线路由、三成员缺口）。
**§5 的七条观察点全部仍未核对**：`results/dual_end/summary.json` generatedAt 仍 09:32:45Z；混沌主控 10:53Z 以新 dist 复跑在 F9 安装器门禁因 `/tmp` 空间不足失败，未进入任何轮次。
逐条映射与 Round 8 观察点见 `docs/round7_rootfix_map.md`；全文见 `CHANGELOG.md` v9.7「Round 7 完成」段。
