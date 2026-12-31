# T3-D：非 Forge 生态（NeoForge/Fabric/Quilt/Bukkit）失败基线分析

- 任务：非 Forge 生态失败基线提取、家族归类、继承链修复覆盖面预测
- 环境：`/home/z/my-project/nexus-baseline` @ `91df4a3`（本任务纯分析，未改任何 src/、tools/ 文件；未 commit/push；未跑游戏测试）
- 提取脚本：`/home/z/my-project/scripts/t3d_extract.py`（全部数据真实提取自 JSON 报告 + 源码树 + mappings）
- 机器可读输出：`results/dual_end/verify_constraints_nonforge.tsv`

## 任务日志

| 时间 (UTC) | 事项 |
|---|---|
| 2026-12-31 14:36 | 读 MAIN.md、双端报告结构、rounds 1-4 报告；确认数据源分裂（见"重要发现"） |
| 2026-12-31 14:36 | 编写并运行 `t3d_extract.py`；产出 44+9 非 Forge 失败/隔离槽行、约束对 TSV |
| 2026-12-31 14:36 | src/ 存在性核查（ICommonPacketListener/abu/akq/ModelBuilder/ConfigurationScreen/BukkitScheduler/Plugin/class_XXXX…） |
| 2026-12-31 14:36 | mappings 交叉解析（ProGuard + fabric tiny：dga=Blocks@1.21.1、dac=Blocks@24w06a、field_10369=Blocks.CALCITE、abu/aam/rf=ClientGamePacketListener） |
| 2026-12-31 14:36 | 发现 balm/carpet 错误家族随宿主漂移（1.21.1=VerifyError；旧宿主=NSME/NSFE），抽取器升级为 per-host 口径并重跑 |
| 2026-12-31 14:50 | 逐条断言复核报告事实（8 组 44 项全过，见文末"验证"）；成文 |

## 重要发现：非 Forge 失败不在 80 槽双端矩阵内（数据源更正）

**任务书指定主数据源（`results/dual_end/work/{5宿主}/nexus-report.json` 的 artifacts）中不存在任何非 Forge FAILED_DIAGNOSED**：

- 80 槽 = 5 宿主 × 16 槽，16 个模组在 5 宿主间完全相同（`modsetSource: quota:round_v4_01.json (前 16 槽)`）
- 生态分布（80 artifacts）：`forge` 70（55 FAILED_DIAGNOSED + 15 NEXUS_LOADED）+ `unknown` 10（全部 RECOGNIZED_ISOLATED，即 BTWMod4/MITE 两个 dropin）
- **NeoForge/Fabric/Quilt/Bukkit 槽 = 0**，因此"按生态分组的双端失败清单"为空集——这是双端矩阵选样（forge 失败重灾区）造成的，不是非 Forge 生态已全绿
- 佐证：`results/round_1..4/nexus-report.json`（2026-12-28 71-artifact 全语料单端矩阵，宿主 1.21.1/24w06a/1.16.5/1.18.2）中存在 neoforge 6 失败/轮、bukkit 5 失败/轮；round_5（host 1.20.4）仅剩 `net/` 残片无报告
- 本报告以 rounds 1-4 为非 Forge 失败基线（唯一真实数据源），并在下文同时给出两个数据源的口径

## 1. 分生态失败清单表

### 1.1 双端矩阵（dual_end work/*，任务书主数据源）——非 Forge 失败：无

| 生态 | 槽数 | FAILED_DIAGNOSED | 说明 |
|---|---|---|---|
| neoforge | 0 | 0 | 未入选 16 槽名单 |
| fabric | 0 | 0 | 未入选 |
| quilt | 0 | 0 | 未入选 |
| bukkit | 0 | 0 | 未入选 |
| unknown | 10（BTWMod4/MITE dropin ×5 宿主） | 0 | RECOGNIZED_ISOLATED（"no entrypoint"，非崩溃型） |

### 1.2 全语料矩阵（rounds 1-4，71 artifacts × 4 宿主）——非 Forge 真实失败基线

**NeoForge（6 文件 × 4 宿主 = 24 槽行 FAILED_DIAGNOSED；家族随宿主漂移）**

