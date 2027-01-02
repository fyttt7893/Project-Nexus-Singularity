# V9.7 Round 7 交付映射索引（SA-8.14 入档 2027-01-02；Round 8 文档同步）

> 用途：把 Round 7（SA-7.2..SA-7.16，集成 commit `9b45f65`，15/16 子代理，累计 110）的 15 项交付按
> "对象 → 修法 → 冒烟证据 → 残余 / 下一缺口 → 归属文件" 列成一张可核对的表，供 Round 8 复测与派单直接引用。
> 逐条全文见 `CHANGELOG.md` v9.7「Round 7 完成」段；Round 6 的同类索引见 `docs/round6_rootfix_map.md`。

## 1. 验证边界（先读）

| 项 | 状态（入档时点树内实查） |
|---|---|
| 交付级别 | 15 项全部为"规定命令编译 + 纯 JVM 冒烟"级（各代理冒烟在仓库外 `/home/z/sa7_*` / `/tmp/sa7_*` 隔离目录，未启动游戏；SA-7.9 在宿主侧执行一次 vanilla `Bootstrap.bootStrap()` 作 headless 注册表初始化） |
| dist | `dist/nexus-loader.jar` / `dist/nexus-loader-fat.jar` / `dist/nexus-loader-universal.jar` / `dist/nexus-installer.jar` 10:49Z 重建；`unzip -l` 实查 fat 已含 `ModelEvent$RegisterGeometryLoaders` / `VanillaGuiLayers` / `ModelLayerLocation` / `LevelTimeAccess` / `LevelSimulatedRW`；fat 与 universal 内 `org/apache/logging/log4j` 计数均为 0 |
| 双端 | **未复测**——`results/dual_end/summary.json` generatedAt 仍 09:32:45Z（Round 5 集成后 dist，DUAL_OK 7/14） |
| 混沌 | **未入轮**——10:53Z 以新 dist 复跑，v8 阻断验收 13/13 PASS 后在 F9 安装器门禁因 `/tmp` 空间不足（rootfs 96%）失败；`results/round_*/verify.txt` 仍 07:40–08:24Z 旧 dist 基线；主代理 10:21Z 已打只读快照 `results_pre_r7/`（16 轮目录）；`results/master_v8.log` 已被该失败预检覆盖 |
| 门禁 | 集成 commit 说明"门禁 8/8 全绿"；`tools/ast_report.json` 10:48Z：7824 文件 / 31757 成员 / 六类全 0（SA-7.13 快照的在途红项 `MappedRegistry.wrapAsHolder` 已归零） |
| 完成数 | 15/16；SA-7.1（Jade 残余十项修复）超时未交进度档，其工作树落码已随 `9b45f65` 入树（`HitResult` / `BlockHitResult` / `FormattedText` / `Component` / `MutableComponent` / `ReportedException` / `AbstractWidget` / `EditBox` / `CustomPacketPayload` / `ByteBufCodecs` / `DefaultedRegistry` / 新建 `src/net/minecraft/world/LockCode.java`），**无进度档 / 冒烟存证，Round 8 重派核验** |
| 累计口径 | 主代理 commit 口径"累计 110"；按 Round 1–6 累计 96 + Round 7 完成 15 逐档相加为 111，差额 1 未在树内存证，以主代理口径为准 |

## 2. 15 项交付 → 证据 → 残余

