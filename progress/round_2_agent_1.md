# Round 2 Agent 1 (SA-2.1) — Mixin 运行时重映射深化

STATUS: DONE

## 任务 A：mojmap mixin 路由核验 —— 已修复并验证
- 核验结论：`MixinTitleScreen`（mojmap 目标版）此前**未路由** TitleScreenHook——
  处理器内联反射创建按钮且使用 `java.lang.reflect.Proxy`（V9.3 起在已签名宿主
  Button 包上会触发 SecurityException，TitleScreenHook 早已改为 ASM 生成实现类），
  也不打 `[NEXUS-GUI-PROOF]` 特征日志，与 V* 混淆版行为不等价。
- 修复：`src/nexus/mixin/client/MixinTitleScreen.java` 重写——处理器体改为
  `TitleScreenHook.onInit(this)`，与五个 V* 混淆版（MixinTitleScreen_V1_16_5 /
  V1_18_2 / V1_20_4 / V1_21_1 / V24W06A）完全一致；mojmap/obf 宿主现在都走
  TitleScreenHook 双路径（obf 映射完整→obf 名；缺失/不可见→mojmap 兜底）并统一
  输出 `[NEXUS-GUI-PROOF]`。零编译期 MC 类引用约束保留。
- V* 五 mixin @Inject 与 titlescreen.properties 逐一核对一致（无改动）：
  doy/b、eeb/b、fdg/aN_、fof/aT_、fhk/aO_ ✓（并用真实 client-1.21.1.jar 的
  fof.class javap 实证 `protected void aT_()` 存在）。
- 等价性 JVM 级验证（临时 main /tmp/R2a1MojmapRoute，mojmap 桩宿主）：ALL PASS
  ——title-mojmap 分片注册（obf 分片不注册）、`Mixin applied to
  net.minecraft.client.gui.screens.TitleScreen`、verifyTitleScreen()=true、
  `[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: 1`。
  （期间发现一个桩侧假象：桩 Button 未 implements Renderable 会导致 injectButton
  失败、verifyTitleScreen 仅靠旧版 marker 分支"假通过"——修正桩后全绿；真实 MC
  Button 本就 implements Renderable，代码无问题。）

## 任务 B：tiny 成员表扩容 —— 44 → 203 条
- `data/mappings/` 现状：五宿主 server 映射**全量在场**（1.16.5/1.18.2/1.20.4/
  1.21.1/24w06a），client 映射只有 1.16.5 与 1.20.4（1.18.2/1.21.1/24w06a 无
  client 映射文件，1.21.1 client 只有 server 版）。
- `resources/nexus/obf/runtime_mappings.tiny` 由脚本从官方 ProGuard 映射生成
  （脚本在 /home/z/r2a1tmp/build_tiny.py，不入仓库；逐行回溯文件:行号清单在
  /home/z/r2a1tmp/tiny_trace.txt，159 条新抽取全部单命中断言，绝无臆造）：
  - 1.16.5：+TitleScreen 成员（tick/render/isPauseScreen/shouldCloseOnEsc +
    splash/panorama/fading）+ DedicatedServer 20 方法 + 6 字段（initServer/stopServer/
    tickChildren/isDedicatedServer/getServerIp/getServerPort/getServerName/
    getPlayerList/getProperties/onServerExit/handleConsoleInputs/runCommand/
    getPluginNames/hasGui/showGui/isHardcore/forceDifficulty/shouldRconBroadcast/
    isPublished/getOperatorUserPermissionLevel + settings/gui/rconThread/consoleInput/
    queryThreadGs4/rconConsoleSource）
  - 1.18.2/1.21.1/24w06a：DedicatedServer 同款成员（仅 server 映射可确证）
  - 1.20.4：TitleScreen 成员 + DedicatedServer 成员
  - 每版本 + DedicatedPlayerList/DedicatedServerProperties/DedicatedServerSettings
    类行（getPlayerList/getProperties 返回型 desc 重映射用）
  - 共 203 条 = 46 类 + 157 成员（≥150 达标）；成员 desc 为 mojmap 空间 JVM 描述符
    （与 mixin 配置声明空间一致）；真 TAB 分隔（od 实证）；`# version` 标记行齐全。
