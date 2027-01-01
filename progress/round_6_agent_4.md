# Round 6 Agent 4 (R6-4) — create client jarjar 链根因分析

- **任务**: create-1.20.1 client 4 槽 NCDFE `CreateRegistrate`（jarjar 内 AbstractRegistrate 未入 bay）根因链（dispatch_plan R6-5，分析型）
- **STATUS**: DONE
- **纪律**: 静态 + 单 JVM 轻验证；未改任何树内文件（断点不在 JarJarExtractor 名下）；禁 git/真实游戏/build.sh 已遵守

## 根因链（定论）

```
dual_end_test_runner.sh:380  客户端端起独立 JVM:
  java -Dnexus.side=client -cp <loader+dist/lib> nexus.load.ClientHarness <modJar> <client.jar>
        ↓
ClientHarness.java:60-66   extras 仅收集 args[1..] = [client.jar]
ClientHarness.java:100-103 直接 new NexusClassLoader("client-harness-<modId>", modJar,
                            null session, dropIn, extras)
        ↓  【断点】collectJarJar/JarJarExtractor 从未被调用——jarjar 提取链只接线在
             NexusKernel.buildLoader(L883)，而 buildLoader 只被服务端内核探测路径(L285)使用
        ↓
客户端 bay = [create.jar, client.jar]，META-INF/jarjar/Registrate-MC1.20-1.3.3.jar
从未提取落盘 → com.tterrag.registrate.AbstractRegistrate 不在 bay
        ↓
EntrypointInvoker.probe → Class.forName("com.simibubi.create.Create")
→ Create.<clinit>(Create.java:91) → CreateRegistrate.create()
→ defineClass(CreateRegistrate) 超类解析失败
→ NCDFE CreateRegistrate ← NCDFE AbstractRegistrate ← CNFE（×4 宿主逐字一致）
```

**JarJarExtractor 本体无罪**：v9.6 委托链（NexusKernel.java:1062-1069 → nexus.load.JarJarExtractor）
完好，服务端栈帧 `nexus-probe-create//com.tterrag.registrate.AbstractRegistrate.<init>` 即为
jarjar 已入 bay 的反证。断点在**客户端路径根本没有调用它**（调用面缺失，非提取逻辑缺陷）。

## 静态证据

1. **jar 内容**（data/component_pool/create-1.20.1-6.0.8.jar）：
   - `META-INF/jarjar/`：Ponder-Forge-1.20.1-1.0.91 / **Registrate-MC1.20-1.3.3** /
     flywheel-forge-1.20.1-1.0.5 / mixinextras-forge-0.4.1 + metadata.json（4 条声明全齐）。
   - javap：`CreateRegistrate extends com.tterrag.registrate.AbstractRegistrate`（超类在嵌套
     Registrate jar 内，`AbstractRegistrate extends Object`）；构造器首指令即
     `invokespecial AbstractRegistrate."<init>":(Ljava/lang/String;)V`。
   - 引用链：Create.<clinit> → CreateRegistrate.create → AbstractRegistrate（jarjar）。
2. **双端结果**：results/dual_end/dual_{1.16.5,1.18.2,1.20.4,24w06a}.json client.perMod
   create 全部 `ISOLATED_PROBED exit=1`，diagnostic `client-harness-create//...Create.<clinit>`
   ← NCDFE CreateRegistrate ← NCDFE com/tterrag/registrate/AbstractRegistra[te]。
   加载器名 **client-harness-create** 直接指认 ClientHarness 构造路径（非 nexus-probe-*）。
3. **runner**：scripts/dual_end_test_runner.sh:365-385（客户端逐 mod，extras 只传
   client.jar）；scripts/modpack_test_runner.sh:112 DEFAULT_VERIFY_TEMPLATE 甚至零 extras——同缺口。

## 单 JVM 轻验证（/home/z/r6a4/R6a4Verify.java，cp=loader.jar+dist/lib 全套）

- **T1 提取直调**：`JarJarExtractor.extractJarJar(create.jar, /tmp/r6a4_home)` →
  4/4 槽落盘（Ponder 783841B / Registrate 164480B / flywheel 868892B / mixinextras 183573B），
  `[JARJAR] extracted` 清单行齐全。**提取路径完好**。
- **T2 对照复现**（ClientHarness 现语义，extras 无 jarjar）：
  `ClassNotFoundException: CreateRegistrate (NCDFE: com/tterrag/registrate/AbstractRegistrate
  ← CNFE: not in own jars, kernel chain, or host loader)` —— 与 dual_*.json 诊断逐字同构。
- **T3 修复场景**（extras += 提取出的 4 个 jarjar 槽）：CreateRegistrate 装载成功，
  super=AbstractRegistrate 且 `registrateInBay=true`。**ALL-PASS**。

## 修复 patch 建议（见 ## REQUESTS；ClientHarness.java 非本代理名下，未直接改）

ClientHarness.java L66 后插入（与 buildLoader L883 同语义，同包直调免 import）：

```java
// R6-4: jarjar 链——客户端舱缺失 buildLoader 的 jarjar extras 语义（create client
// NCDFE CreateRegistrate ×4 根因）。-Dnexus.home 优先，cwd 回退（runner 两家均已传该属性）。
Path home = Paths.get(System.getProperty(
        "nexus.home", Paths.get("").toAbsolutePath().toString()));
java.util.List<Path> jarJarExtras = new ArrayList<>();
JarJarExtractor.collectJarJar(modJar, home, jarJarExtras, new java.util.HashSet<>());
extras.addAll(jarJarExtras);
```

修复后 create client 4 槽跨过 CreateRegistrate 装载步；后续将暴露与 server 端同族的
二阶失败（Lazy.of ICCE @1.16.5/1.18.2 → R6-3；f_256750_ SRG_MEMBER @1.20.4/24w06a →
R6-6/7）——与 dispatch_plan §2 "* 槽位翻绿需组合" 预期一致，非本链回归。

## REQUESTS

1. **#R6-4-1（主修，ClientHarness.java 属主/主代理裁量）**：按上文 6 行 patch 给客户端
   harness 挂 jarjar extras（或等价实现）。解锁面：create client ×4 的 NCDFE 消除 +
   modpack runner 验证面同享。验证锚点：CLIENT-HARNESS verdict 行 + client-harness-report.json
   diagnostic 不再含 AbstractRegistrate。
2. **#R6-4-2（结构防再犯，NexusKernel 属主）**：buildLoader 的 extras 装配面
   （infraJar/apiJar/jarjar/v6-F5 依赖挂载）当前是服务端单点知识；建议抽公共静态装配器
   （如 NexusKernel.assembleBayExtras），客户端/服务端两路共用——否则下次 extras 语义
   扩面（apiJar 下沉、balm 型依赖）客户端仍会静默掉队。waystones client CNFE（R6-11）
   的 runner stage 段修复亦应考虑客户端同批装配。
3. **#R6-4-3（小项，ClientHarness 属主顺手项）**：ClientHarness 目前忽略 -Dnexus.home
   （报告/jarjar 落点全凭 cwd）；建议统一以 nexus.home 为根（#R6-4-1 patch 已带）。

## 结论

jarjar 提取器与内核委托链无缺陷；根因 = **ClientHarness 独立构造舱时从未调用 jarjar
提取链（调用面缺失）**，客户端 bay 永远缺 META-INF/jarjar/ 嵌套库 → AbstractRegistrate
不可解析 → CreateRegistrate NCDFE ×4。T2/T3 单 JVM 场景闭环证明 6 行 patch 即通。