| 代理 | 对象 / 根因 | 修法（归属文件） | 冒烟证据 | 残余 / 下一缺口（归属） |
|---|---|---|---|---|
| SA-7.2 | Mekanism 1.21.1 `ClientRegistration` 静态订阅 `CLASS_NOT_FOUND … ModelEvent$RegisterGeometryLoaders` | 新建 `src/net/neoforged/neoforge/client/event/ModelEvent.java` / `src/net/minecraftforge/client/event/ModelEvent.java`（外层 abstract + 4 嵌套事件，活表 / 可写 `getModels()`；6 份同二进制名平铺件移除） | 51/51；SA-6.11 55 项无替身 55/55；端到端 `staticSubscribers` 6 → 23 | 内核投递 Mod 总线模型事件（`src/nexus` 无 post）；`ModelResourceLocation.standalone` NSME；`IGeometryLoader` 空接口；`UnbakedGeometryLoader` 为 1.21.2+ 形态有意未建 |
| SA-7.3 | `@EventBusSubscriber` 省略 `bus` 即整类 GAME → Mekanism `clientSetupHandlers` 恒 0 | `src/nexus/forge/ForgeKernel.java` `registerStaticSubscriber`：显式 `bus=MOD` 整类 MOD，否则逐处理器按 `IModBusEvent` 路由，经 `src/nexus/forge/ForgeEventBus.java` `addMethod` 单方法通道 | 单元 12/12；端到端 `ClientRegistration -> MOD (+6) + GAME (+11)`，`init(FMLClientSetupEvent)` 首次真实调用 | `clientSetupHandlers>=1` **未达成（=0）**：`src/net/minecraft/util/RandomSource.java` 须为 interface；缺 `ClientPlayerNetworkEvent$LoggingOut` / `RenderLivingEvent$Pre,$Post`；`src/net/minecraft/client/model/HumanoidModel.java` / `PlayerModel.java` 继承倒置；11 个 NeoForge 客户端事件桩补 `implements IModBusEvent` |
| SA-7.4 | EssentialsX 第 2/3 层（`CraftServer` 探针 / `ChatColor.MAGIC`） | 第 2 层前提修正：`CraftServer` 本就在 `dist/lib/nexus-api.jar`（零改动）；`src/org/bukkit/ChatColor.java` 补 `MAGIC` + `getByChar(char/String)` | `BukkitApiSelfTest` 263；真实 EssentialsX 走完整 `loadPlugin` 链 27/27（`results/sa74_smoke/`） | **`src/org/bukkit/Material.java` 缺 `isTransparent()` / `getData()` / `getId()`**（EssentialsX onEnable 当前卡点，R7-4-1） |
| SA-7.5 | FD `Registry.key()` / `m_123023_()` NSME（Registry 为 0 方法标记接口） | `src/net/minecraft/core/Registry.java` 39 default + 5 static + 36 SRG 别名；`src/net/minecraft/core/MappedRegistry.java` 真实 ctor + 值面承载 | FD 1.21.1 / 1.20.1 两链 NSME 消失；注入 MappedRegistry 后 `ModPlacementModifiers.<clinit>` 通过 | `src/net/minecraft/core/registries/BuiltInRegistries.java` 字段仍 null（须实例化为 MappedRegistry，mojmap 名与 SRG 名同实例）；`src/net/neoforged/neoforge/registries/NeoForgeRegistries.java` 缺 `BIOME_MODIFIER_SERIALIZERS`；Forge `src/net/minecraftforge/registries/DeferredRegister.java` 缺 `create(ResourceKey, String)`；Holder 返回面空语义 |
| SA-7.6 | FD 客户端 harness 未经 `predefineInto` 种子预注入（R6-16-3 (b)） | `src/nexus/load/EntrypointInvoker.java` `invokeForgeClientLifecycle` 先于 `loadModClient` 调 `src/nexus/translate/nsme/NsmeBridgeConsumption.java` `predefineIntoClientLifecycle` | ClientHarness FD-1.21.1 `defineList` NSME 8 → 0、`registerComponentType` NSME 0，影子被真实调用；Clumps 负例零扰动 | 复测锚点 `NSME-BRIDGE-CLIENT-PREDEFINE ... installed=2`；`memberResolvable` 守卫只看桩域链（边界注记） |
| SA-7.7 | Dynmap Spigot 类名 owner 泄漏（`RegistryBlockID.iterator` 等 8 条指令） | 新建 `data/mappings/spigot_class_names.properties`（52 条）；`src/nexus/translate/TranslationEngine.java` [B] 类名链 mojmap miss 后接 Spigot 表 + owner 归一 | 真实 Dynmap 字节 × 真实 1.21.1 类路径 present / absent 双模式 ALL PASS，11 成员指令 + 9 new/checkcast 全改写 | 同名异指（Spigot `Fluid` = mojmap `FluidState`）未收冲突条目 → `IBlockData.u()` 返回类型 NSME 风险；表覆盖面扩展；表不在 dist（运行期三序装载） |
| SA-7.8 | dual_end 无 RCON 子命令验收段 | `scripts/dual_end_test_runner.sh` `[1-RCON]` 段 + `scripts/dual_end_judge.py` `rcon_evidence_scan` | `test_dual_judge.py` 60/60；合成 stage × judge 5 用例 34 断言；stub RCON 服务端 OK / 截断两路 | `HostCommandBridge` 只注册 bare literal（子命令形态必 SYNTAX，桥修复后 runner / judge 自动生效）；否定文案与 `RCON-SUMMARY` 升格 `scripts/gate_literals.py` 契约 |
| SA-7.9 | Botania `ArmorItem.<init>` 1.21.1 首参 `Holder<ArmorMaterial>` → 执行期 NSME（SA-6.1 REQUESTS #2） | `src/nexus/translate/TranslationEngine.java` [D] 内 `hostHolderFormDesc` + `toHolder` 包装 + 调用 desc 改写 + `recordHolder` 运行期 | 真实 1.21.1 classpath + 真实 Botania jar **36/36**（`ManasteelArmorItem` 真实构造，enchantmentValue 18/26 带出）；SA-6.1 31/31 + 7/7 回归 | `hostCallDesc` 一般化（`SoundEvents` 跨版描述符）；`invokeinterface csg.m_7364_` 接收者形态；升格树内自测须带 ITEM 注册表补丁模拟 |
| SA-7.10 | fat jar 根部影子 log4j-api 202 类遮蔽宿主（SA-6.6 REQUEST #3） | `scripts/build_fatjar.py` `is_excluded()` 排除 `org/apache/logging/log4j/**` 与其 ServiceLoader 描述符（fat / universal 共用） | 重建后 log4j 计数 0；纯净 JVM `--verify-gui` PASS；`java -jar` SelfTest ALL PASS | universal 已随 10:49Z 重建同步（入档实查 0）；`scripts/build.sh` [5/6] 拉新版后复核计数 |
| SA-7.11 | Mekanism `registerLayer` / `registerOverlays` / `registerRenderers` 三成员缺口 | `src/net/minecraft/client/model/geom/ModelLayerLocation.java` 真实签名；新建 `src/net/neoforged/neoforge/client/gui/VanillaGuiLayers.java`（26 常量）；`src/net/neoforged/neoforge/registries/DeferredRegister.java` 补 `createHolder` 钩子 | 32/32（baseline 4/8）；真实 `MekanismDeferredRegister.register` CCE 点通过 | `src/net/minecraft/core/registries/Registries.java` ResourceKey 常量 null + `src/net/minecraft/resources/ResourceKey.java` 缺 `createRegistryKey`（P1）；`CubeListBuilder.create()` NSME；`Component→FormattedText`（SA-7.1）；`DeferredRegister$Items` / `$Blocks` 缺 |
| SA-7.12 | 新 dist 混沌复跑无同判据差分工具 | 新建 `scripts/functional_delta.py`（tally 差分 + 逐槽迁移 + `--fold-loaded` + `--fail-on-regress`） | 全仓 47 个 verify.txt 解析通过；v8_0 vs results 折叠口径 +80.6% / raw −87.1% 假回归 | 复跑后 `--old results_pre_r7 --new results --fail-on-regress`；`results/round_4/` 无 verify.txt；门禁接入混沌脚本尾部 |
| SA-7.13 | 文档同步 Round 7（Round 6 成果） | `CHANGELOG.md` Round 6 完成段 + `docs/round6_rootfix_map.md` | `verify_docs --fix` missing=0 | R7-13-2 复测未执行；R7-13-5 `progress/INDEX.md` 未更新（v9.7 Round 6/7 共 31 份进度档未入 INDEX） |
| SA-7.14 | `verify_round` 否定文案仅英文白名单；`RCON-SUMMARY` 未消费 | `scripts/verify_round.py` 四层分类（17 条正则族 + 默认拒绝 `UNCLASSIFIED`）+ `INCOMPLETE` 语义 | `--selftest` 35/35；归档 round_1..16 + dual_end 只读复跑零变化 | `scripts/master_test_runner_v8.sh` [7/8] 看不到末行 `RCON-SUMMARY`；字面量升格契约；`[Plugin]` 正例边界 |
| SA-7.15 | 组件池 66 jar 不足以覆盖 Bukkit 家族 | 新建 `scripts/fetch_more_components.py`；`data/component_pool/manifest_supp.json` / `.csv`（59 条） | 池 **66 → 124**（新增 58，34 个含 plugin.yml）；`dual_end_plan.py --dry-run` 59/59 rc=0 | Vault / ProtocolLib 不在 Modrinth；floodgate 仅 fabric/neoforge 载体；部分插件最新版指向 MC 26.x；manifest 合并格式待指示 |
| SA-7.16 | `WorldGenLevel` 生成器偏差为 class；`LevelSimulatedRW` / `LevelTimeAccess` 缺 | `src/net/minecraft/world/level/WorldGenLevel.java` → `interface extends ServerLevelAccessor`；新建 `src/net/minecraft/world/level/LevelSimulatedRW.java` / `LevelTimeAccess.java`；`CommonLevelAccessor` / `LevelAccessor` 各 +1 token | 规定命令编译 EXIT=0；三态 BEFORE 9/7 → AFTER 29/1 + 13/0 → 级联 overlay 30/0 + 13/0 + 7/0 | 级联 4 token 由主代理集成落地：`src/net/minecraft/server/level/ServerLevel.java` +implements `WorldGenLevel`；`src/org/bukkit/craftbukkit/util/TransformerGeneratorAccess.java` / `TransformerLevelAccessor.java` / `BlockStateListPopulator.java` 改 `implements`；`docs/inheritance/inheritance-gaps.txt` 仍旧（生成器产物待重生成） |

