# Round 5 · SA-5.3（重派 SA-4.5）— FarmersDelight-1.21.1 MODLIB_API LINKAGE_MEMBER_MISSING 根修

## STATUS
DONE（冷启动首舱根修落地 + 纯净 JVM 复现/修后冒烟 + selfTest PASS）。
改动文件：`src/nexus/translate/nsme/NsmeBridgeConsumption.java`（唯一；`NsmeTopPatternResolver.java`
本轮零改动——其 R4-5 的 defineList api-face MISS 提示已在位，且 SA-5.5 并行正在编辑该文件与
`NsmeBridgeRegistry.java`，为避免冲突未触碰）。
纪律：未改 src/net/minecraft、src/net/neoforged；无手写 ASM 改 MC 类；未 git 操作；未启动游戏。
注：`build/classes` 在本会话中被并行代理清空（08:58 消失），全部编译/冒烟在 /tmp/sa53 隔离目录完成
（基线 = dist/nexus-loader-fat.jar 08:50 快照 = 当前 src 的产物，未写回共享 build/）。

## ROOT-CAUSE（完整 NSME，纯净 JVM 复现）
入口类（`@Mod("farmersdelight")`）：`vectorwing.farmersdelight.FarmersDelight`，仅有
`(net.neoforged.bus.api.IEventBus, net.neoforged.fml.ModContainer)` 构造器（无参构造缺席 →
ForgeKernel.constructMod 走 context-injected 形态；复现 main 同口径注入内核 MOD_BUS + `new ModContainer("farmersdelight")`）。

```
java.lang.NoSuchMethodError: 'net.neoforged.neoforge.common.ModConfigSpec$ConfigValue net.neoforged.neoforge.common.ModConfigSpec$Builder.defineList(java.lang.String, java.util.List, java.util.function.Supplier, java.util.function.Predicate)'
  at vectorwing.farmersdelight.common.Configuration.<clinit>(Configuration.java:66)
  at vectorwing.farmersdelight.FarmersDelight.<init>(FarmersDelight.java:33)
```
缺失成员：`net.neoforged.neoforge.common.ModConfigSpec$Builder.defineList(Ljava/lang/String;Ljava/util/List;Ljava/util/function/Supplier;Ljava/util/function/Predicate;)Lnet/neoforged/neoforge/common/ModConfigSpec$ConfigValue;`
——内核桩 `src/net/neoforged/neoforge/common/ModConfigSpec.java`（Builder）无此成员（禁改领地）。

**为何 R4-5 的 defineList 影子桥没能在真实轮次消解（本轮真正的根因）**：
1. R4-5 已实现 `modconfigspec-definelist` 族（桩字节副本 + 真实签名 defineList → defineListDefault → 委托桩 define(String,Object)）及下一缺口 `deferredregister-componenttype` 族，但注入只走「学习面」：`LEARNED_GAPS` 需先有一条 NSME 诊断进入 `learnFromDiagnostic`。
2. Forge 系舱的诊断要到**批次收尾**（`NexusKernel.runProbes` 尾部 `annotateNsmeSubfamily`，此时全部舱已 buildLoader）才学习——同 JVM 内 FarmersDelight 舱永远享受不到影子；落盘 `data/nsme_decisions.json` 只惠及**下一次** JVM。仓库内该文件不存在（每轮 chaos 独立 JVM 冷启动）→ 每轮必现 FAILED_DIAGNOSED。
3. 实证（真实 `NexusClassLoader` 舱 + 修前类路径）：`PREDEFINED=0 learned=[]` → 上述 NSME（/tmp/sa53/smoke_before.txt）。

## CHANGES（NsmeBridgeConsumption.java）
1. `SEED_GAPS = [modconfigspec-definelist, deferredregister-componenttype]`：纯净 JVM 对内核桩实证缺失的真实签名缺员作为**种子**（GAP_DEFS 子集）。
2. `predefineInto(bay)`：目标 = `LEARNED_GAPS ∪ demandedSeeds(bayLoader)`——**需求门控**：仅当本舱 mod 字节码（舱首 URL = mod jar，URLClassLoader.getURLs()[0]）某 .class 条目同时含缺员 owner internal 名与成员名（常量池 UTF8 原始字节朴素匹配，`containsAscii`，不经 ASM）才把种子注入本舱。未引用的舱（Bukkit/其它 Forge mod）零注入零扰动；非 URL 舱（selfTest SelfTestBay）/非 jar URL/扫描异常 → 空集 + warn，绝不阻断建舱。真类优先守卫不变（桩 owner 根修后自动让位）。
3. 日志：`NSME-BRIDGE-SEED-DEMANDED: <ids>`；`NSME-BRIDGE-PREDEFINED` 追加 `demanded seeds:`（集合 toString 的 "[m…" 会被 NexusLogger ANSI 剥离吃字，改逗号拼接）。
4. selfTest 新增 `seedGate`（计入 PASS）：SelfTestBay → 无需求；真实 FD jar（纯 URLClassLoader，避免 nsme 包编译期依赖 NexusClassLoader）→ 两种子均命中；gson.jar → 空。
5. 影子本体（defineList / registerComponentType 的行为实现、巢完整性、签名闭包）沿用 R4-5，未改。

