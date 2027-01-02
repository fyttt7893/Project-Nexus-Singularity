# SA-2.1 Round 2 — IRemapper 目标重映射端到端自检（纯 JVM，不启动游戏）

## STATUS
DONE（自检已交付、可重复）— 自检判定 **FAIL（31 项检查，28 通过 / 3 失败）**，失败项均为被测链路的真实缺陷，不是自检本身的问题：
纯 JVM 复现了真实客户端的 `fof: 12492B -> 13055B (changed=true)` + `[NEXUS] Mixin applied to fof`，但**字节码层面穿透核验证明注入并未发生**——Mixin 只把处理器方法 `handler$zzb000$nexus$onInit` 合并进了 `fof`，`aT_()V`（混淆 init）的 code 里没有任何对它的 invoke（变换前后 `aT_()V` 的 17 个调用点完全相同）。根因两处（见 FINDINGS）：
① `NexusIRemapper.activate()` 把重映射器挂到了 **PREINIT** 环境的 RemapperChain，而所有 mixin 配置都注册在 **DEFAULT** 环境（`Mixins.addConfiguration` 恒用 `getDefaultEnvironment()`），DEFAULT 链为空 → `MixinConfig.remapClassName` 原样返回 mojmap 名，目标类只是靠 `NexusMixinService` 的 alias 兜底层（日志 `Runtime IRemapper alias: ...TitleScreen.class -> fof.class`）拿到字节；
② `@Inject(method="init()V")` 的目标解析走 `RemappingReferenceMapper.remap` → refmap JSON（当前为空表 `{"mappings": {}}`）→ `RemapperChain.map(String)`（类名映射），**从不调用 `mapMethodName`**（该方法只被 `MixinPreProcessorStandard.findRemappedMethod` 用于 @Shadow 成员），因此 `init` 永远不会被改成 `aT_`；`nexus-title-mojmap.mixins.json` 的 `defaultRequire: 0` 让"零注入"静默通过。
真实客户端日志与之一致：同样只有 `Mixin applied to fof`，全程**没有** `[NEXUS-GUI-PROOF]`（处理器从未执行）。
未启动游戏、未手写 ASM 修改 net/minecraft 类、无 git 操作；仅新建本自检文件（+ 本进度文件）。

## CHANGES（逐文件）
1. `src/nexus/selftest/IRemapperTargetRemapSelfTest.java`（新建，737 行，JDK-only + nexus/mixin 类）
   - `main`：读 `-Dnexus.selftest.clientJar`（缺失 → 打印 `IREMAPPER-TARGET-REMAP SELFTEST: SKIP` 并 exit 0；路径无效 → FAIL exit 1）。
   - 隔离环境：`URLClassLoader(parent=平台加载器)` 挂 client jar 并设为 TCCL（MixinSupport/TitleScreenConfigPlugin/NexusMixinService 的宿主可见性都经 TCCL 判定）；`nexus.side=client`（若未设）；版本取 jar 内 `version.json` 的 `id`（回退文件名特征），`nexus.baseGameVersion` 未设时预置；期望值取 `TitleScreenMappings.target/init(version)`（1.21.1 即 fof/aT_）。
   - `MixinSupport.boot()` 直调一次，`isActive()` 不成立直接 FAIL（降级检测）；二次 boot 做幂等断言。
   - 断言链：`NexusIRemapper.active()!=null && mappingCount()>=1000` → 反射遍历 `RemapperChain.remappers`（当前环境链 + PREINIT/INIT/DEFAULT 三链各自报告）→ 实际挂载链上 `map/mapMethodName` 分发核验 → 直接调用 `map(TitleScreen)==fof`、`mapMethodName(TitleScreen|fof, init, ()V)==aT_` → 织入（先行，因首次 transform 触发 Mixin 懒 PREPARE）→ 配置面：title shard 已注册/obf shard 未注册、refMapper 为 `RemappingReferenceMapper`、反射调用已注册配置的 `MixinConfig.remapClassName(mixin 类名, TitleScreen)`、`getMixinsFor(fof)`。
   - 织入核验：读 `fof.class` 原始字节 → `MixinSupport.transform("fof", bytes)` → 输出 != 输入、CAFEBABE、常量池含 `nexus$onInit`、`[NEXUS] Mixin applied to fof`（`NexusLogger.containsMarker` + stdout tee 捕获双证据）、非白名单类对照直通；**穿透核验**：JDK-only 最小 class 文件扫描器（常量池 + 方法表 + Code + 指令长度表，含 tableswitch/lookupswitch/wide）提取 `aT_()V` 内全部 invoke 调用点，要求存在对 `handler$...$nexus$onInit` 的调用；扫描器带阳性/阴性对照（原始类可解析、原始 init 无 handler 调用）。
   - 结果：全部通过打印 `IREMAPPER-TARGET-REMAP SELFTEST: PASS`；任一失败逐行打印 `[IREMAPPER-TARGET-REMAP] FAIL : ...` 并打印 `... SELFTEST: FAIL (checks=N, failed=M)`、exit 1。