## 3. 09:32Z 失败队列 7 槽 + Mekanism 客户端的 Round 7 推进

| 槽位 | Round 7 前阻塞（Round 6 入档口径） | Round 7 后状态（源码 + 冒烟级） | 下一缺口 |
|---|---|---|---|
| Botania | `ArmorItem.<init>` Holder 形态执行期 NSME | SA-7.9：`ManasteelArmorItem` 真实构造通过（36/36） | `SoundEvents` 跨版描述符族（`hostCallDesc` 一般化） |
| FarmersDelight（服务端） | `Registry.key()` / `m_123023_()` NSME | SA-7.5：两链 NSME 消失 | `BuiltInRegistries` 字段 null → `NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS` NSFE（1.21.1）/ Forge `DeferredRegister.create(ResourceKey,String)` NSME（1.20.1） |
| FarmersDelight（客户端） | `defineList` NSME 8（种子未预注入） | SA-7.6：NSME 0，影子被真实调用 | 同上服务端链（`Registry.key()` 已由 SA-7.5 消账） |
| IE | `ParallelDispatchEvent` 已补后的下一跳 | 本轮未直接涉及（SA-6.2 / SA-6.10 维持） | 以复测为准 |
| Jade | `BlockHitResult → HitResult` 等十项 | SA-7.1 落码入树（无存证） | Round 8 核验 SA-7.1（`HitResult` / `FormattedText` / `Component` / `LockCode` 等形态与 Jade 308 类加载） |
| EssentialsX | `ChatColor.MAGIC` NSFE | SA-7.4：`MAGIC` + `getByChar` 补齐，onEnable 推进至 151 命令注册后 | `Material.isTransparent()` NSME |
| GriefPrevention | `isBoolean` 已补（SA-6.3） | 本轮未涉及 | 以复测为准 |
| Dynmap | `RegistryBlockID.iterator()` 等 owner 泄漏 | SA-7.7：52 条类名表，泄漏指令全改写 | `Fluid` 同名异指 NSME 风险 / `MinecraftServer.getServer()`（客户端 jar 缺） |
| Mekanism（客户端） | `ModelEvent$RegisterGeometryLoaders` CNFE；整类路由 GAME | SA-7.2 + SA-7.3 + SA-7.11：订阅类解析、`init` 路由 MOD 并真实调用、三成员缺口消账 | `RandomSource` interface / `ClientPlayerNetworkEvent$LoggingOut` / `RenderLivingEvent$Pre,$Post` / `PlayerModel→HumanoidModel`（`init` 体内）；`Registries.*` null；`CubeListBuilder.create()` |

