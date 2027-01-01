# Round 5 Agent 3 (SA-5.3) — R5-3 NSME 桥运行期消费接线（R4-2 产物落地）

STATUS: DONE（收工 2027-01-01 13:40 UTC）
Task ID: R5-3 / 时间 2027-01-01 13:10–13:40 UTC

## 现状梳理（dispatch 消费者盘点）
`grep dispatch(` 结论：NsmeBridgeRegistry.dispatch 既有消费者全部在 nsme 包内——
NsmeBridgeFabricMember.resolveDiagnostic（:377/:394）+ NsmeBridgeSrgMember.selfTest
（:407，自检）。kernel 侧唯一消费路径 = R3-6 `NexusKernel.nsmeFabricMemberRetry`
（经 FabricMember.resolveDiagnostic，Fabric tiny 桥专属）。**R4-2 两桥
（configspec-configure / forge-lazy-of）零消费者**——本轮接通。

## 名下变更
1. **新文件 `src/nexus/translate/nsme/NsmeBridgeConsumption.java`**（~480 行）：
   - 两族注册为 `NsmeBridgeRegistry.Bridge`（dispatch 执行路径；desc 严格匹配
     stubSignatureSpec 的 missingRealDesc）；
   - `learnFromDiagnostic(diag)`：parse+dispatch → BridgePlan resolved 且可预定义
     → LEARNED_GAPS（JVM 内跨舱）；
   - `predefineInto(IsolatedLoaderApi bay)`：真类优先检查（桩域链）→ readStub
     内核桩字节 → ASM 影子生成（副本 + 真实签名缺员成员）→ defineGenerated
     （NxAdapters 通道）；
   - 影子成员：Builder.configure 委托 `NsmeBridgeConfigSpec.configureBridge`
     （Object 容忍桥）；Lazy.of = NEW/INIT/持有 `$bridgeSupplier` + get() 桥接
     求值（含 BehaviorProbe 平价）；
   - selfTest：无副作用（learned 集 untouched）。
2. **NexusKernel.java 两处一行级消费点**（R5-3 注释标记，均全量容错）：
   - annotateNsmeSubfamily 头部：`learnFromDiagnostic(diagnostic)`（消费点 1）；
   - buildLoader session-attach 块后：`predefineInto(loader)`（消费点 2）。
   两 R4-2 桥文件零改动。

## 消费链路图
```
舱 N（失败舱）
  Config.<clinit> → invokevirtual Builder.configure(Function)Pair  ──┐
  registrate → invokestatic Lazy.of(Supplier)                        ├ 内核桩缺员
  → 真实 NSME/ICCE 诊断                                              ─┘
      ↓ runProbes → annotateNsmeSubfamily（消费点 1）
  NsmeBridgeConsumption.learnFromDiagnostic
      ├ parse（形态 A/B/E + ICCE 引号形态）
      ├ dispatch(symbol, BridgeContext.empty) → configspec-configure / forge-lazy-of
      └ LEARNED_GAPS.add → 日志 NSME-BRIDGE-GAP-LEARNED
      ↓
舱 N+1（后续舱 = chaos 下一轮 / 同 JVM 后续 mod 的 buildLoader，消费点 2）
  NsmeBridgeConsumption.predefineInto(loader)
      ├ memberResolvable（桩域链，绕开舱——见教训①）→ 真类优先让位
      ├ readStub → generateShadow（ASM 副本+缺员真实签名）
      └ IsolatedLoaderApi.defineGenerated → 舱 generated 缓存
      ↓ 舱内 mod 解析 Builder/Lazy：generatedClasses 先于 net.minecraftforge.*
        父优先委派 → 影子命中 → NSME 消解 → mod 正常执行
```