| mod 文件 | modId | 目标MC | 家族（按宿主） | 错误前 3 行（节选） | 涉及桩类（src/ 存在性） |
|---|---|---|---|---|---|
| balm-neoforge-1.21.1-21.0.68.jar | balm | 1.21.1 | 1.21.1=**VerifyError**；24w06a/1.16.5/1.18.2=**NSME** | ①1.21.1: ITE→VerifyError @ `NeoForgeBalmNetworking.isMessageSupportedByServer(Laaj;)Z @21`：`abu`(=ClientGamePacketListener@1.21.1) not assignable to `ICommonPacketListener`；②其余 3 宿主: `NoSuchMethodError: 'ajh ajh.fromNamespaceAndPath(String,String)'`（`NeoForgeBalm.<clinit>:39`；ajh/vk/yt=ResourceLocation 各宿主 obf） | `ICommonPacketListener.java` **缺失**；`fromNamespaceAndPath` 在旧宿主真实类上**不存在**（1.20.5+ API），src 桩 `ResourceLocation.java` 反而有 |
| waystones-neoforge-1.21.1-21.1.48.jar | waystones | 1.21.1 | 全 4 宿主 **VerifyError**（位点随宿主漂移） | ①1.21.1/24w06a/1.18.2: 同 balm ①（值类型 abu/aam/rf=ClientGamePacketListener 各宿主 obf）；②1.16.5: `Holder$Reference` not assignable to `Holder`（`NeoForgeBalmWorldGen.lambda$modifyBiome$1 @9`，与 forge 侧 balm/waystones 同构） | 同上 + `Holder.java`(interface)/`Holder$Reference.java`(class) 存在但**无 extends/implements** |
| create-1.21.1-6.0.10.jar | create | ?（1.21.1） | **VerifyError** | Bad type on operand stack; Location: `CreateRegistrate.lambda$paletteStoneBlock$7 @34 invokevirtual`; `ModelBuilder` not assignable to `ModelFile` | `ModelBuilder.java` 存在（空类，**无 extends**）；`ModelFile.java` 存在 |
| Mekanism-1.21.1-10.7.20.86.jar | mekanism | 1.21.1 | **NSME**(ITE 包裹) | ITE→`NoSuchMethodError: 'void net.neoforged.neoforge.client.gui.ConfigurationScreen.<init>(net.neoforged.fml.ModContainer, net.minecraft.client.gui.screens.Screen)'`（MekanismClient.java:35） | `ConfigurationScreen.java` 存在但**只有 `(Screen,IConfigSpec)` 构造器，缺 `(ModContainer,Screen)` 重载** |
| supplementaries-1.21.1-4.1.9-neoforge.jar | supplementaries | 1.21.1 | **ICCE** | `IncompatibleClassChangeError: Expected static method 'DeferredRegister net.neoforged.neoforge.registries.DeferredRegister.create(akq, java.lang.String)'` | `DeferredRegister.java` 存在；`create` 存在但**为实例方法，真实 NeoForge API 是 static** |
| create-aeronautics-bundled-1.21.1-1.3.3.jar | aeronautics_bundled | ? | NO_ENTRYPOINT | `no @Mod annotated class found (mods.toml parsed, but no entry class)`；classes=0（纯 bundled jar） | 无（元数据问题，非类链接问题） |

**Bukkit（5 文件 × 4 宿主 = 20 槽行 FAILED_DIAGNOSED）**