2. `progress/round_2_agent_1.md`（本文件）。
3. 诊断用临时程序只在 `/tmp/sa2_1_diag/`（ASM tree 只读核验 + 挂载/ refmap 实验），**未**进仓库。

## COMPILE
```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa2_1_classes && mkdir -p /tmp/sa2_1_classes && \
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa2_1_classes src/nexus/selftest/IRemapperTargetRemapSelfTest.java
javac exit=0   （仅 Note: deprecated/unchecked 提示，来自既有源码）
```

## RUN
命令（dist jar 为 05:49 最新构建，与源码同时刻；`build/classes` 变体结果逐行一致）：
```
java -cp "/tmp/sa2_1_classes:dist/nexus-loader.jar:lib/*" -Dnexus.side=client \
     -Dnexus.selftest.clientJar=real_client/1.21.1/client-1.21.1.jar nexus.selftest.IRemapperTargetRemapSelfTest
exit=1
```
输出全文（dist jar 变体）：
```
[IREMAPPER-TARGET-REMAP] ok   : client jar exists: /home/z/my-project/nexus-main/real_client/1.21.1/client-1.21.1.jar
[IREMAPPER-TARGET-REMAP] info : isolated host: clientJar=client-1.21.1.jar, version=1.21.1 (version.json id), side=client, expected TitleScreen=fof, init=aT_, remapRefMap(before boot)=null
[IREMAPPER-TARGET-REMAP] ok   : obfuscated host class visible via isolated loader before boot: fof.class (12492B)
[IREMAPPER-TARGET-REMAP] ok   : classfile scanner parsed original fof.aT_()V (17 distinct call sites)
[IREMAPPER-TARGET-REMAP] ok   : original aT_()V has no nexus$onInit handler call (pre-condition)
[2027-01-02 06:19:09.025Z] [INFO] [NexusLoader] F3 GUI target registered: fof.aT_() for 1.21.1 (applied by MixinTitleScreen_* via TitleScreenConfigPlugin)
[2027-01-02 06:19:09.028Z] [INFO] [NexusLoader] DedicatedServer target registered: apn for 1.21.1 (applied by MixinDedicatedServer_* via TitleScreenConfigPlugin)
[2027-01-02 06:19:09.028Z] [INFO] [NexusLoader] mixin.env.compatLevel pinned to JAVA_17 (kernel boot requirement, user override respected)
[2027-01-02 06:19:09.079Z] [INFO] [NexusLoader] FabricLauncherBase properties pre-initialized for fork GlobalProperties bridge
[2027-01-02 06:19:09.083Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusServiceBootstrap.bootstrap :: bootstrap()
[2027-01-02 06:19:09.083Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isValid :: isValid()
[2027-01-02 06:19:09.108Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.prepare :: prepare()
[2027-01-02 06:19:09.130Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.checkEnv :: checkEnv(Object)
[06:19:09] [mixin/INFO] SpongePowered MIXIN Subsystem Version=0.8.7 Source=file:/home/z/my-project/nexus-main/lib/sponge-mixin.jar Service=Nexus Env=CLIENT
[2027-01-02 06:19:09.140Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.getAuditTrail :: getAuditTrail()
[2027-01-02 06:19:09.141Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.getAuditTrail :: getAuditTrail()
[2027-01-02 06:19:09.171Z] [INFO] [NexusLoader] Mixin transformer captured: org.spongepowered.asm.mixin.transformer.MixinTransformer
[2027-01-02 06:19:09.171Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.beginPhase :: beginPhase()
[06:19:09] [mixin/DEBUG] Initialising Mixin Platform Manager
[06:19:09] [mixin/DEBUG] Adding mixin platform agents for container ContainerHandleURI(file:/tmp/sa2_1_classes/)
[06:19:09] [mixin/DEBUG] Instancing new MixinPlatformAgentDefault for ContainerHandleURI(file:/tmp/sa2_1_classes/)
[06:19:09] [mixin/DEBUG] MixinPlatformAgentDefault accepted container ContainerHandleURI(file:/tmp/sa2_1_classes/)
[06:19:09] [mixin/DEBUG] Instancing new MixinPlatformAgentDefault for ContainerHandleURI(file:/tmp/sa2_1_classes/)
[06:19:09] [mixin/DEBUG] MixinPlatformAgentDefault accepted container ContainerHandleURI(file:/tmp/sa2_1_classes/)
[06:19:09] [mixin/DEBUG] Processing prepare() for PlatformAgent[MixinPlatformAgentDefault:ContainerHandleURI(file:/tmp/sa2_1_classes/)]
[06:19:09] [mixin/DEBUG] Processing prepare() for PlatformAgent[MixinPlatformAgentDefault:ContainerHandleURI(file:/tmp/sa2_1_classes/)]
[2027-01-02 06:19:09.175Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.init :: init()
[2027-01-02 06:19:09.175Z] [INFO] [NexusLoader] mixin.env.remapRefMap pinned to true (V9.7 IRemapper target-remap path)
[2027-01-02 06:19:09.619Z] [INFO] [NexusLoader] [NEXUS] Runtime IRemapper active: 119771 mappings (8305 classes, 111466 members), host=1.21.1
[NexusLoader] TitleScreen trampoline kernel loader armed (app)
[2027-01-02 06:19:09.695Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.checkEnv :: checkEnv(Object)
[2027-01-02 06:19:09.795Z] [INFO] [NexusLoader] title shard registered: nexus-title-mojmap.mixins.json (V9.7 IRemapper path: targets remapped net.minecraft.client.gui.screens.TitleScreen -> fof, init -> 1.21.1; obf shard NOT registered — single-injection invariant)
[2027-01-02 06:19:09.795Z] [INFO] [NexusLoader] presence mixins SKIPPED (obfuscated host=1.21.1 — versioned capture shard (nexus-server-obf) active)
[2027-01-02 06:19:09.804Z] [INFO] [NexusLoader] presence config NOT registered (no side-appropriate mojmap presence target visible, host=version=1.21.1, side=CLIENT, obfTitle=fof, obfDedicated=apn, mojmapTitle=false — obf-host capture stays with nexus-server-obf shard + SideDetector channels)
[2027-01-02 06:19:09.804Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.beginPhase :: beginPhase()
[2027-01-02 06:19:09.805Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.checkEnv :: checkEnv(Object)
[2027-01-02 06:19:09.805Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.beginPhase :: beginPhase()
[2027-01-02 06:19:09.805Z] [INFO] [NexusLoader] Mixin phases advanced INIT -> DEFAULT (FabricLauncherBase.finishMixinBootstrapping pattern)
[2027-01-02 06:19:09.805Z] [INFO] [NexusLoader] Mixin subsystem BOOTED via NexusServiceBootstrap/NexusMixinService (standalone service, shards=[nexus-title-mojmap.mixins.json, nexus.mixins.json])
[IREMAPPER-TARGET-REMAP] ok   : MixinSupport.boot() -> isActive() (transformer captured, boot not degraded)
[IREMAPPER-TARGET-REMAP] ok   : NexusIRemapper.active() != null
[IREMAPPER-TARGET-REMAP] ok   : NexusIRemapper.mappingCount() = 119771 (>= 1000, SA-1.1 full table expected)
[IREMAPPER-TARGET-REMAP] ok   : marker absent before transform: [NEXUS] Mixin applied to fof
[06:19:09] [mixin/DEBUG] Preparing mixins for MixinEnvironment[DEFAULT]
[06:19:09] [mixin/DEBUG] Selecting config nexus.mixins.json
[06:19:09] [mixin/DEBUG] Selecting config nexus-title-mojmap.mixins.json
[2027-01-02 06:19:09.843Z] [INFO] [NexusLoader] TitleScreenConfigPlugin loaded (package=nexus.mixin.client; host-visibility-gated F3 GUI mixins)
[06:19:09] [mixin/DEBUG] Remapping refMap nexus-title-mojmap.refmap.json using remapper chain
[06:19:09] [mixin/DEBUG] Preparing nexus.mixins.json (1)
[2027-01-02 06:19:09.898Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-02 06:19:09.899Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[06:19:09] [mixin/DEBUG] Preparing nexus-title-mojmap.mixins.json (1)
[2027-01-02 06:19:09.902Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-02 06:19:09.904Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-02 06:19:09.905Z] [INFO] [NexusLoader] F3 GUI mixin gate: nexus.mixin.client.MixinTitleScreen target=net.minecraft.client.gui.screens.TitleScreen -> APPLY (V9.7 IRemapper remap path: net.minecraft.client.gui.screens.TitleScreen -> fof)
[2027-01-02 06:19:09.906Z] [INFO] [NexusLoader] [NEXUS] Runtime IRemapper alias: net/minecraft/client/gui/screens/TitleScreen.class -> fof.class (mojmap name transparently resolved to obf host class)
[2027-01-02 06:19:09.914Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.acceptTargets :: acceptTargets(Set,Set)
[06:19:09] [mixin/DEBUG] Registering new injector for @Inject with org.spongepowered.asm.mixin.injection.struct.CallbackInjectionInfo
[06:19:09] [mixin/DEBUG] Registering new injector for @ModifyArg with org.spongepowered.asm.mixin.injection.struct.ModifyArgInjectionInfo
[06:19:09] [mixin/DEBUG] Registering new injector for @ModifyArgs with org.spongepowered.asm.mixin.injection.struct.ModifyArgsInjectionInfo
[06:19:09] [mixin/DEBUG] Registering new injector for @Redirect with org.spongepowered.asm.mixin.injection.struct.RedirectInjectionInfo
[06:19:09] [mixin/DEBUG] Registering new injector for @ModifyVariable with org.spongepowered.asm.mixin.injection.struct.ModifyVariableInjectionInfo
[06:19:09] [mixin/DEBUG] Registering new injector for @ModifyConstant with org.spongepowered.asm.mixin.injection.struct.ModifyConstantInjectionInfo
[2027-01-02 06:19:09.942Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.getAuditTrail :: getAuditTrail()
[06:19:09] [mixin/DEBUG] Mixing MixinTitleScreen from nexus-title-mojmap.mixins.json into fof
[06:19:09] [mixin/DEBUG] nexus-title-mojmap.mixins.json:MixinTitleScreen from mod (unknown): Class version 65 required is higher than the class version supported by the current version of Mixin (JAVA_17 supports class version 61)
[2027-01-02 06:19:09.989Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.preApply :: preApply(String,ClassNode,String,IMixinInfo)
[2027-01-02 06:19:09.990Z] [INFO] [NexusLoader] F3 GUI mixin applying: nexus.mixin.client.MixinTitleScreen -> fof
[2027-01-02 06:19:10.021Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.postApply :: postApply(String,ClassNode,String,IMixinInfo)
[2027-01-02 06:19:10.021Z] [INFO] [NexusLoader] F3 GUI mixin applied: nexus.mixin.client.MixinTitleScreen -> fof
[2027-01-02 06:19:10.079Z] [INFO] [NexusLoader] [NEXUS] Mixin applied to fof
[2027-01-02 06:19:10.094Z] [INFO] [NexusLoader] Mixin transform fof: 12492B -> 13055B (changed=true)
[IREMAPPER-TARGET-REMAP] ok   : MixinSupport.transform(fof) rewrote bytecode: 12492B -> 13055B
[IREMAPPER-TARGET-REMAP] ok   : log marker present after transform (NexusLogger.containsMarker): [NEXUS] Mixin applied to fof
[IREMAPPER-TARGET-REMAP] ok   : stdout capture contains: [NEXUS] Mixin applied to fof
[IREMAPPER-TARGET-REMAP] ok   : output is a class file (magic CAFEBABE)
[IREMAPPER-TARGET-REMAP] ok   : output constant pool contains injected handler name nexus$onInit (handler method merged from nexus.mixin.client.MixinTitleScreen)
[IREMAPPER-TARGET-REMAP] ok   : TitleScreenConfigPlugin postApply marker: F3 GUI mixin applied: nexus.mixin.client.MixinTitleScreen -> fof
[IREMAPPER-TARGET-REMAP] ok   : control: non-whitelisted class passes through unchanged (same byte[] reference)
[IREMAPPER-TARGET-REMAP] info : phase PREINIT remapper chain: size=1, contains NexusIRemapper=true
[IREMAPPER-TARGET-REMAP] info : phase INIT remapper chain: size=0, contains NexusIRemapper=false
[IREMAPPER-TARGET-REMAP] info : phase DEFAULT remapper chain: size=0, contains NexusIRemapper=false
[IREMAPPER-TARGET-REMAP] ok   : NexusIRemapper mounted on a MixinEnvironment RemapperChain (mounted phase=PREINIT)
[IREMAPPER-TARGET-REMAP] ok   : mounted chain [PREINIT].map(net.minecraft.client.gui.screens.TitleScreen) = fof (expected fof)
[IREMAPPER-TARGET-REMAP] ok   : mounted chain [PREINIT].mapMethodName(fof, init, ()V) = aT_ (expected aT_)
[IREMAPPER-TARGET-REMAP] ok   : NexusIRemapper.map(net.minecraft.client.gui.screens.TitleScreen) = fof (expected fof)
[IREMAPPER-TARGET-REMAP] ok   : NexusIRemapper.map(internal form) = fof
[IREMAPPER-TARGET-REMAP] ok   : NexusIRemapper.mapMethodName(net.minecraft.client.gui.screens.TitleScreen, init, ()V) = aT_ (expected aT_)
[IREMAPPER-TARGET-REMAP] ok   : NexusIRemapper.mapMethodName(fof, init, ()V) = aT_ (obf-owner key)
[IREMAPPER-TARGET-REMAP] info : registered mixin configs: [nexus-title-mojmap.mixins.json, nexus.mixins.json]
[IREMAPPER-TARGET-REMAP] ok   : title shard registered: nexus-title-mojmap.mixins.json (V9.7 IRemapper path)
[IREMAPPER-TARGET-REMAP] ok   : obf shard NOT registered: nexus-title-obf.mixins.json (single-injection invariant)
[IREMAPPER-TARGET-REMAP] ok   : title shard refMapper is RemappingReferenceMapper (remapRefMap=true + non-default refmap JSON): actual=org.spongepowered.asm.mixin.refmap.RemappingReferenceMapper, status=Using refmap nexus-title-mojmap.refmap.json
[IREMAPPER-TARGET-REMAP] info : RemappingReferenceMapper delegates to the DEFAULT environment's RemapperChain (identity=true of current)
[IREMAPPER-TARGET-REMAP] ok   : PREPARE resolved mixin target: getMixinsFor(fof) = 1 (expected >= 1)
[IREMAPPER-TARGET-REMAP] ok   : second boot() is a no-op (same remapper instance, mixin still active)
[IREMAPPER-TARGET-REMAP] ok   : current RemapperChain size unchanged after second boot() (0)
[IREMAPPER-TARGET-REMAP] FAIL : INJECTION VERIFIED IN BYTECODE: fof.aT_()V invokes a merged handler$...$nexus$onInit (actual call sites in aT_()V: [fof.b, fim$a.a, fof.a, fof.c, fgo.aJ, fgo.K, fhx.a, fjk.<init>, fjr.c, fiq.b, fof.m, fef.<init>, fiq.a, wz.c, fim.a, grn.a, fef.b])
[IREMAPPER-TARGET-REMAP] FAIL : MixinEnvironment.getCurrentEnvironment() [phase=DEFAULT].getRemappers() contains NexusIRemapper instance (chain size=0) -- configs/injectors read THIS chain
[IREMAPPER-TARGET-REMAP] FAIL : MixinConfig.remapClassName(nexus.mixin.client.MixinTitleScreen, net.minecraft.client.gui.screens.TitleScreen) = net/minecraft/client/gui/screens/TitleScreen (expected fof; same entry/context as MixinInfo.remapClassName during PREPARE)
IREMAPPER-TARGET-REMAP SELFTEST: FAIL (checks=31, failed=3)
```
`build/classes` 变体（`-cp "/tmp/sa2_1_classes:build/classes:lib/*"`，exit=1）失败行：
```
[IREMAPPER-TARGET-REMAP] FAIL : INJECTION VERIFIED IN BYTECODE: fof.aT_()V invokes a merged handler$...$nexus$onInit (actual call sites in aT_()V: [fof.b, fim$a.a, fof.a, fof.c, fgo.aJ, fgo.K, fhx.a, fjk.<init>, fjr.c, fiq.b, fof.m, fef.<init>, fiq.a, wz.c, fim.a, grn.a, fef.b])
[IREMAPPER-TARGET-REMAP] FAIL : MixinEnvironment.getCurrentEnvironment() [phase=DEFAULT].getRemappers() contains NexusIRemapper instance (chain size=0) -- configs/injectors read THIS chain
[IREMAPPER-TARGET-REMAP] FAIL : MixinConfig.remapClassName(nexus.mixin.client.MixinTitleScreen, net.minecraft.client.gui.screens.TitleScreen) = net/minecraft/client/gui/screens/TitleScreen (expected fof; same entry/context as MixinInfo.remapClassName during PREPARE)
IREMAPPER-TARGET-REMAP SELFTEST: FAIL (checks=31, failed=3)
```
SKIP 路径（不传 `-Dnexus.selftest.clientJar`，exit=0）：
```
[IREMAPPER-TARGET-REMAP] info : SKIP: -Dnexus.selftest.clientJar=<client jar> not set (point it at a real obfuscated client jar, e.g. real_client/1.21.1/client-1.21.1.jar, to run this check)
IREMAPPER-TARGET-REMAP SELFTEST: SKIP
```