- 生成纪律：obf→mojmap 反向表全表无碰撞断言；同名 mojmap 成员多版本由 owner 消歧；
  协变桥接行（如 1.21.1 `64:64:PlayerList getPlayerList() -> ah`）不取、只取类内
  声明行（`339:339:DedicatedPlayerList getPlayerList() -> bs`）。
- 自验：Python 模拟 NexusIRemapper 解析语义 —— 203 条解析成功；五宿主各自前向
  消歧 doy/eeb/fdg/fof/fhk 全部正确；抽查 1.21.1/24w06a/1.16.5 成员行与原始映射
  文件逐行比对一致。NexusIRemapper 加载逻辑未改（读文件）。

## 任务 C：IRemapper 反向一致 + selfTest —— 已实现
- `src/nexus/translate/NexusIRemapper.java` 新增 `public static String selfTest()`
  （纯 JVM、不挂载、不触碰 MixinEnvironment）：断言 fof→TitleScreen→fof 往返
  （unmap/map 双形态）、mapDesc/unmapDesc 双向（fof 与 apn）、未知名/未知成员/
  null/空输入一律原样直通绝不抛异常、owner 作用域成员消歧（fof::init→aT_、
  doy::init→b、DedicatedServer::initServer→e）、desc 不匹配回退、表 ≥150 条。
  打印并返回单行 `[NEXUS] IRemapper selftest PASS/FAIL: <详情>`。
- 实测：`[NEXUS] IRemapper selftest PASS: entries=203, fof<->TitleScreen roundtrip ok,
  desc map/unmap ok (fof/apn), unknown passthrough ok, owner-scoped members ok
  (fof.aT_/doy.b/apn.e)`（exit 0）。
- 形态语义文档化：短 obf 名（无点号）unmap 返回 internal（斜杠）形态 mojmap 名
  ——Mixin 变换器域工作名即 internal 形态，unmapDesc 内部拼装同源；selfTest 按
  此断言（R1 实现语义未改，仅断言面修正）。

## 任务 D：分片注册验证（纯 JVM 级，真实 client-1.21.1.jar）—— ALL PASS
- 临时 main：/tmp/R2a1Verify.java（不入仓库；clean-room 重跑两次结果 byte-identical）。
  运行：`java -cp "/tmp/r2a1:resources:lib/*:versions/1.21.1/client-1.21.1.jar"
  R2a1Verify`。
- 断言全过：宿主检测=1.21.1（VersionDetector L4 classpath 文件名+L5 真实 jar 内嵌
  version.json）；仅注册 nexus-title-obf.mixins.json（mojmap 分片不注册）；
  `[NEXUS] Runtime IRemapper active: 203 mappings, host=1.21.1`；真实 fof.class
  （12492B，来自真实 jar）经 MixinSupport.transform 织入（12492B→13110B），
  `MixinTitleScreen_V1_21_1 -> fof` 应用、`[NEXUS] Mixin applied to fof` 打印、
  织入字节码实证引用 nexus/gui/TitleScreenHook + nexus$onInit；全进程输出
  **无 "was not found" / 无 "MixinApplyError"**。
- 完整输出（112 行，/tmp/r2a1-verify-final.log）：