| mod 文件 | modId | 声明MC | 家族 | 错误前 3 行 | 涉及桩类 |
|---|---|---|---|---|---|
| CoreProtect-CE-25.0.jar | CoreProtect | 1.16 | **VerifyError**（无 Reason 细节，4/4 宿主） | Bad type on operand stack; `VersionCheckService.performVersionChecks(:76)`; `PluginInitializationService.initializePlugin(:53)`; `CoreProtect.onEnable(:47)`←`PluginBase.setEnabled(:36)` | 宿主侧 `org.bukkit.*`/`VersionCheckService` 内未记录约束对（日志截断） |
| worldedit-bukkit-7.2.20.jar | WorldEdit | 1.13 | 1.21.1/1.16.5/1.18.2=**VerifyError**（无 Reason 细节）；24w06a=**EIIE(IllegalStateException)** | VerifyError: Bad type on operand stack; `BukkitServerInterface.<init>(:70)`; `WorldEditPlugin.onLoad(:136)`←`BukkitKernel.loadPlugin(:107)`；24w06a: `ExceptionInInitializerError←IllegalStateException(空消息) @ WorldEditPlugin.<clinit>(:112)` | 同上（无 Reason 行，需 T3-N 运行时证据提取器补） |
| worldedit-bukkit-7.3.10-beta-01.jar | WorldEdit | 1.2 | 同上 | 同上，`:71`/`:135`；24w06a 同为 EIIE @ `<clinit>(:111)` | 同上 |
| LuckPerms-Bukkit-5.5.95.jar | LuckPerms | 1.13 | **NSME** | `NoSuchMethodError: 'int org.bukkit.scheduler.BukkitScheduler.scheduleSyncDelayedTask(org.bukkit.plugin.Plugin, java.lang.Runnable)'`; `BukkitSchedulerAdapter.lambda$new$0(:40)`; `executeSync(:44)` | `BukkitScheduler.java` 存在（接口）但**缺 `scheduleSyncDelayedTask(Plugin,Runnable):int`**（现只有 runTask 系列） |
| slimefun-united-4.10-alpha.jar | Slimefun | 1.19 | **NSME**(ITE 包裹) | ITE→`NoSuchMethodError: 'java.util.logging.Logger org.bukkit.plugin.Plugin.getLogger()'`（dough Config.:51） | `PluginBase.getLogger()` 存在（**public final 实例方法**）；`Plugin.java` 接口**未声明 `getLogger()`**→invokeinterface 对接口调用失败 |

**Fabric（0 FAILED_DIAGNOSED；1 host 特异 ISOLATED_PROBED VerifyError）**

| mod 文件 | 生态 | 家族 | 槽 | 详情 |
|---|---|---|---|---|
| c2me-fabric-mc1.20.1-0.2.0+alpha.11.18.jar | fabric | **VerifyError** | 仅 1.16.5 宿主（其余 3 宿主 NEXUS_LOADED） | `C2MEMod.lambda$consistencyTest$0 @14 invokespecial`; `net/minecraft/class_6575` not assignable to `net/minecraft/class_5819`（=RandomSource）；c2me 目标 1.20.1，跑 1.16.5 跨版本位 |
| fabric-carpet-1.20-1.4.112+v230608.jar | fabric | 1.21.1/24w06a=**NSFE**(EIIE 包裹)+VerifyError；1.16.5/1.18.2=**VerifyError** 直爆 | 全 4 宿主（ISOLATED_PROBED） | ①1.21.1 首爆 `NoSuchFieldError: Class dga does not have member field 'dfy field_10369'`（dga=Blocks@1.21.1；CarpetSettings.:58）；24w06a 为 `Class dac…'daa field_10369'`（dac=Blocks@24w06a）；②1.16.5/1.18.2 首爆 VerifyError `SettingsManager.registerCommand @6`：值类型 `class_5455$class_6890`（1.16.5）/`hc$a`（1.18.2 宿主 obf RegistryWrapper）not assignable to `class_7225$class_7874`；③1.21.1/24w06a 二次错误同为 ② |
| fixture-autocontent.jar | fabric | other（断言失败） | 全 4 宿主 | `AUTO-CONTENT-INJECT-FAILED for cherry_log`——含 1.21.1/24w06a 等原生就有 cherry_log 的宿主也失败 → autocontent 注册表注入链路本身缺陷，非版本差异，非类链接问题 |

**Quilt：0 失败**（`qfapi-7.7.0_qsl-6.3.0_fapi-0.92.2_mc-1.20.1.jar` 4 宿主全部 RECOGNIZED_ISOLATED——"no entrypoint in metadata"，quilt.mod.json 的 quilt_loader 入口未被解析，属隔离而非崩溃）

**unknown（双端 dropin）：BTWMod4/MITE 在双端与 rounds 均 RECOGNIZED_ISOLATED，无崩溃型失败。**

## 2. VerifyError 约束对（value → expected，按宿主）

机器可读版：`results/dual_end/verify_constraints_nonforge.tsv`（12 行，value_type\texpected_type\tmod\thost\tecosystem，per-host 口径；11 个唯一 (value,expected,host) 组合——abu→ICPL@1.21.1 因 balm/waystones 双 mod 重复一行）