## FINDINGS（自检暴露的 V9.7 缺陷，均有实证）
1. **"Mixin applied to fof" 是假阳性证据**：变换后 `fof` 新增了处理器方法 `handler$zzb000$nexus$onInit(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V`（+563B，所以 bytes changed），但 `aT_()V` 内没有任何 `invoke* fof.handler$...$nexus$onInit`。两种独立方法核验一致：自检的 JDK-only 扫描器（变换前后 `aT_()V` 调用点集合相同：`fof.b, fim$a.a, fof.a, fof.c, fgo.aJ, fgo.K, fhx.a, fjk.<init>, fjr.c, fiq.b, fof.m, fef.<init>, fiq.a, wz.c, fim.a, grn.a, fef.b`）与 `/tmp` 的 ASM tree 只读扫描。真实客户端 `results/real_gui/real_client_gui.out` 中 `grep -c NEXUS-GUI-PROOF` 为 0——按钮从未真正加入。
2. **挂载 phase 错位**：`activate()` 在 `boot()` 内、`gotoPhase(DEFAULT)` 之前调用 `getCurrentEnvironment()`，此时是 PREINIT 环境；实测三链：PREINIT size=1（含 NexusIRemapper）、INIT size=0、DEFAULT size=0。配置/注入器只读 DEFAULT 链（`RemappingReferenceMapper.remapper` 即 DEFAULT 链，自检 identity 核验），因此 `MixinConfig.remapClassName(nexus.mixin.client.MixinTitleScreen, net.minecraft.client.gui.screens.TitleScreen)` 原样返回 `net/minecraft/client/gui/screens/TitleScreen`。
3. **仅修挂载 phase 仍不够**（实验：boot 后手工 `getDefaultEnvironment().getRemappers().add(active)`）：目标类名经 refmap 路径改为 fof、alias 行消失，但 `init` 仍无法解析、仍无 handler 调用——因为注入器选择器走 `AnnotatedMethodInfo.remap` → `RemappingReferenceMapper.remap(ctx, "init()V")` → refmap JSON（空）→ `RemapperChain.map("init()V")`（类名映射，`NexusIRemapper.map("init()V")` 必然直通）；`RemapperChain.mapMethodName` 的唯一调用点是 `MixinTargetContext.findRemappedMethod`，而它只被 `MixinPreProcessorStandard`（@Shadow 成员）调用。
4. refmap JSON 实验（三种格式：`{"mappings":{"searge":{...}}}`、平铺 mappings、mappings+data；并试 `-Dmixin.env.obfuscationType=searge`）：JSON 均被加载（`status=Using refmap ...`）但 `remap(mixin, "init()V")` 仍原样返回，`getContext()`/`getRefmapObfuscationContext()` 均为 null——该 fork 实际读取的 refmap 上下文格式未查明，不宜作为已验证修法。
5. 通过项证明的正面事实：纯 JVM 内 `MixinSupport.boot()` 成功（transformer 捕获、title shard 走 IRemapper path 注册、obf shard 未注册、presence 跳过）、IRemapper 全量表 119,771 条挂载、链式分发 `map(TitleScreen)=fof`/`mapMethodName(fof,init,()V)=aT_` 正确、refmap 被包装为 `RemappingReferenceMapper`、幂等守卫有效、白名单外类直通。

