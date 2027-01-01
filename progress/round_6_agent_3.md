# Round 6 Agent 3 (SA-6.3) — R6-3 NSME 桥消费链端到端验收（dispatch_plan R6-4，SA-5.3 交接）

- Task ID: R6-3 / Agent: SA-6.3 / 时间 2027-01-01 14:05–14:45 UTC
- STATUS: DONE（伪场景 JVM 32/32 断言全绿；4 链路 bug 已修——名下 NsmeBridgeConsumption.java）
- 交接：progress/round_5_agent_3.md（R5-3 消费接线）；R6-1（Builder.configure 桩）/R6-2
  （Lazy.of 桩）**已在 src 落地**（验收期间确认，见 ScenarioC）。

## 一、消费链全景（四桥 dispatch 消费者矩阵）

| 桥 | 注册点 | 运行期 dispatch 消费者 | 上下文需求 | 当前态 |
|---|---|---|---|---|
| srg-member | Registry `<clinit>` install | **无 kernel 接线**（唯一消费=selfTest 冷面） | BridgeContext.srgChain | **context 饥饿**（见 REQ#2） |
| fabric-member | Registry `<clinit>` install | NexusKernel.nsmeFabricMemberRetry(:657，runProbes:392)→FabricMember.resolveDiagnostic(:480) | tiny（stagedTinyPath；空亦可若已挂载） | 活（Fabric 会话舱 NSFE/NSME 反射重试） |
| configspec-configure | Consumption `<clinit>` | Consumption.resolvePredefinableGap(:201)←learnFromDiagnostic←**kernel :583**←runProbes :442/:485 | empty | 活（学习→预定义） |
| forge-lazy-of | Consumption `<clinit>` | 同上 | empty | 活（学习→预定义） |

- **learnFromDiagnostic 唯一调用方** = NexusKernel.annotateNsmeSubfamily:583；时机：verdict
  确定后、entries.add 前（主循环 :442 + forge 批次收尾 :485）；ICCE 族在 NSME/NSFE
  标注 filter 之外、学习 filter 之内（设计正确）。
- **predefineInto 唯一调用方** = NexusKernel.buildLoader:1033；时机：NexusClassLoader
  构造 + session.attachLoader + NxAdapters/Material defineGenerated 之后、legacy shims
  之前（先于任何 mod 类装载）；session==null 舱同样生效。attachLoader 为纯字段赋值
  （TranslationEngine:570），不污染舱字典。**未接线点**：ClientHarness:100（见 REQ#3）。

## 二、链路图（当前世界=R6-1/R6-2 桩在位；缺员世界=影子链）

```
【当前世界——首选链（根修直效）】
mod 字节码 Builder.configure / Lazy.of
  → 舱父优先委派 net.minecraftforge.* → 内核桩真成员
    （R6-1 configure=委托 configureBridge；R6-2 of+记忆化 get）→ 直接消解，无 NSME

【缺员世界——影子消费链（R5-3 接线 + R6-3 修复后全通）】
舱 N（失败舱）
  mod Config.<clinit> → invokevirtual Builder.configure / invokestatic Lazy.of
  → 真实 NSME / ICCE（"must be Methodref constant"）
    ↓ runProbes:392 nsmeFabricMemberRetry（FabricMember→fabric-member 桥，tiny 专属）
    ↓ runProbes:442/:485 annotateNsmeSubfamily → :583 learnFromDiagnostic（消费点1）
  NsmeBridgeConsumption.resolvePredefinableGap
    ├ NsmeBridgeRegistry.parse（形态 A/B/E + ICCE 引号，JDK21 实发消息逐字命中）
    ├ dispatch(symbol, BridgeContext.empty)：srg/fabric 桥冷面 none；
    │ 仅两缺员桥可解析（owner+name+desc 严格匹配；漂移→none，P3 实证）
    └ LEARNED_GAPS.add（JVM 内跨舱）→ 日志 NSME-BRIDGE-GAP-LEARNED
    ↓
舱 N+1（同 JVM 后续舱 buildLoader:867→1015 构造 → :1033 消费点2）
  NsmeBridgeConsumption.predefineInto(loader)
    ├ memberResolvable（桩域链 stubDomainLoader，绝不触舱链——R5-3 教训）
    │   真成员在位 → "already covered" 让位（C.STEP3 实证；R6-1/R6-2 协同无冲突）
    ├ stubHasMember 重复成员守卫（R6-3 修3：真桩字节拒装，防 ClassFormatError）
    ├ readStub → generateShadow（ASM 副本 + 真实签名缺员成员；Lazy: $bridgeSupplier
    │   + of 持有 + get() 桥接求值）
    ├ defineShadowCluster（R6-3 修1+修2）：影子 + 原巢（NestHost 宿主 + 全部
    │   NestMembers 兄弟）按「直接父类/接口先定义」拓扑序注入舱 generated 缓存
    ├ 装载实证（R6-3 修4）：舱解析 owner 核对定义加载器；静默跳过不计数
    └ NexusClassLoader.loadClass:findLoadedClass→generatedClasses（先于
        net.minecraftforge.* 父委派）→ 影子命中 → 常量池解析消解
```