| value_type | expected_type | mod | 宿主 | 生态 | 备注 |
|---|---|---|---|---|---|
| `abu`（=ClientGamePacketListener@1.21.1） | `net/neoforged/neoforge/common/extensions/ICommonPacketListener` | balm-neoforge / waystones-neoforge | 1.21.1 | neoforge | ICommonPacketListener 桩缺失；abu 是宿主真实类（类加载链上重映射后的宿主侧类型） |
| `aam`（=ClientGamePacketListener@24w06a） | 同上 | waystones-neoforge | 24w06a | neoforge | 同上 |
| `rf`（=ClientGamePacketListener@1.18.2） | 同上 | waystones-neoforge | 1.18.2 | neoforge | 同上 |
| `net/minecraft/core/Holder$Reference` | `net/minecraft/core/Holder` | waystones-neoforge | 1.16.5 | neoforge | 与 forge 侧 balm/waystones 完全同构（NeoForgeBalmWorldGen.lambda$modifyBiome$1）；桩 Holder=interface、Holder$Reference=class 且无 implements |
| `net/neoforged/neoforge/client/model/generators/ModelBuilder` | `net/neoforged/neoforge/client/model/generators/ModelFile` | create-1.21.1 | 4/4 宿主 | neoforge | 真实 NeoForge 中 `ModelBuilder<T> extends ModelFile`；桩无继承链 |
| `net/minecraft/class_6575`（ChunkGenerator 1.20 期） | `net/minecraft/class_5819`（RandomSource 手写桥接桩） | c2me-fabric | 仅 1.16.5 | fabric | 跨版本 mod（目标 1.20.1 跑 1.16.5）；class_6575 桩无 extends |
| `net/minecraft/class_5455$class_6890`（RegistryWrapper.Impl） | `net/minecraft/class_7225$class_7874`（CommandRegistryAccess） | fabric-carpet-1.20 | 1.16.5 | fabric | 真实层次 `class_7225$class_7874 extends class_5455$class_6890`；两桩独立且形态不一致（iface vs class） |
| `hc$a`（=RegistryWrapper$Impl@1.18.2 宿主 obf） | `net/minecraft/class_7225$class_7874` | fabric-carpet-1.20 | 1.18.2 | fabric | 同上；值类型已重映射为宿主 obf，期望类型仍是 intermediary 桩（混合状态） |
| （carpet@1.21.1/24w06a 的二次 VerifyError 与上述 ②同构） | | | | | |
| （CoreProtect / WorldEdit×2）**约束对未记录** | — | bukkit | 4/4 宿主各 | bukkit | BukkitKernel 捕获路径无 Exception Details（Reason/Location 截断），需 T3-N 运行时证据提取器补全 |

## 3. NCNFE / NSME / NSFE / ICCE 明细与 src/ 核查

### 3.1 NCNFE（非 Forge 面仅 carpet 复合案例）
- carpet：`ExceptionInInitializerError → NoSuchFieldError`（见 3.3）+ 后续 `NoClassDefFoundError: Could not initialize class carpet.CarpetSettings`（clinit 二次访问，**非缺类**）→ 无真实缺类 FQCN。

### 3.2 NSME（5 桩点；balm 为宿主 API 跨版本缺口）
| owner.method(desc) | mod | src/ owner 存在 | 桩方法存在 | 结论 |
|---|---|---|---|---|
| `org.bukkit.scheduler.BukkitScheduler.scheduleSyncDelayedTask(Plugin,Runnable):int` | LuckPerms | ✅ `src/org/bukkit/scheduler/BukkitScheduler.java` | ❌ 无（接口只有 runTask* 家族返回 BukkitTask） | 语义缺口：需补 int 返回 taskId 的同步调度族 |
| `org.bukkit.plugin.Plugin.getLogger():Logger` | slimefun | ✅ `Plugin.java` / ✅ `PluginBase.java`（有实现） | ❌ 接口 `Plugin` 未声明（invokeinterface 解析失败） | 接口面缺口：PluginBase 有但 Plugin 无 → 接口必须声明 |
| `net.neoforged.neoforge.client.gui.ConfigurationScreen.<init>(ModContainer,Screen)` | Mekanism（全 4 宿主） | ✅ | ❌ 仅有 `(Screen,IConfigSpec)` 重载 | 构造器重载缺口（v6 补全时只按单一调用形态生成） |
| `vk/yt/ajh .fromNamespaceAndPath(String,String)`（vk=ResourceLocation@1.16.5，yt@1.18.2，ajh@24w06a） | balm-neoforge（3/4 宿主） | ✅ src 桩 `ResourceLocation.java` 有该方法 | — 但接收方是**宿主真实类**：旧宿主 ResourceLocation 无此静态工厂（1.20.5+ API，mappings 实证 1.16.5/1.18.2/24w06a 均无，1.21.1 有→a） | 跨版本宿主 API 缺口：宿主类胜出桩，需适配器（`vk.fromNamespaceAndPath` → `new vk(ns,path)`）或宿主侧方法注入 |