## 4. 对账

**R6-16-3 八项（Round 7 后）**：(a) `registerComponentType` 影子 → SA-7.6 经需求门控种子真实定义并被 mod 调用（消账）；(b) 客户端预注入 → SA-7.6 落地；(c)(d)(e)(f) → Round 6 已落地（维持）；(g) Jade 十项 → SA-7.1 落码入树待核验；(h) Mekanism 残余 → `ModelEvent` 两代 / 总线路由 / `ModelLayerLocation` / `VanillaGuiLayers` / `DeferredRegister.createHolder` 落地，`RegistryBuilder.defaultKey` / `LevelTickEvent$Post` / `Util.makeDescriptionId` / `ResourceKey.createRegistryKey` 四项仍开放，`ModContainer.getModInfo()` 树内已有（v9.6 Round 9 commit `a0cbc7e`）。

**R7-13 REQUESTS 五项**：R7-13-1 ✅ 集成 `--fix` + 红项归零；R7-13-2 ❌ dual_end / 混沌均未复测（混沌 10:53Z 预检失败）；R7-13-3 七项缺口中 (b)(g)/`ArmorItem` Holder/Spigot 类名表/逐处理器路由/`ChatColor.MAGIC` 均已落码，`ModContainer.getModInfo()` 行为口径待核；R7-13-4 验收四分项口径仍开放；R7-13-5 INDEX 仍开放。