## SMOKE
编译：`javac -proc:none -d /tmp/sa53/patched -cp <fat 快照解包(去 log4j)>:lib/* NsmeBridgeConsumption.java NsmeTopPatternResolver.java NsmeBridgeRegistry.java`（后两者为并行代理 SA-5.5 09:00+ 的 5 参 BridgePlan 源码，只读参与编译）→ OK。

修前（快照内核，真实舱 `new NexusClassLoader(FD.jar)` → `predefineInto` → 反射构造）：
`PREDEFINED=0` → `NoSuchMethodError: ...ModConfigSpec$Builder.defineList(...)` @ Configuration.<clinit>:66。

修后（patched 类前置同类路径，同一 main）：
```
NSME-BRIDGE-SEED-DEMANDED: modconfigspec-definelist,deferredregister-componenttype
NSME-BRIDGE-PREDEFINED: 2 gap shadow(s) defined into bay [ModConfigSpec$Builder+defineList, DeferredRegister$DataComponents+registerComponentType] (learned gaps: [])
PREDEFINED=2   Builder defined by NexusClassLoader（影子优先于父链桩）
BehaviorProbe: ModConfigSpec$Builder.defineList :: defineList(String,List,Supplier,Predicate)
NSME-BRIDGE-DEFINE-LIST: path=canvasSignDarkBackgroundList source=default size=7
NSME-BRIDGE-DEFINE-LIST: path=soupItemList source=default size=3
NeoForge ModContainer.registerConfig: farmersdelight-common.toml / farmersdelight-client.toml recorded
DeferredRegister.register / DeferredHolder.<init> ×N（ModDataComponents.registerComponentType 影子 → 父类 register）
```
断言：**defineList NSME 消失**；registerComponentType 同链消解；构造推进到 FarmersDelight.<init>:50。
明确剩余（下一缺口，MC 桩成员，非本代理领地）：
```
java.lang.NoSuchFieldError: Class net.minecraft.core.registries.BuiltInRegistries does not have member field 'net.minecraft.core.Registry PLACEMENT_MODIFIER_TYPE'
  at vectorwing.farmersdelight.common.registry.ModPlacementModifiers.<clinit>(ModPlacementModifiers.java:15)
  at vectorwing.farmersdelight.FarmersDelight.<init>(FarmersDelight.java:50)
```
`NsmeBridgeConsumption.selfTest()` → **PASS**（dispatch/registered/generation/persistence/defineListDispatch/defineListBehavior/defineListShadow/componentTypeDispatch/componentTypeShadow/seedGate 全 true）。

## REQUESTS
1. **【MC 桩 owner】`net.minecraft.core.registries.BuiltInRegistries` 补 `public static final Registry<PlacementModifierType> PLACEMENT_MODIFIER_TYPE`**（擦除 `Lnet/minecraft/core/Registry;`；现桩 53 行无任何注册表字段）——FD 构造链 defineList/registerComponentType 之后的下一缺口；补后同 main 复跑可继续枚举后续缺口。
2. **【并行冲突提示】`NsmeTopPatternResolver.java` 同时出现在 SA-5.3 与 SA-5.5 的领地**（SA-5.5 09:02 仍在编辑 BridgePlan 5 参改造）；本代理本轮零改动，建议主代理明确单一 owner。
3. **【stub owner 根修（可选，真类优先自动让位）】** `src/net/neoforged/neoforge/common/ModConfigSpec.java` Builder 补 `<T> ConfigValue<List<T>> defineList(String, List<T>, Supplier<List<T>>, Predicate<Object>)`；`DeferredRegister$DataComponents` 补 `registerComponentType(String, UnaryOperator)`（规格见 `modConfigDefineListSpec()` / `deferredRegisterComponentTypeSpec()`）。
4. **【验证】** 需在共享 build/ 重建后跑一次 dual_end 1.21.1 真实轮次：预期 FarmersDelight 诊断从 MODLIB_API defineList NSME 变为 BuiltInRegistries.PLACEMENT_MODIFIER_TYPE NSFE（REQUESTS #1 前）。