### 3.3 NSFE（carpet，仅 1.21.1/24w06a 宿主首爆）
- 1.21.1: `Class dga does not have member field 'dfy field_10369'`（CarpetSettings.:58）；24w06a: `Class dac … 'daa field_10369'`
- 字节码实证（解包 `data/components/fabric-carpet-1.20-1.4.112+v230608.jar` 的 `carpet/CarpetSettings.class` 常量池）：原始引用为 **`net/minecraft/class_2246.field_10369`**（=Blocks.CALCITE，intermediary，Fieldref #582）
- mappings 实证：owner `dga`/`dac` = **Blocks**（1.21.1/24w06a 宿主 obf，重映射✓）；`field_10369` = **Blocks.CALCITE**（1.20.4 tiny `cws/kN`）；宿主运行时真实字段名 = `qN`（CALCITE@1.21.1/24w06a）
- 运行时查找名字面串 `'dfy field_10369'` 是**非法拼接态**（既非 intermediary `field_10369` 也非宿主 obf `qN`）→ intermediary→host 字段名归一化步骤失败/短路产物；`dac` 宿主对应串 `'daa field_10369'`（daa=Block@24w06a，同样拼接到错误目标名）
- src/ 侧 `class_2246.java`（intermediary Blocks 桩）存在且**有** `field_10369`（static class_2248）——失败发生在宿主类替换桩之后，桩本身不背锅

### 3.4 ICCE（supplementaries）
- `Expected static method 'DeferredRegister.create(akq, java.lang.String)'`
- src/ `net/neoforged/neoforge/registries/DeferredRegister.java` 的 `create(Registry,String)` 与 `create(ResourceKey,String)` 均为**实例方法**（StubGenerator 按 invokespecial/virtual 调用形态生成）；真实 NeoForge API 是 **static**（mod 以 invokestatic 调用）→ ICCE
- `akq`（mod 侧 obf Registry）未在 src/ 存在（host 命名空间，正常，宿主提供）

## 4. Fabric intermediary 域（class_XXXX）专项核查

- `src/net/minecraft/` 下 `class_*.java` 桩 **1024 个**（含嵌套 `$` 形态）
- 涉事类核查：
  - `class_5819`（RandomSource）：✅ 存在，**手写桥接桩**（abstract class + method_32750()/method_43047/method_33190，v4 轮 NCNFE 后兜底）
  - `class_6575`：✅ 存在（AUTO-GENERATED，空壳：仅 2 个构造器）——**无 extends class_5819** → c2me@1.16.5 VerifyError 直接成因
  - `class_5455$class_6890`：✅ 存在（interface，default method_30530）；`class_7225$class_7874`：✅ 存在（class，method_46759）——**互相独立、形态不一致（iface vs class）、无 extends** → carpet VerifyError 直接成因
  - `class_7699`（carpet 二次约束 stack[1]）：✅ 存在（空类）
  - `class_2246`（Blocks）+ `field_10369`：✅ 桩存在含字段（见 3.3）
- **Fabric 生态失败极少的结构性原因**：fabric 槽每轮 28 个（71-artifact 矩阵中最大生态），16-17 个 NEXUS_LOADED（onInitialize OK）/轮，失败集中在 (a) 跨版本 mod（c2me 1.20.1 跑 1.16.5）；(b) 无 entrypoint 元数据的（8 个/轮 RECOGNIZED_ISOLATED：sodium×2/starlight/ferritecore×2/lazydfu/dynamic-fps/entityculling）；(c) carpet 这种深引用规则系统。fabric 主链（TinyRemapper intermediary→host）工作正常。
- QSL（quilt）：`src/org/quiltmc/{loader,qsl}` 桩存在；quilt 槽无失败、无加载（RECOGNIZED_ISOLATED）——入口解析未覆盖 quilt.mod.json 的 `quilt_loader.entrypoints`（隔离原因，非崩溃）。

## 5. 继承链修复（T3-A superRefs/forcedInterface）覆盖面预测