## 5. Round 8 复测观察点（以 10:49Z dist 跑 dual_end 1.21.1 / 混沌时逐条核对）

1. FD 客户端槽：`NSME-BRIDGE-CLIENT-PREDEFINE: file=FarmersDelight-1.21.1-1.3.4.jar installed=2 learned=[...] bay=client-harness-farmersdelight`，`defineList` / `registerComponentType` NSME 归零（SA-7.6）。
2. FD 服务端槽：`NoSuchMethodError … Registry.key()` / `m_123023_()` 消失；若仍失败，预期在 `BuiltInRegistries` 字段 null 的 NPE 或 `NeoForgeRegistries.BIOME_MODIFIER_SERIALIZERS` NSFE（SA-7.5）。
3. Dynmap 服务端槽：`[TRANSLATE] CLASS net/minecraft/core/RegistryBlockID -> net.minecraft.core.IdMapper -> js (spigot-class-name chain: …)` 行出现，`RegistryBlockID` / `BlockAccessAir` / `BlockPosition` / `BiomeBase` NCDFE 消失；下一跳预期 `Fluid` 同名异指 NSME（SA-7.7）。
4. EssentialsX 服务端槽：`[BUKKIT]` 诊断尾段主因不再是 `ChatColor.MAGIC` NSFE / `getByChar` NSME，预期 `Material.isTransparent()` NSME（SA-7.4）。
5. Botania 服务端槽：`[VALUE_CONVERSION] holder-wrap … -> desc rewritten to (Ljm;Lcsf$a;Lcul$a;)V + nexus/bridge/ArmorMaterialBridge.toHolder` 与 `wrapped host record csg -> Holder jm` 行出现，`csf.<init>` NSME 消失（SA-7.9）。
6. Mekanism 客户端槽：`ForgeKernel: @EventBusSubscriber mekanism.client.ClientRegistration -> MOD bus (+6 handlers) + GAME bus (+11 handlers) … route=per-handler`，`FMLClientSetupEvent posted -> 1 handlers invoked (real dispatch)`；`ModelEvent$RegisterGeometryLoaders` CNFE 与 `MekanismDeferredRegister.register` CCE 消失（SA-7.2 / SA-7.3 / SA-7.11）。
7. runner 控制台：`RCON-PROBE: OK (rc=0 RCON-SUMMARY sent=N received=N -> rcon.log)`，modset 含 Bukkit 插件时 per-mod 行尾 `[EVIDENCE:rcon]` / `[UNVERIFIED:rcon]`，summary.json 出现 `rconEvidenceHosts` / `rconSessionFailedHosts`（SA-7.8）。
8. 混沌：复跑前先释放 `/tmp`（10:53Z `No space left on device`）；每轮 `rcon.log` 末行 `RCON-SUMMARY sent=N received=M`；`verify.txt` 若出现 `RCON-SESSION incomplete: …` 行即为会话不完整（不降级 FUNCTIONAL）；跑后 `python3 scripts/functional_delta.py --old results_pre_r7 --new results --fail-on-regress`（SA-7.12 / SA-7.14）。
9. fat / universal：`unzip -l dist/nexus-loader-fat.jar | grep -c org/apache/logging/log4j` 仍为 0（SA-7.10）。