## 三、伪场景验证（/tmp/r63，双舱拓扑=生产同构；MiniBay 复刻 NexusClassLoader
loadClass 序 + defineGenerated findLoadedClass 守卫；缺员世界桩=R6-1/R6-2 前形态）

**32/32 全绿（修复后）**：

| 场景 | 断言 | 结果 |
|---|---|---|
| **ScenarioA**（缺员世界，Builder.configure）| A.STEP1 舱1 真实 NSME（JDK21 实发逐字） | PASS |
| | A.STEP2 学习=configspec-configure；负例 null/Bukkit→null | PASS |
| | A.STEP3 舱2 预定义 installed=1 | PASS |
| | A.STEP4a Builder 装载器=舱2（影子命中） | PASS |
| | A.STEP4a2 **巢完整性**：宿主+ConfigValue 均舱2（修1+修2 验证） | PASS |
| | A.STEP4b 反射 configure：Pair left=消费者结果 right-built=true | PASS |
| | A.STEP5 字节码级 E2E（invokevirtual 常量池解析命中影子） | PASS |
| | A.STEP6 毒化边界：舱先载父链副本→影子静默跳过且**不计数**（修4） | PASS |
| | A.STEP7 学习幂等+跨舱存活 | PASS |
| **ScenarioB**（缺员世界，Lazy.of）| B.STEP1 舱1 真实 NSME | PASS |
| | B.STEP2 NSME+逐字 ICCE 双形态都学得 forge-lazy-of | PASS |
| | B.STEP3/4a 预定义=1 / Lazy 影子命中 | PASS |
| | B.STEP4b of 不预求值，get()=r63-lazy | PASS |
| | B.STEP4c 裸实例 get()=null（不臆造） | PASS |
| | B.STEP4d 影子 get() 每次委托（桥平价；真桩记忆化见 C.STEP5） | PASS |
| | B.STEP5 字节码级 E2E=e2e-value；B.STEP6 of(null).get()=null | PASS |
| **ScenarioC**（当前世界，R6-1/R6-2 在位协同）| C.STEP1 两族学习仍命中（学习面与根修正交） | PASS |
| | C.STEP2/2b 根修直效：舱1 直接成功，无 NSME | PASS |
| | C.STEP3 **真类优先**：installed=0，Builder/Lazy 全走父链真成员 | PASS |
| | C.STEP4 真成员 configure Pair 语义正确 | PASS |
| | C.STEP5 真成员 Lazy 记忆化恰好一次 + null 容忍 | PASS |
| | C.STEP6 **重复成员守卫**：真桩字节生成影子=拒装（修3 验证） | PASS |
| **Panorama**（四桥全景）| P1 桥数=4；P2 50 轮 dispatch 路由零互扰（srg/fabric 冷面） | PASS |
| | P3 desc 漂移→none（严格匹配）；P4 selfTest 无副作用（learned 不动） | PASS |
| | P5 四桥 selfTest 全绿（真桩 exercised）；P6 非本族诊断零学习 | PASS |