| 失败项 | 家族 | 覆盖预测 | 理由 |
|---|---|---|---|
| create-1.21.1 `ModelBuilder→ModelFile` | VerifyError | **直接覆盖** | 纯桩域内 extends 缺失；语料（144 jar）内 Create/NeoForge 侧引用足以推出 `ModelBuilder extends ModelFile`；T3-A 从宿主 jar/语料类层次 emit extends 即解决 |
| waystones-neoforge@1.16.5 `Holder$Reference→Holder` | VerifyError | **直接覆盖** | 与 forge 侧 balm/waystones 同构（MAIN.md 已列为 T3-A 主靶）；两桩在 src/，只需 emit extends/implements（注意形态：Holder=interface、Holder$Reference=class → implements） |
| balm/waystones `abu/aam/rf→ICommonPacketListener`（1.21.1/24w06a/1.18.2） | VerifyError | **部分覆盖** | 需两件事：(1) 补生成 `ICommonPacketListener` 接口桩（类不存在，T3-A 的 classNeeds 链式求解会在约束传播时引入该类型并生成接口形态）；(2) 值类型是宿主真实 ClientGamePacketListener（各宿主 obf），其实现关系由宿主保证，若约束只到桩域则 VerifyError 消除。继承链注入解决 (1)；(2) 需约束不上推到宿主类（或上推后由宿主类层次自然满足） |
| carpet `class_5455$class_6890→class_7225$class_7874` / `hc$a→class_7225$class_7874` | VerifyError | **直接覆盖（含形态修正）** | 两桩都在 src/net/minecraft/；真实层次 `class_7225$class_7874 extends class_5455$class_6890`（RegistryWrapper.Impl 继承）。T3-A 需注意**形态一致性**：现桩一个 interface 一个 class，emit extends 前必须统一（class extends class；或 forcedInterface 双向），MAIN.md 已列此风险。1.18.2 的 `hc$a` 值类型为宿主 obf（RegistryWrapper$Impl），继承链注入后仍需宿主类满足关系（宿主真实层次满足） |
| c2me `class_6575→class_5819` | VerifyError | **直接覆盖但语义存疑** | class_6575 桩 emit `extends class_5819` 即过校验；但 class_5819 是手写行为桩（abstract + typedDefault），跨版本（1.20.1 mod 跑 1.16.5 宿主）运行时语义仍靠 remap 链。校验面 100% 可修 |
| balm-neoforge `vk/yt/ajh.fromNamespaceAndPath`（24w06a/1.16.5/1.18.2） | NSME | **不覆盖** | 宿主真实类 ResourceLocation 缺 1.20.5+ API（mappings 实证仅 1.21.1 有→a）；继承链/桩面均无法给宿主类深方法。需适配器（`vk.fromNamespaceAndPath(a,b)` → `new vk(a,b)`）或宿主侧 bridge 注入 |
| Mekanism `ConfigurationScreen.<init>(ModContainer,Screen)` | NSME | **不覆盖** | 构造器**签名重载**缺失，非继承链问题；T3-A 的方法冲突消解只处理链上已有方法的覆盖/桥接，不会无中生有新重载。需语料扩充（Mekanism 1.21.1 调用形态）或行为化补写 |
| LuckPerms `scheduleSyncDelayedTask` | NSME | **不覆盖** | BukkitScheduler 接口方法缺口，与继承链无关（语义：返回 int taskId）。需在 `src/org/bukkit/scheduler/BukkitScheduler.java` 补 `int scheduleSyncDelayedTask(Plugin,Runnable)`、`scheduleSyncDelayedTask(Plugin,Runnable,long)`（真实 Bukkit API 族） |
| slimefun `Plugin.getLogger()` | NSME | **不覆盖**（但 5 分钟可修） | PluginBase 已有实现，**只需在接口 `Plugin` 声明 `java.util.logging.Logger getLogger();`**——invokeinterface 解析按接口面找方法。属接口面遗漏，非继承链 |
| supplementaries `DeferredRegister.create` ICCE | ICCE | **不覆盖**（独立类：方法 static 化） | 需把 `DeferredRegister.create(...)` 从实例方法改 static（真实 NeoForge API）。注意 forge 侧同名类 `net.minecraftforge.registries.DeferredRegister.create` 真实也是 static——若统一修正需双生态回归（Clumps-forge 等已过槽不能爆） |
| carpet@1.21.1/24w06a `dga/dac` NSFE | NSFE | **不覆盖** | 重映射链产物缺陷（owner 已 obf 化、字段名为非法拼接串），继承链无关。需修 intermediary→host 字段名归一化（映射应用顺序/字段名表） |
| CoreProtect / WorldEdit×2 VerifyError（1.21.1/1.16.5/1.18.2） | VerifyError | **待定（证据不足）** | 诊断无 Reason/Location 细节，约束对未知。若同为桩域 extends 缺失（如 Bukkit API 类层次 Server/World/Block），T3-A 直接覆盖；若是 Bukkit 内部类接口形态不一致，部分覆盖。**需 T3-N 运行时证据提取器先补全约束对** |
| WorldEdit@24w06a EIIE（IllegalStateException in clinit:112） | other | **不覆盖** | 24w06a 特异：`WorldEditPlugin.<clinit>` 抛 IllegalStateException（非类链接家族），需单独看 clinit 逻辑（宿主环境探测失败） |
| create-aeronautics NO_ENTRYPOINT | 元数据 | **不覆盖** | bundled jar 0 类，mods.toml 无入口类；需打包/入口识别规则（jar-in-jar bundle 解包） |
| fixture-autocontent cherry_log | other | **不覆盖（独立缺陷）** | 全 4 宿主（含原生有 cherry_log 的 1.21.1/24w06a）都报注入失败 → autocontent 注册表注入链路缺陷，与继承链无关 |