## REQUESTS
1. `NexusIRemapper.activate()`：改为挂到 `MixinEnvironment.getDefaultEnvironment().getRemappers()`（`Mixins.addConfiguration` 恒把配置建在 DEFAULT 环境），或同时挂 PREINIT/INIT/DEFAULT 三链；同步修正任务规格里"getCurrentEnvironment() 链可查到"的措辞（本自检已同时断言两件事，修法落地后无需改动自检）。
2. 让 `@Inject(method="init()V")` 的目标在混淆宿主上真正可解析——三选一并以本自检 `INJECTION VERIFIED IN BYTECODE` 转绿为准：(a) 查明该 sponge-mixin fork 实际读取的 refmap 上下文，生成带 `init()V -> aT_()V`、`TitleScreen -> fof` 的真实 refmap JSON；(b) 混淆宿主上在 (a) 验证前继续注册 obf shard（`nexus-title-obf.mixins.json`，硬 obf 目标直击 `fof.aT_`），不要用 mojmap shard 替换它；(c) 让 `NexusIRemapper.map(String)` 识别 `name+desc` 形态选择器并转 `mapMethodName`（侵入 remapper 语义，需评估副作用）。
3. `nexus-title-mojmap.mixins.json`：`injectors.defaultRequire` 由 0 改为 1（或该 `@Inject` 标 `require = 1`），让"目标未解析/零注入"变成硬错误而不是静默合并孤儿 handler。
4. 验收口径：`scripts/real_client_gui_test.sh`/acceptance 以 `Mixin applied to fof` 作为注入证据是假阳性（见 FINDINGS 1），应改为断言 `[NEXUS-GUI-PROOF]`（处理器真正执行）；纯 JVM 侧以本自检 PASS 为准。
5. 本自检可纳入回归：`java -cp "build/classes:lib/*" -Dnexus.side=client -Dnexus.selftest.clientJar=real_client/1.21.1/client-1.21.1.jar nexus.selftest.IRemapperTargetRemapSelfTest`（无 client jar 时自动 SKIP，exit 0）。