## 6. 开放缺口清单（按归属文件，供 Round 8 派单）

| 归属 | 缺口 | 来源 |
|---|---|---|
| `src/org/bukkit/Material.java` | `isTransparent()` / `getData()` / `getId()` | R7-4-1 |
| `src/net/minecraft/core/registries/BuiltInRegistries.java` | 静态字段实例化为 `MappedRegistry`（mojmap 名与 SRG 名同实例，DefaultedRegistry 型按真实类型） | SA-7.5 REQUESTS #1 |
| `src/net/neoforged/neoforge/registries/NeoForgeRegistries.java` | 全字段面（`BIOME_MODIFIER_SERIALIZERS` 为 FD 卡点） | SA-7.5 REQUESTS #2 |
| `src/net/minecraftforge/registries/DeferredRegister.java` | `create(ResourceKey, String)` 重载 | SA-7.5 REQUESTS #3 |
| `src/net/minecraft/core/registries/Registries.java` / `src/net/minecraft/resources/ResourceKey.java` | ResourceKey 常量 null → `createRegistryKey` | SA-7.11 REQUESTS #1 |
| `src/net/minecraft/util/RandomSource.java` | class → interface（静态 `create()` 系列 + default） | SA-7.3 REQUESTS #1(a) |
| NeoForge 客户端事件桩 | `ClientPlayerNetworkEvent$LoggingOut` / `RenderLivingEvent$Pre,$Post` 缺；11 个事件桩补 `implements IModBusEvent` | SA-7.3 REQUESTS #1(b)(c) / #2 |
| `src/net/minecraft/client/model/HumanoidModel.java` / `PlayerModel.java` | 继承倒置（真实 `PlayerModel<T> extends HumanoidModel<T>`） | SA-7.3 REQUESTS #1(d) |
| `src/nexus/forge/ForgeEventBus.java` | 公开单方法静态订阅入口 | SA-7.3 REQUESTS #3 |
| `src/nexus/translate/TranslationEngine.java` | Spigot 命名空间模式（同名异指 `Fluid`）；`hostCallDesc` 一般化 | SA-7.7 REQUESTS #1 / SA-7.9 REQUESTS #2 |
| `src/nexus/bukkit/HostCommandBridge.java` | 注册别名与 `greedyString` 子节点（子命令形态到达 executor） | SA-7.8 REQUESTS #1 |
| `scripts/master_test_runner_v8.sh` / `scripts/gate_literals.py` | [7/8] `tail -1` 可见 `RCON-SUMMARY`；字面量升格契约 | SA-7.14 REQUESTS #1/#2 / SA-7.8 REQUESTS #3 |
| SA-7.1（重派） | Jade 十项落码的形态核验 + 308 类加载冒烟 + 进度档补交 | 本索引 §1 |
| `docs/inheritance/`（生成器产物） | `WorldGenLevel` / `ServerLevel` 条目随全量重生成同步 | SA-7.16 REQUESTS #5 |
| `progress/INDEX.md` | v9.7 Round 6/7 进度档入 INDEX | R7-13-5 |