## 伪场景验证（JVM 级，/tmp/r53，双舱拓扑=生产同构：舱1 失败学习、舱2 define 预定义）
**ScenarioA（TConstruct Builder.configure）EXIT=0 PASS**：
```
STEP1 NSME TRIGGERED (real, cabin-1): java.lang.NoSuchMethodError: 'org.apache.commons.lang3.tuple.Pair net.minecraftforge.common.ForgeConfigSpec$Builder.configure(java.util.function.Function)'
STEP2 LEARN: gapId=configspec-configure learned=[configspec-configure]
STEP3 PREDEFINE (cabin-2 at define time): installed=1
   [RESULT] NSME-BRIDGE-PREDEFINED: 1 gap shadow(s) defined into bay [net.minecraftforge.common.ForgeConfigSpec$Builder+configure]
STEP4a cabin-2 Builder classloader = ScenarioA$MiniBay (bay2? true)
STEP4b REFLECT CALL OK: pair=(consumer-applied,net.minecraftforge.common.ForgeConfigSpec@...) left=consumer-applied right-built=true
STEP5 END-TO-END: FakeTConstruct2.configure via cabin-2 shadow = (consumer2-applied, ForgeConfigSpec@...)
ScenarioA RESULT: PASS
```
**ScenarioB（create Lazy.of）EXIT=0 PASS**：
```
STEP1 NSME TRIGGERED (real, cabin-1): java.lang.NoSuchMethodError: 'net.minecraftforge.common.util.Lazy net.minecraftforge.common.util.Lazy.of(java.util.function.Supplier)'
STEP2 LEARN: fromNsme=forge-lazy-of fromRealIcce=forge-lazy-of   ← R4-2 逐字 ICCE 双形态
STEP3 PREDEFINE (cabin-2 at define time): installed=1
STEP4a cabin-2 Lazy classloader = ScenarioB$MiniBay (bay2? true)
STEP4b REFLECT CALL OK: of(supplier)=Lazy@22927a81 get()=r53-lazy (is-bay-class=true)
STEP4c bare-instance get()=null (stub fallback，不臆造)
STEP5 END-TO-END: FakeRegistrate2 Lazy.of(...).get() = e2e-value
ScenarioB RESULT: PASS
```

## 伪场景抓出的两个真 bug（已修，留档）
1. **舱字典毒化**：predefine 原先用 `Class.forName(owner, false, bay)` 做真类
   检查——Class.forName 会把父链副本记入舱字典（initiating loader 记账），
   随后 defineGenerated 的 findLoadedClass 守卫命中即静默跳过 → 影子永不生效
   （实证：`LinkageError: attempted duplicate class definition` + 装载 0）。
   修复：检查一律走桩域链 `stubDomainLoader()`（kernel 链），绝不触碰舱链。
2. **影子 Lazy.of VerifyError**：NEW/DUP/ALOAD/PUTFIELD 少了 INVOKESPECIAL
   `<init>`——putfield 打在 uninitialized 引用上（"Bad type on operand stack
   in putfield: uninitialized 0"）。修复字节序 NEW/DUP/INVOKESPECIAL/DUP/ALOAD/
   PUTFIELD/ARETURN。

## 编译/自测
- `javac -d /tmp/r53/final_out -cp "dist/lib/*:lib/brigadier.jar" -sourcepath src
  src/nexus/translate/nsme/*.java src/nexus/core/NexusKernel.java` → **EXIT=0**
  （dist/lib 缺 brigadier.jar 为既有问题，见 REQUESTS #5；纯 lib/* 口径亦 EXIT=0）。
- selfTest 全绿（真桩在 classpath 时）：
  - `NsmeBridgeRegistry self-test: PASS (bridges=2)`（无回归；消费桥注册在
    Consumption <clinit>，触发后 4 桥）
  - `NsmeBridgeConfigSpec self-test: PASS (... behavior=true; exercised (real Builder + commons-lang3 Pair))`
  - `NsmeBridgeForgeLazy self-test: PASS (... exercised (real Lazy stub))`
  - `NsmeBridgeConsumption self-test: PASS (dispatch=true registered=true generation=true; exercised (real Lazy stub shadow); learned=[])`

## REQUESTS
1. **#R5-3-1（主代理，同舱即时重试缝）**：现消费对"首个失败舱"不生效（学习在
   探测后、预定义在下一舱）——单次 JVM run（dual_end）首轮仍失败。建议对齐
   AUTO-CONTENT-INJECTED 重试缝：FAILED_DIAGNOSED + learned 非空时重建舱 +
   `predefineInto` + 重探测一次（NexusKernel runProbes，约 10 行）。
2. **#R5-3-2（可选，跨 JVM 持久学习）**：LEARNED_GAPS 目前 JVM 内存态（chaos
   多轮同 JVM 即时受益）。可落盘 data/nsme-learned-gaps（boot 时 seed），让
   dual_end 单轮 run 首舱即预定义。
3. **#R5-3-3（SA-5.1 冲突预案）**：NexusKernel.java 两处插入（annotateNsmeSubfamily
   头部 1 行 + buildLoader 6 行含注释）若与 SA-5.1 段冲突，可整段移除——nsme 包内
   `learnFromDiagnostic`/`predefineInto` 即完整静态消费入口，主代理任意位置重接即可。
4. **#R5-3-4（桩 owner——R4-2 REQUESTS #1/#2 维持）**：根修（内核桩补真实成员）
   仍是首选；memberResolvable 会自动让位影子，双修无冲突。
5. **#R5-3-5（既有）**：dist/lib/ 缺 brigadier.jar（lib/ 有）——dist 口径编
   NexusKernel 全闭包需补；非本轮引入。