```
[NEXUS] IRemapper selftest PASS: entries=203, fof<->TitleScreen roundtrip ok, desc map/unmap ok (fof/apn), unknown passthrough ok, owner-scoped members ok (fof.aT_/doy.b/apn.e)
[PASS] IRemapper selfTest PASS
[PASS] host detection = 1.21.1
[2027-01-01 11:33:05.936Z] [INFO] [NexusLoader] F3 GUI target registered: fof.aT_() for 1.21.1 (applied by MixinTitleScreen_* via TitleScreenConfigPlugin)
[2027-01-01 11:33:05.941Z] [INFO] [NexusLoader] DedicatedServer target registered: apn for 1.21.1 (applied by MixinDedicatedServer_* via TitleScreenConfigPlugin)
[2027-01-01 11:33:05.941Z] [INFO] [NexusLoader] mixin.env.compatLevel pinned to JAVA_17 (kernel boot requirement, user override respected)
[2027-01-01 11:33:05.997Z] [INFO] [NexusLoader] FabricLauncherBase properties pre-initialized for fork GlobalProperties bridge
[2027-01-01 11:33:06.006Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusServiceBootstrap.bootstrap :: bootstrap()
[2027-01-01 11:33:06.007Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isValid :: isValid()
[2027-01-01 11:33:06.027Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.prepare :: prepare()
[2027-01-01 11:33:06.046Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.checkEnv :: checkEnv(Object)
[11:33:06] [mixin/INFO] SpongePowered MIXIN Subsystem Version=0.8.7 Source=file:/home/z/my-project/nexus-main/lib/sponge-mixin.jar Service=Nexus Env=SERVER
[2027-01-01 11:33:06.056Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.getAuditTrail :: getAuditTrail()
[2027-01-01 11:33:06.057Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.getAuditTrail :: getAuditTrail()
[2027-01-01 11:33:06.063Z] [INFO] [NexusLoader] Mixin transformer captured: org.spongepowered.asm.mixin.transformer.MixinTransformer
[2027-01-01 11:33:06.064Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.beginPhase :: beginPhase()
[11:33:06] [mixin/DEBUG] Initialising Mixin Platform Manager
[11:33:06] [mixin/DEBUG] Adding mixin platform agents for container ContainerHandleURI(file:/tmp/r2a1/)
[11:33:06] [mixin/DEBUG] Instancing new MixinPlatformAgentDefault for ContainerHandleURI(file:/tmp/r2a1/)
[11:33:06] [mixin/DEBUG] MixinPlatformAgentDefault accepted container ContainerHandleURI(file:/tmp/r2a1/)
[11:33:06] [mixin/DEBUG] Instancing new MixinPlatformAgentDefault for ContainerHandleURI(file:/tmp/r2a1/)
[11:33:06] [mixin/DEBUG] MixinPlatformAgentDefault accepted container ContainerHandleURI(file:/tmp/r2a1/)
[11:33:06] [mixin/DEBUG] Processing prepare() for PlatformAgent[MixinPlatformAgentDefault:ContainerHandleURI(file:/tmp/r2a1/)]
[11:33:06] [mixin/DEBUG] Processing prepare() for PlatformAgent[MixinPlatformAgentDefault:ContainerHandleURI(file:/tmp/r2a1/)]
[2027-01-01 11:33:06.068Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.init :: init()
[2027-01-01 11:33:06.097Z] [INFO] [NexusLoader] [NEXUS] Runtime IRemapper active: 203 mappings, host=1.21.1
[2027-01-01 11:33:06.098Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.checkEnv :: checkEnv(Object)
[2027-01-01 11:33:06.142Z] [INFO] [NexusLoader] title shard registered: nexus-title-obf.mixins.json (obf host, TitleScreen=fof, target=1.21.1; mojmap shard NOT registered)
[2027-01-01 11:33:06.143Z] [INFO] [NexusLoader] server shard registered: nexus-server-obf.mixins.json (side=SERVER, obf DedicatedServer target=apn)
[2027-01-01 11:33:06.147Z] [INFO] [NexusLoader] presence config NOT registered (no side-appropriate mojmap presence target visible, host=version=1.21.1, side=SERVER, obfTitle=fof, obfDedicated=apn, mojmapTitle=false — obf-host capture stays with nexus-server-obf shard + SideDetector channels)
[2027-01-01 11:33:06.148Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.beginPhase :: beginPhase()
[2027-01-01 11:33:06.148Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.checkEnv :: checkEnv(Object)
[2027-01-01 11:33:06.148Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.beginPhase :: beginPhase()
[2027-01-01 11:33:06.149Z] [INFO] [NexusLoader] Mixin phases advanced INIT -> DEFAULT (FabricLauncherBase.finishMixinBootstrapping pattern)
[2027-01-01 11:33:06.149Z] [INFO] [NexusLoader] Mixin subsystem BOOTED via NexusServiceBootstrap/NexusMixinService (standalone service, shards=[nexus-server-obf.mixins.json, nexus.mixins.json, nexus-title-obf.mixins.json])
[PASS] title shard registered: nexus-title-obf.mixins.json
[PASS] mojmap title shard NOT registered
[PASS] IRemapper mounted instance != null
[PASS] IRemapper active log host=1.21.1
[PASS] IRemapper mapping count >= 150
[R2a1Verify] real fof.class bytes: 12492B
[11:33:06] [mixin/DEBUG] Preparing mixins for MixinEnvironment[DEFAULT]
[11:33:06] [mixin/DEBUG] Selecting config nexus.mixins.json
[11:33:06] [mixin/DEBUG] Selecting config nexus-title-obf.mixins.json
[2027-01-01 11:33:06.155Z] [INFO] [NexusLoader] TitleScreenConfigPlugin loaded (package=nexus.mixin.client.titlescreen; host-visibility-gated F3 GUI mixins)
[2027-01-01 11:33:06.155Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.getRefMapperConfig :: getRefMapperConfig()
[11:33:06] [mixin/DEBUG] Selecting config nexus-server-obf.mixins.json
[2027-01-01 11:33:06.155Z] [INFO] [NexusLoader] TitleScreenConfigPlugin loaded (package=nexus.mixin.server.dedicated; host-visibility-gated F3 GUI mixins)
[2027-01-01 11:33:06.156Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.getRefMapperConfig :: getRefMapperConfig()
[11:33:06] [mixin/DEBUG] Preparing nexus.mixins.json (1)
[2027-01-01 11:33:06.225Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.225Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[11:33:06] [mixin/DEBUG] Preparing nexus-title-obf.mixins.json (5)
[2027-01-01 11:33:06.230Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.231Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.240Z] [INFO] [NexusLoader] F3 GUI mixin gate: nexus.mixin.client.titlescreen.MixinTitleScreen_V1_16_5 target=doy -> skip
[2027-01-01 11:33:06.241Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.241Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.248Z] [INFO] [NexusLoader] F3 GUI mixin gate: nexus.mixin.client.titlescreen.MixinTitleScreen_V1_18_2 target=eeb -> skip
[2027-01-01 11:33:06.249Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.250Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.257Z] [INFO] [NexusLoader] F3 GUI mixin gate: nexus.mixin.client.titlescreen.MixinTitleScreen_V1_20_4 target=fdg -> skip
[2027-01-01 11:33:06.257Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.258Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.266Z] [INFO] [NexusLoader] F3 GUI mixin gate: nexus.mixin.client.titlescreen.MixinTitleScreen_V1_21_1 target=fof -> APPLY
[2027-01-01 11:33:06.267Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.267Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.298Z] [INFO] [NexusLoader] F3 GUI mixin gate: nexus.mixin.client.titlescreen.MixinTitleScreen_V24W06A target=fhk -> skip
[11:33:06] [mixin/DEBUG] Preparing nexus-server-obf.mixins.json (5)
[2027-01-01 11:33:06.306Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.306Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.314Z] [INFO] [NexusLoader] Mixin gate: nexus.mixin.server.dedicated.MixinDedicatedServer_V1_16_5 target=zg -> skip
[2027-01-01 11:33:06.315Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.315Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.322Z] [INFO] [NexusLoader] Mixin gate: nexus.mixin.server.dedicated.MixinDedicatedServer_V1_18_2 target=acx -> skip
[2027-01-01 11:33:06.323Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.323Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.329Z] [INFO] [NexusLoader] Mixin gate: nexus.mixin.server.dedicated.MixinDedicatedServer_V1_20_4 target=ama -> skip
[2027-01-01 11:33:06.331Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.331Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.343Z] [INFO] [NexusLoader] Mixin gate: nexus.mixin.server.dedicated.MixinDedicatedServer_V1_21_1 target=apn -> APPLY
[2027-01-01 11:33:06.345Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.registerInvalidClass :: registerInvalidClass(String)
[2027-01-01 11:33:06.346Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.isClassLoaded :: isClassLoaded(String)
[2027-01-01 11:33:06.396Z] [INFO] [NexusLoader] Mixin gate: nexus.mixin.server.dedicated.MixinDedicatedServer_V24W06A target=aoc -> skip
[2027-01-01 11:33:06.401Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.acceptTargets :: acceptTargets(Set,Set)
[2027-01-01 11:33:06.401Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.acceptTargets :: acceptTargets(Set,Set)
[11:33:06] [mixin/DEBUG] Registering new injector for @Inject with org.spongepowered.asm.mixin.injection.struct.CallbackInjectionInfo
[11:33:06] [mixin/DEBUG] Registering new injector for @ModifyArg with org.spongepowered.asm.mixin.injection.struct.ModifyArgInjectionInfo
[11:33:06] [mixin/DEBUG] Registering new injector for @ModifyArgs with org.spongepowered.asm.mixin.injection.struct.ModifyArgsInjectionInfo
[11:33:06] [mixin/DEBUG] Registering new injector for @Redirect with org.spongepowered.asm.mixin.injection.struct.RedirectInjectionInfo
[11:33:06] [mixin/DEBUG] Registering new injector for @ModifyVariable with org.spongepowered.asm.mixin.injection.struct.ModifyVariableInjectionInfo
[11:33:06] [mixin/DEBUG] Registering new injector for @ModifyConstant with org.spongepowered.asm.mixin.injection.struct.ModifyConstantInjectionInfo
[11:33:06] [mixin/DEBUG] Prepared 3 mixins in 0.280 sec (93.3ms avg) (0ms load, 0ms transform, 0ms plugin)
[2027-01-01 11:33:06.444Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.NexusMixinService.getAuditTrail :: getAuditTrail()
[11:33:06] [mixin/DEBUG] Mixing MixinTitleScreen_V1_21_1 from nexus-title-obf.mixins.json into fof
[11:33:06] [mixin/DEBUG] nexus-title-obf.mixins.json:MixinTitleScreen_V1_21_1 from mod (unknown): Class version 65 required is higher than the class version supported by the current version of Mixin (JAVA_17 supports class version 61)
[2027-01-01 11:33:06.464Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.preApply :: preApply(String,ClassNode,String,IMixinInfo)
[2027-01-01 11:33:06.464Z] [INFO] [NexusLoader] F3 GUI mixin applying: nexus.mixin.client.titlescreen.MixinTitleScreen_V1_21_1 -> fof
[11:33:06] [mixin/DEBUG] nexus-title-obf.mixins.json:MixinTitleScreen_V1_21_1 from mod (unknown)->@Inject::nexus$onInit(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V doesn't use it's CallbackInfo
[11:33:06] [mixin/DEBUG] nexus-title-obf.mixins.json:MixinTitleScreen_V1_21_1 from mod (unknown)->@Inject::nexus$onInit(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V has 0 override(s) in child classes
[11:33:06] [mixin/DEBUG] nexus-title-obf.mixins.json:MixinTitleScreen_V1_21_1 from mod (unknown)->@Inject::nexus$onInit(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V won't be passed a CallbackInfo as a result
[2027-01-01 11:33:06.523Z] [INFO] [NexusLoader] BehaviorProbe: nexus.mixin.TitleScreenConfigPlugin.postApply :: postApply(String,ClassNode,String,IMixinInfo)
[2027-01-01 11:33:06.524Z] [INFO] [NexusLoader] F3 GUI mixin applied: nexus.mixin.client.titlescreen.MixinTitleScreen_V1_21_1 -> fof
[2027-01-01 11:33:06.555Z] [INFO] [NexusLoader] [NEXUS] Mixin applied to fof
[2027-01-01 11:33:06.565Z] [INFO] [NexusLoader] Mixin transform fof: 12492B -> 13110B (changed=true)
[PASS] fof transform changed bytes
[PASS] log: [NEXUS] Mixin applied to fof
[PASS] log: MixinTitleScreen_V1_21_1 -> fof applied
[PASS] woven fof references nexus/gui/TitleScreenHook
[PASS] woven fof contains injected handler nexus$onInit
[R2a1Verify] RESULT: ALL PASS
```
- 环境注记：JVM 级验证器跑在 system classpath 上，getSideName 走 SERVER 兜底
  （hostClassLoader()==null）→ server-obf 分片同注册（apn 在真实客户端 jar 内
  可见、其 mixin 门控 APPLY，但验证器未请求 apn 变换）；真实客户端启动时经
  sun.java.command 判 CLIENT，行为不变。Env=SERVER 仅本验证器场景。