## 6. 不覆盖项独立修复建议（具体到类与方法）

1. **`src/org/bukkit/plugin/Plugin.java`**：接口补声明 `java.util.logging.Logger getLogger();`（PluginBase 已有 public final 实现，接口补声明即消除 slimefun NSME）。
2. **`src/org/bukkit/scheduler/BukkitScheduler.java`**：补 4 个真实 API 方法——`int scheduleSyncDelayedTask(Plugin,Runnable)`、`int scheduleSyncDelayedTask(Plugin,Runnable,long)`、`int scheduleSyncDelayedTaskAsynchronously(Plugin,Runnable)`、`int scheduleSyncDelayedTaskAsynchronously(Plugin,Runnable,long)`（LuckPerms 只用到第一个；返回 int taskId）。
3. **`src/net/neoforged/neoforge/client/gui/ConfigurationScreen.java`**：补构造器重载 `ConfigurationScreen(net.neoforged.fml.ModContainer, net.minecraft.client.gui.screens.Screen)`（Mekanism 1.21.1 MekanismClient.:35 的真实调用形态）。
4. **`src/net/neoforged/neoforge/registries/DeferredRegister.java`**：`create(net.minecraft.core.Registry,java.lang.String)` 与 `create(net.minecraft.resources.ResourceKey,java.lang.String)` 改 **static**（对齐真实 NeoForge API；同法核查 forge 侧 `net.minecraftforge.registries.DeferredRegister.create` 是否同为 static 需一并修，回归 Clumps-forge-1.20.1 已过槽）。
5. **新增 `src/net/neoforged/neoforge/common/extensions/ICommonPacketListener.java`** 接口桩（balm/waystones 链必经；T3-A 链式求解应自动引入，若未覆盖则手工：interface 形态，成员按语料引用面生成）。
6. **balm 跨版本宿主 API 适配器**（`NeoForgeBalm.<clinit>:39` 的 `ResourceLocation.fromNamespaceAndPath(String,String)`）：宿主类不可深改，重映射阶段需将 `<1.20.5 宿主` 上该 invokestatic 适配为构造器调用 `new ResourceLocation(ns,path)`（或 NxAdapters 生成静态桥）。
7. **carpet 字段重映射归一化**（NSFE）：链式重映射（intermediary→host）输出中，owner 已转 obf（dga/dac=Blocks）而字段名残留非法拼接串 `'dfy field_10369'`——排查 NamespaceRemapper/TranslationSession 的字段名映射（1.20 tiny `field_10369→kN` + 1.21.1 ProGuard `CALCITE→qN`）应用顺序，保证 owner/name 同步归一。
8. **T3-N（运行时证据提取器）优先级建议**：对 `BukkitKernel.loadPlugin` 路径的 VerifyError 增加 Exception Details（Reason/Location/locals/stack）透传——当前 CoreProtect×4 + WorldEdit×6 槽无约束对，无法判定覆盖面；另查 WorldEdit@24w06a `WorldEditPlugin.<clinit>:112` IllegalStateException 的触发条件。
9. **autocontent 注入链路**：`fixture-autocontent` 全 4 宿主（含原生有 cherry_log 的）注入失败，需独立排查（与类链接无关）。