## 四、抓出并修复的 4 个链路 bug（全部名下 NsmeBridgeConsumption.java）

1. **巢破缺（修1）**：影子 Builder（舱内 define）调用宿主 ForgeConfigSpec 私有
   nestmate 成员（putDefault/loadFromDisk）→ 跨加载器 nest 校验失败
   IllegalAccessError（"...is not a nest member of..."，伪场景 A.STEP4b 实证；
   R5-3 用简化桩从未暴露——R6-3 首次用真实内核桩字节作影子源复现）。修复：
   defineShadowCluster——整巢（NestHost 宿主+NestMembers 兄弟）同舱定义。
2. **定义序毒化（修2）**：NestMembers 属性为逆声明序；子类先 defineClass 会经舱
   解析并记账父链父类（EnumValue→父 ConfigValue 走 app 加载器）→ findLoadedClass
   守卫永久跳过后到的父类副本 → 修1 仍破缺。修复：topologicallyByCluster——
   直接父类/接口先定义的拓扑序（不动点迭代，环兜底）。
3. **重复成员注入（修3）**：真桩字节已含缺员成员时（R6-1/R6-2 后常态 / desc
   漂移）generateShadow 注入同名同描述符成员 → defineClass ClassFormatError。
   修复：stubHasMember 预扫描→拒装（null+warn）；selfTest 同步改为守卫命中即 PASS。
4. **计数不诚实（修4）**：defineGenerated 的 findLoadedClass 守卫静默跳过时
   installed 仍 +1（影子未生效却报数）。修复：定义成功后经舱解析 owner 核对
   定义加载器（定义在先→不新增父链记账，R5-3 毒化教训的对偶安全序）。

## 五、编译/自测

- 名下闭包（nsme 包 + NexusLogger/TranslationEngine/BehaviorProbe + 伪场景）：
  javac（tools/jdk21）EXIT=0；四场景+Panorama 32/32 PASS（上文矩阵）。
- 全闭包（+NexusKernel.java，lib/* 口径）：**名下 0 错**；既有 13 错全部在
  src/org/bukkit/Bukkit.java:346,354 + Server.java:67（"OfflinePlayer is abstract;
  cannot be instantiated"，并行代理中途态，非本名下——见 REQ#4）。
- 未跑真实游戏/未动 build.sh/未碰混沌主线；仅 /tmp/r63 伪场景 JVM。

## REQUESTS

1. **#R6-3-1（主代理集成复验）**：R6-1/R6-2 已在 src 落地——dist/chaos 重建后，
   TConstruct Builder.configure / create Lazy.of 槽应直接消解（无 GAP-LEARNED/
   PREDEFINED 日志=真类优先让位正确；若出现 NSME-BRIDGE-PREDEFINED 说明桩未入
   构建或 desc 漂移，回查 stubSignatureSpec 对齐）。
2. **#R6-3-2（srg-member 接线）**：srgChain 只挂 TranslationSession（kernel
   :985/:1007 attachSrgChain），无 dispatch 调用方搬运到 BridgeContext——
   srg-member 桥 context 饥饿。建议仿 nsmeFabricMemberRetry 加 srg 反射重试
   消费点（携 session.srgChain）。
3. **#R6-3-3（ClientHarness 消费点）**：src/nexus/load/ClientHarness.java:100 构造
   NexusClassLoader 未调 predefineInto——客户端路径 NSME 学习集不生效，一行补齐。
4. **#R6-3-4（bukkit 预存编译破缺）**：src/org/bukkit/Bukkit.java/Server.java
   OfflinePlayer 抽象类实例化 13 错——全闭包 NexusKernel 编译被阻断（lib/* 口径），
   非本名下，请 bukkit owner 消账。
5. **#R6-3-5（维持 R5-3 遗留）**：同舱即时重试缝（FAILED_DIAGNOSED+learned 重建
   舱重探测）与跨 JVM 学习持久化（data/nsme-learned-gaps）仍开放；影子 Lazy.get()
   每次委托 supplier（无记忆化，桥平价）——现因真类优先休眠，仅留档。