## 验证（不跑 build.sh / 不进游戏）
- 编译（build.sh 同款 `-proc:none`，Mixin 注解处理器对 obf 目标名必然报
  "target could not be found"，build.sh 自身用 `-n` 绕过）：
  `tools/jdk21/bin/javac -encoding UTF-8 -proc:none -nowarn -cp "lib/*"
  -sourcepath src -d /tmp/r2a1 <全部改动文件 + 整棵 mixin 树 + gui/translate/hooks>` 
  = 0 error；clean-room 重编译 + 重跑两轮结果完全一致。
- selfTest 独立运行 exit 0；mojmap 桩路由等价测试（/tmp/R2a1MojmapRoute）ALL PASS；
  Task D 真实 jar 验证 ALL PASS ×2（输出 byte-identical）。

## 改动清单
- 修改：`src/nexus/mixin/client/MixinTitleScreen.java`（任务 A：处理器统一路由
  TitleScreenHook.onInit(this)，与 V* 版行为等价；删除内联 Proxy 反射注入体）
- 修改：`resources/nexus/obf/runtime_mappings.tiny`（任务 B：44 → 203 条 =
  46 类 + 157 成员；真 TAB；逐行可回溯 data/mappings 官方 ProGuard 映射）
- 修改：`src/nexus/translate/NexusIRemapper.java`（任务 C：新增
  `public static String selfTest()`；加载/映射逻辑零改动）