## 7. 双端矩阵补样建议（下一步）

80 槽双端若要成为非 Forge 回归门面，需把 16 槽名单扩到包含：balm-neoforge、create-1.21.1、supplementaries-neoforge、Mekanism-1.21.1（neoforge 面）+ CoreProtect、worldedit-bukkit、LuckPerms、slimefun（bukkit 面）+ c2me/carpet（fabric 深 linkage 面）；否则继承链修复后非 Forge 面无对照数据。modsetSource `quota:round_v4_01.json (前 16 槽)` 恰好截掉了全部非 Forge 槽。

## 结论（TL;DR）

- 双端 80 槽内非 Forge 失败 = **0**（选样偏差）；真实非 Forge 失败基线在 rounds 1-4：**NeoForge 6 文件 / Bukkit 5 文件 / Fabric 2 文件（c2me host 特异 + carpet 全宿主隔离态）/ Quilt 0**
- 家族分布（53 槽行 = 44 FAILED_DIAGNOSED + 9 ISOLATED_PROBED，按首要错误归类）：VerifyError 22、NSME 15、ICCE 4、NO_ENTRYPOINT 4、NSFE 2（carpet@1.21.1/24w06a 首爆，伴随 NCNFE 复合二次）、other 6（fixture-autocontent 4 + WorldEdit@24w06a EIIE 2）
- 继承链修复（T3-A）对非 Forge 面预测：**直接覆盖 4 项（create-1.21.1、waystones@1.16.5 Holder、carpet-VerifyError、c2me）、部分覆盖 1 项（balm/waystones ICommonPacketListener，依赖缺失接口桩生成）、待定 2 项（CoreProtect/WorldEdit VerifyError 无约束对）、不覆盖 7 项（balm fromNamespaceAndPath NSME、Mekanism NSME、LuckPerms NSME、slimefun NSME、supplementaries ICCE、carpet NSFE、WorldEdit@24w06a EIIE）+ 元数据/夹具 2 项**

## 验证（本报告全部事实断言的机器复核）

以下断言组由 `python3` 逐条复核通过（复核脚本内容见会话记录，关键项）：
1. 双端 5 宿主 ×16 artifacts：`(forge,FAILED_DIAGNOSED)=55、(forge,NEXUS_LOADED)=15、(unknown,RECOGNIZED_ISOLATED)=10`，非 Forge FAILED=0
2. rounds 1-4 每轮非 Forge 失败：`neoforge=6、bukkit=5、fabric=0`（FAILED_DIAGNOSED 口径）
3. TSV `results/dual_end/verify_constraints_nonforge.tsv`：表头 + 12 行约束对（per-host；11 唯一组合，含 ModelBuilder→ModelFile×4 宿主）
4. src/ 存在性 17 项全对（ICommonPacketListener 缺失、abu/akq 缺失、ModelBuilder/ModelFile/ConfigurationScreen/DeferredRegister/BukkitScheduler/Plugin/PluginBase/class_* 存在、quiltmc 桩在）
5. 方法缺口 4 项全对（BukkitScheduler 无 scheduleSyncDelayedTask；Plugin 接口无 getLogger 但 PluginBase 有 public final 实现；ConfigurationScreen 无 (ModContainer,Screen) 重载；DeferredRegister.create 为实例方法非 static）
6. mappings 断言全对（abu=Pack@1.16.5；dga=Blocks@1.21.1 且 CALCITE→qN；dac=Blocks@24w06a；field_10369=Blocks.CALCITE（1.20.4 tiny cws/kN）；class_5819 在 1.18.2 tiny=cun；fromNamespaceAndPath 仅 1.21.1 有（→a），1.16.5/1.18.2/24w06a ResourceLocation 无）
7. `src/net/minecraft/class_*.java` = 1024 个
8. carpet 全链路字节级实证（carpet jar 常量池 Fieldref = `net/minecraft/class_2246.field_10369`；round_1/round_2 run.out 含 NSFE 与二次 VerifyError 原文；round_3/round_4 仅 VerifyError）；WorldEdit@24w06a 两 jar 分别在 `<clinit>(:112/:111)` 抛 IllegalStateException（空消息）
