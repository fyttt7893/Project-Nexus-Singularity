# Round 8 Agent 6 (SA-8.6) — R8-6 VerifyError/ITE 翻译桥（B 簇 4 槽）

- Task ID: R8-6（dispatch_plan §2 行 6）· Agent: SA-8.6
- 启动 2027-01-01 15:2x UTC / 收工 15:58 UTC · STATUS: DONE（实施+伪场景验证+编译验证全过）

## 0. B 簇 4 槽 javap 定形（data/component_pool 实 jar + results/round_{1,11,12} 实栈）

| 槽 | 实栈签名 | javap 定形（真实字节级证据） |
|---|---|---|
| Mekanism-1.20.1 | `VerifyError: Bad return type` `lambda$commonSetup$4(JsonObject)Lcs; @3 areturn`：FullCanteenItemPredicate !-> cs | jar 为 mojmap 编译：`CustomItemPredicate extends ItemPredicate`（非 final 面）、`lambda$commonSetup$4 = getstatic INSTANCE; areturn`（b205 10b0）；宿主 1.20.4/24w06a/1.21.1 的 ItemPredicate=final record（R6-9 勘验）→ 重映射后 define ICCE → FinalSuperclassBreaker 降级超类 Object → 链断，areturn 断言失败 |
| TConstruct-1.16.5 | 同上 `lambda$missingFluids$2(String)Lepd/eim; @146 areturn`：ForgeFlowingFluid !-> epd/eim | 短名 epd/eim=宿主 obf FlowingFluid（1.16.5/24w06a）；ForgeFlowingFluid=parent-first 内核桩（mojmap 桩链）→ 命名空间分裂（桩链类 ≠ 宿主类），与 final 无关 |
| Mekanism-1.21.1 | `ITE→BootstrapMethodError→LambdaConversionException: IConfigScreenFactory is not an interface` | `MekanismClient.<init>(ModContainer)`：`ldc IConfigScreenFactory; indy createScreen:()LIConfigScreenFactory;` → `ModContainer.registerExtensionPoint(Class, IExtensionPoint)V`（桩缺员）。BootstrapMethods #243：SAM=`createScreen(ModContainer, Screen)Screen`；impl=REF_newInvokeSpecial `ConfigurationScreen.<init>(ModContainer, Screen)V`（隐式返回型必须可赋值 Screen——旧桩不 extends）。balm/Jade 同面 |
| balm-neoforge-1.21.1 | `VerifyError: Bad type on operand stack` `NeoForgeBalm.<init> @162 invokevirtual`：BlockCapability !-> BaseCapability | @161 `addExistingType(RL, BaseCapability)` 实参=`Capabilities$ItemHandler.BLOCK:BlockCapability`——旧桩学习态 **BaseCapability extends BlockCapability 方向反读**（真实 NeoForge：Block extends Base）。成员面：balm 用 `BlockCapability.create(RL,Class,Class)`/`BaseCapability.typeClass/contextClass`；Mekanism-1.21.1 用 `BlockCapability.name()` |

附带（任务括号内 ModelBuilder 链，create-1.21.1=R8-5 槽）：`CreateRegistrate.lambda$paletteStoneBlock$7 @31 cubeAll→ModelBuilder` 传 @34 `simpleBlock(Block, ModelFile)` 实参位——旧桩 neoforge `ModelBuilder extends BlockModelBuilder` 方向反读（真实：ModelFile←ModelBuilder←{Block,Item}ModelBuilder）。

## 1. 实施交付（名下 src/nexus/load/CastShim.java + 涉及桩）

**① lambda 返回桥（引擎面）**
- `CastShim.bridgeLambdaReturns(className, bytes)`（名下文件新增）：`lambda$*` 合成方法的 areturn 前插 `checkcast <方法声明返回型>`；候选=ACC_SYNTHETIC + 对象返回型 + 跨版本命名空间（宿主 obf 短名 / net.minecraft mojmap / neoforge / minecraftforge）。**关键接线事实**：该 VE 家族延迟到 `Class.forName` 链接期（ForgeKernel.loadMod L137）才抛出，defineClass 期 catch 内旧 CastShim.apply 重试永不触发——故必须 define 前主动补桥。语义：合法代码恒无操作（checkcast 声明返回型免费通过）；断链路径降级真实 CCE（装载优先，NEXUS_LOADED）。
- `NexusClassLoader.defineThroughPipeline`：翻译（含 R8-4 HostFieldBridge）后、defineClass 前接线。

