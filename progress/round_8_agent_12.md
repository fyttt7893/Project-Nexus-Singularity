# Round 8 · 子代理 SA-8.12 · R8-12：jei@1.21.1 残余 ITE

## 任务卡（来自 round8_dispatch_plan.md §2 R8-12）
- 目标槽位族：host 相关 1 槽（jei@1.21.1）
- 攻坚点：newEventChannel NSME 已消失但 1.21.1 构造仍 ITE；1.16.5/24w06a 均 LOADED——1.21.1 个体差异面
- 预期收益：1 槽/轮

## 执行日志
- [x] 1. 建立 progress/round_8_agent_12.md（本文件）
- [x] 2. 逐行读 results/round_1 归档 jei@1.21.1 诊断栈（见下）
- [x] 3. 修复（桩/链适配 1.21.1 形态）——已落地（见 S3 落地清单）
- [x] 4. 静态验证 + 编译验证（JDK: /home/z/my-project/tools/jdk21/bin/javac）——全绿（见 S4）
- [x] 5. 结论回填本文件

## S2 归档栈逐行读取结论（results/round_1/run.out:4392，host=1.21.1 proto=767）

```
NEXUS-MOD jei-1.20.1-forge-15.75.0.244.jar -> FAILED_DIAGNOSED
:: load failed: java.lang.reflect.InvocationTargetException: null
| DirectConstructorHandleAccessor.newInstance:74 | Constructor.newInstance:486
| nexus.forge.ForgeKernel.constructMod(ForgeKernel.java:187)   ← ITE 外壳
| nexus.forge.ForgeKernel.loadMod(138) | nexus.core.NexusKernel.runProbes(340)
<- java.lang.IllegalAccessError: class mezz.jei.api.recipe.RecipeType tried to
   access private method 'void akr.<init>(java.lang.String, java.lang.String)'
   (RecipeType in loader 'nexus-probe-jei'; akr in host URLClassLoader)
| mezz.jei.api.recipe.RecipeType.create(RecipeType.java:17)    ← 首触点
| mezz.jei.common.Constants.<clinit>(Constants.java:9)          ← 触发链
```

**ITE 具体目标（1.21.1 个体差异面）**：
- mod 侧（1.20.1 mojmap）：`new ResourceLocation(String,String)` 公有构造器形态。
- 宿主侧：命名空间重映射（TranslationEngine [B] NamespaceRemapper）把
  `net/minecraft/resources/ResourceLocation` 译为 1.21.1 obf `akr`，构造器名恒为
  `<init>`；但 **1.20.5+ Mojang 把 ResourceLocation 构造器改私有 + 静态工厂化**。
- 1.21.1 官方映射（data/mappings/1.21.1_server_mappings.txt）实证：
  `ResourceLocation -> akr`；`39:45:void <init>(String,String)`（私有）；
  `52:52:fromNamespaceAndPath(String,String) -> a`（静态工厂）；`parse(String) -> a`；
  **无 (String) 单参构造器**（1.20.1 有）。
- 对比宿主：1.16.5(vk)/24w06a(ajh)/1.20.4(ahg)/1.20.1(acq) 均为公有 (String,String)
  构造器形态 → jei 在这些宿主 NEXUS_LOADED（round_2/3/5 归档复核），仅 1.21.1 IAE。
- 同签名共害面（同一根因，R8-7 的 1.21.1 面）：balm-forge
  `ForgeCommonCapabilities.id`、waystones-forge `ConfigReflection.getIdentifier`
  同为 `akr.<init>(String,String)` IAE（run.out:4387/4402）——引擎级修复顺带覆盖。

## 修复方案（S3）
TranslationEngine [A] 调用点重写阶段（remap 之前，mod 仍为 mojmap 形态）：
宿主形态门控（宿主映射含 `ResourceLocation.fromNamespaceAndPath(String,String)`
= 1.20.5+ 私有构造器形态）时，把 `NEW RL; DUP; args; INVOKESPECIAL RL.<init>`
改写为 `INVOKESTATIC NxAdapters.resourceLocationOf$0/resourceLocationParse$0`
（NxAdapters 既有生成类追加两个适配方法，[B] 重映射后 desc 与宿主一致）；
引擎方法 LegacyApiBridge.resourceLocationOf/Parse 反射策略链：
映射具名工厂 → 具名 fromNamespaceAndPath/parse → 签名扫描 →
declared 构造器 setAccessible → 单串拆分回退。
非 1.20.5+ 宿主（1.16.5/24w06a/1.20.4/1.20.1）门控关闭——零扰动。

## S3 落地清单（3 文件改动 + 1 新增）