- 未动（核验一致）：`src/nexus/mixin/client/titlescreen/*.java`（五 V* mixin
  与 titlescreen.properties 一致）、`resources/nexus/obf/titlescreen.properties`、
  `resources/nexus*.mixins.json`、`src/nexus/mixin/MixinSupport.java`、
  `src/nexus/gui/TitleScreenHook.java`（SA-1.2 领地）
- 临时件（不入仓库）：/tmp/R2a1Verify.java、/tmp/R2a1MojmapRoute.java、
  /tmp/R2a1SelfTestRun.java、/home/z/r2a1tmp/build_tiny.py（+tiny_trace.txt）、
  /tmp/r2a1stubs/（mojmap 桩）、/tmp/r2a1-verify-final.log 等

## REQUESTS
1. data/mappings 缺 1.18.2 / 1.21.1 / 24w06a 的 **client** 映射——三宿主的
   TitleScreen 家族成员行仍只有 R1 摘要（init 等已核；tick/render 等无法确证故
   未加，宁缺毋错）。若后续官方 client 映射到位，可用同款脚本按 tiny_trace.txt
   模式补齐（脚本暂存 /home/z/r2a1tmp/build_tiny.py）。
2. mojmap 桩宿主上 TitleScreenHook 的 mojmap 兜底分支失败时仅打 INJECTED_MARKER
   不打 [NEXUS-GUI-PROOF] 且不落失败原因日志（TitleScreenHook 属 SA-1.2 领地，
   本轮只读）——建议属主在 mojmap-fallback catch 分支补 mojmapFailure 留痕，
   避免"marker-only 假通过"掩盖注入失败（本轮用 [NEXUS-GUI-PROOF] 断言已能抓住）。
3. 织入时 mixin DEBUG 有 "Class version 65 required is higher than ... (JAVA_17
   supports class version 61)" 提示（fork 对 JVMS65 字节码的信息级输出，应用
   实际成功）——非本轮引入，留观。
4. 扩表后 `soleMethodByName` 无 owner 查找面变大（如 tick→d 在表内全局唯一即
   会映射）——R1 既有保守语义（desc 守卫 + 歧义即弃），未改；若第三方 mixin
   出现 owner 缺省成员名误映射案例，再评估收紧。
5. R1 遗留 standalone 测试件 /home/z/r1a1test/R1a1ObfTest.java 硬编码
   "Runtime IRemapper active: 44 mappings" 断言——现为 203，该件非仓库验收面
   （仓库脚本不 grep 计数），仅提示后续如复跑需同步。