**② 继承链形态定形（桩面，全部真实 NeoForge 形态 + javap 成员面）**
- `BlockCapability extends BaseCapability` + `create(RL,Class,Class)` 静态（补员）。
- `BaseCapability`：去除反向 extends；保留 typeClass/contextClass，补 `name()`（真实声明位=基类）。
- `IConfigScreenFactory`：class→**interface** + SAM `createScreen(ModContainer, Screen)Screen` + `extends IExtensionPoint`（balm 实参位可赋值性必需）。
- `ConfigurationScreen extends Screen`（metafactory impl 返回型可赋值 SAM 返回型）。
- `ModContainer.registerExtensionPoint(Class<T>, T)` 泛型补员（非泛型签名会把 lambda 目标型钉死 IExtensionPoint，javac 报 no abstract method——伪场景实测教训）。
- neoforge `ModelBuilder extends ModelFile` + ctor(RL)/no-arg + parent/texture/renderType（补齐 R8-5 已归位的 BlockModelBuilder/ItemModelBuilder 缺失中段）。

## 2. 验证（全 /tmp，无真实游戏/build.sh/git）

1. **BridgeTest 6/6 PASS**（合成字节精确复刻两 VE 形态 + FinalSuperclassBreaker 复用真实类）：
   - S1 Mek 无桥→`VerifyError: Bad return type`（ICCE→break→areturn 断言失败，JDK21 消息 "cannot inherit from final class cs" 与 finalSuperclassOf 兼容）；
   - S2 桥→forName/link OK + `S.read(null)` 真实 CCE（降级路径）；
   - S3 TCon 无桥→VE（栈型 ForgeFlowingFluid !-> epd，文本与生产逐字同形）；
   - S4 桥→OK + 真实 CCE；S5 对照：合法世界+桥=零行为变化。
2. **真实 jar 字节**：Mekanism-1.20.1 `Mekanism.class` mojmap 形态与模拟重映射 cs 形态均补桥；javap 逐字对照：`0: getstatic INSTANCE; 3: areturn` → `0: getstatic; 3: checkcast cs; 6: areturn`。无候选类（CustomItemPredicate）直通 null 零开销。
3. **C 桩世界**：旧链→`VerifyError: Bad type on operand stack ... BlockCapability not assignable to BaseCapability`（=生产 balm 诊断同形）；新链→init PASS。
4. **D 桩世界**：旧形态→lambda areturn VE（ConfigurationScreen!->Screen，同族）；新形态→MekanismClient 等价构造 PASS + registerExtensionPoint 探针留痕。
5. **编译**：引擎闭包（NexusClassLoader+CastShim+FinalSuperclassBreaker→translate/mixin 全闭包）EXIT=0；新桩闭包 EXIT=0；capabilities+modelgen 回归 EXIT=0（jdk21 + dist/lib 面）。

## 3. REQUESTS
1. **#R8-6-1**：Mekanism-1.20.1 桥后下一层为 `cs.register` NSME 面（R6-9 #R6-9-1 的引擎决策——NamespaceRemapper 对 mojmap register 调用点 owner 重定向 bay 桩 vs NSME 桥），建议下轮派发。
2. **#R8-6-2**：lambda 返回桥现覆盖 javac `lambda$*` 面；Kotlin/Scala 合成名（`lambda$` 外）未覆盖（无 B 簇证据，保守）。
3. **#R8-6-3**：与 R8-7（Item/EntityCapability 已同向定形）/R8-5（Block/ItemModelBuilder、BlockModelProvider 已归位）工作收敛无冲突——本报告补齐两链缺口段（BlockCapability/BaseCapability 反读、ModelBuilder 缺 ModelFile 边）；dist 重建后 nexus-api.jar 需刷新（现 jar 仍旧桩面）。