1. `src/nexus/translate/TranslationEngine.java`
   - [A2] 新增 RL 构造器桥：`RL_OWNER` 常量、`rlCtorBridgeNeeded()` 宿主形态门控
     （映射驱动：宿主含 `fromNamespaceAndPath(String,String)` = 1.20.5+ 形态，armed 日志）;
   - `rewriteCalls`：字节级快扫 `referencesResourceLocation` → `scanRlCtorCallsBridgeable`
     预扫（全部 RL `<init>` 形态可桥 + 每个 NEW RL 后紧跟 DUP 才启用，否则保守不桥）
     → 访问器吞 `NEW RL`+紧随 `DUP`，配对把 `INVOKESPECIAL RL.<init>(String,String)/(String)`
     改写为 `INVOKESTATIC NxAdapters.resourceLocationOf$0 / resourceLocationParse$0`
     （super() 调用点 pending==0 不改写，保留真实诊断）；每类桥计数日志 RL-CTOR-BRIDGE；
   - `adapterClassBytes()`：NxAdapters 追加两个适配方法（引擎方法 + checkcast mojmap RL，
     经 rewriteGenerated 同步 [B] 重映射，desc 与改写后调用点一致）。
2. `src/nexus/translate/LegacyApiBridge.java`
   - 新增引擎方法 `resourceLocationOf(namespace,path)` / `resourceLocationParse(combined)`：
     反射策略链 映射具名工厂（obf 宿主）→ 具名工厂（mojmap 宿主）→ 签名扫描 →
     declared 构造器 setAccessible → 单串拆分回退；BehaviorProbe 记账。
3. `src/nexus/selftest/ResourceLocationBridgeSelfTest.java`（新增）
   - 合成 mojmap 形态类走完整 [A]+[B] 管线，逐指令断言（门控/桥化/保守保留三态）。

## S4 验证输出（JDK 21.0.13.1，全绿）

### 编译验证
`javac -encoding UTF-8 -nowarn -proc:none -cp <build.sh 同构 CP> @sources.txt`（7781 源文件，含并发 SA-8.4 新增 HostFieldBridge）
→ `javac exit: 0`

### 自验证 1（合成字节码，四宿主）
- 1.21.1：`GATE: PASS (armed=true)`；`BRIDGE: PASS`（双参/单参两形态全改写为工厂调用，
  desc 已重映射宿主 obf）；`KEPT: PASS`（new RL(String[]) 不可桥形态保守保留）；
  `SUMMARY (1.21.1): PASS (failures=0)`
- 1.20.4 / 1.16.5 / 24w06a：`GATE: PASS (armed=false)`，构造调用原样保留，
  `SUMMARY: PASS`——旧形态宿主零扰动。

### 自验证 2（真实 1.21.1 服务端二进制，未起服务端进程）
```
akr.<init>(String,String) public=false modifiers=private   ← 根因在真实二进制上实证
resourceLocationOf("jei","thing")   -> akr jei:thing          ← 映射具名工厂 akr.a 真实产出
resourceLocationParse("jei:thing2") -> akr jei:thing2
RL-RUNTIME-CHECK: PASS
```

### 自验证 3（真实 jei-1.20.1-forge-15.75.0.244.jar 全量 3669 类）
```
RL <init> desc census: {(Ljava/lang/String;)V=2, (Ljava/lang/String;Ljava/lang/String;)V=28}
  → 全部为可桥形态，零 super() 残留
withRlCtor=24  kept=0（无类保守保留；7 例扫描器误报 ANOMALY 已逐类核实为
  cuq(ItemStack)/ArrayList/jei 自有类 <init>，无 akr.<init> 残留）
FOCUS mezz/jei/api/recipe/RecipeType.class ->
    INVOKE NxAdapters.resourceLocationOf$0(Ljava/lang/String;Ljava/lang/String;)Lakr;
FOCUS mezz/jei/common/Constants.class -> 3× 同上
JEI-SCAN: PASS
```
（验证脚本存 /home/z/my-project/r8-12-tmp/：RlRuntimeCheck.java / RlJeiScan.java /
 AnomalyDetail.java；内核内建自测 nexus.selftest.ResourceLocationBridgeSelfTest）

## S5 结论
- 归档栈逐行定位：ITE 内核 = `new ResourceLocation(String,String)` 重映射后命中
  1.21.1 `akr.<init>(String,String)` **私有构造器**（1.20.5+ Mojang 构造器私有化+
  静态工厂化；真实二进制 public=false 实证）；1.16.5/24w06a/1.20.4 同调用为公有
  形态（jei 三宿主 LOADED 个体差异解释闭合）。
- 修复：TranslationEngine [A2] 构造器→工厂调用链改写（门控+预扫保守门）+
  NxAdapters 适配器 + LegacyApiBridge 反射策略链，全形态宿主可用。
- 预期收益：jei@1.21.1 1 槽；同签名共害 balm-forge/waystones-forge@1.21.1
  （R8-7 的 1.21.1 面）顺带覆盖（其 `(String,String)` 构造调用同被桥化）。
- 下一步：主控在 R9+ 混沌轮实跑验证 jei@1.21.1 记账（本代理禁真实游戏，
  已完成编译+静态三层验证）。

## 状态
- 阶段：S5 完成（修复+三层静态验证+编译验证全绿）
- 约束遵守：未 git / 未真实游戏 / 未 build.sh（javac 同构编译直调）/ 未干扰混沌与归档
