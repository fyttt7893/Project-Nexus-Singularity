# Round 1 Agent 1 (SA-1.1) — Mixin 运行时重映射根治 + 配置分片

STATUS: DONE

## 交付（任务 A/B/C/D + 红线）

### 任务 A：Mixin 配置分片动态注册
- `resources/nexus.mixins.json` 瘦身：仅 SentinelMixin（required:false、JAVA_17、
  defaultRequire:0、去 plugin——Sentinel 零目标解析面，永不毒化）。
- 新建 `resources/nexus-title-obf.mixins.json`：package
  `nexus.mixin.client.titlescreen`，5 个 MixinTitleScreen_V*（obf targets，
  remap=false），plugin=TitleScreenConfigPlugin。
- 新建 `resources/nexus-title-mojmap.mixins.json`：package `nexus.mixin.client`，
  仅 MixinTitleScreen（mojmap 目标）。
- 新建 `resources/nexus-server-obf.mixins.json`：package
  `nexus.mixin.server.dedicated`（实读源码确认），5 个 MixinDedicatedServer_V*。
- `MixinSupport.boot()` 重写：`detectHostProfile()` 一次性快照（TitleScreenMappings/
  DedicatedServerMappings + VersionDetector + obf/mojmap 资源可见性；检测版本
  精确匹配 > 全版本 obf 类可见性扫描；obf 可见优先于 mojmap 桩——真实客户端
  类路径同含 agent 内置 mojmap 桩）。决策：obfTitle 可见→仅注册 title-obf 分片；
  mojmap 桩可见且无 obf→仅 title-mojmap；都不可见→都不注册+日志。
  side==SERVER 才注册 server-obf（bundler 宿主类晚可见，缺席目标按 required:false
  日志跳过——MixinInfo.handleTargetError 字节码实证不抛异常）。REGISTERED_CONFIGS
  集合防重复注册。presence 审计：同为 mojmap 目标 PREPARE 风险面 → 注册改为
  「side+目标可见性」门控（`presenceApplicable`），配置文件与
  PresenceConfigPlugin 语义未动；"presence mixins INSTALLED" 日志保留
  （acceptance_v8.sh 断言依赖）。
- `registerObfuscatedTargets()`：检测版本目标 + 可见性扫描命中目标统一入
  TRANSFORM_TARGETS 白名单。

### 任务 B：IRemapper 运行时重映射
- 新建 `src/nexus/translate/NexusIRemapper.java` 实现
  `org.spongepowered.asm.mixin.extensibility.IRemapper`（六方法）。
  javap 实证：IRemapper **不** extends IMixinInternal（独立接口）→ 不走
  offer(IMixinInternal)，按标准入口
  `MixinEnvironment.getCurrentEnvironment().getRemappers().add(...)` 挂载
  （RemapperChain.add，javap 确认）。方向：map*/mapDesc = mojmap→obf，
  unmap/unmapDesc = obf→mojmap；owner 作用域成员消歧（doy.b 与 eeb.b 不冲突）；
  desc 不匹配宁可不映射；未知一律原样返回、绝不抛异常。
- 新建 `resources/nexus/obf/runtime_mappings.tiny`（tiny v1：v1/official/named，
  c/m/f 行，44 条 = 31 类 + 13 成员；# version 标记行做前向消歧；**必须真实 TAB
  分隔**——工具写入会把 TAB 归一为空格导致解析 0 条，本轮已用 python 写入真 TAB，
  后续编辑者注意）。
- `-Dmixin.env.refMapRemappingFile=<外部tiny>` 覆盖内置表（缺失/损坏回退内置+告警）。
- 兜底层：`NexusMixinService.getResourceAsStream`（getClassBytes 经它）在 mojmap
  资源原生不可见时经 `NexusIRemapper.openAliasResource` 透明返回宿主 obf 字节
  （TitleScreen.class→fof.class），正向+反向、无递归、首次别名落日志。
- 挂载成功日志：`[NEXUS] Runtime IRemapper active: 44 mappings, host=1.21.1`
  （obf 宿主才挂载，避免 mojmap 桩宿主方向性错配）。

### 任务 C：verifySentinel 重入修复
- `MixinSupport.transform` 加 ThreadLocal 深度防护：变换路径内嵌套 transform 直接
  放行原始字节码（+告警日志）——ReEntrantTransformerError 入口级消解。
- 静态标记位 `sentinelWoven`：Sentinel 首次真实变换（字节码被改写）或端到端
  验证通过时置位；`verifySentinel` 后续只读标记返回 true，绝不重入变换路径。

### 任务 D：应用成功日志
- `transform()` 织入真实发生（result != bytes 引用比较，非长度弱信号）时打印
  `[NEXUS] Mixin applied to <目标类名>`（如 fof、nexus.core.Sentinel）。

### 红线（手写 ASM 残留删除）
- **`src/nexus/weaver/HostWeaver.java` 已删除**（DedicatedServerHook 手写 ASM
  注入 obf DedicatedServer + HostAccessPatcher 改 ResourceLocation 访问位——
  违反「严禁 ClassWriter/MethodVisitor 修改 net.minecraft/混淆类字节码」）。
- `NexusKernel`：删除 `nexus.weaver.HostWeaver.install(inst)` 调用。
- `HostBridge.dedicatedServer()`：删除 `HostWeaver.serverLoader()` 引用
  （系统加载器回退语义保留，捕获后自动切换宿主真实加载器）。
- 其余 ASM 用量审计：TitleScreenHook 仅**生成**自有类 nexus/gui/NexusOnPressImpl
  （SA-1.2 领地、只读、非 MC 字节码改写）；translate/load 系仅重映射/改写 **mod**
  类（bay 隔离管线）——均不触红线。src/nexus/mixin 与 src/nexus/gui 经
  code_review.sh gate7 规则复核无违规。

## 验证（不跑 build.sh / 不进游戏）
- 编译：`tools/jdk21/bin/javac -encoding UTF-8 -cp lib/* -sourcepath src` 编译全部
  R1-1 改动文件 + 整棵 src/nexus/mixin 树 = **通过**（0 error）。
- standalone 功能验证（4 套，全 PASS，不入树，工件在 /home/z/r1a1test 与 /tmp）：
  1. `R1a1RemapperTest`（16 断言）：表解析 44 条、map/unmap/mapDesc/unmapDesc/
     mapMethodName/mapFieldName 方向与 owner 消歧、desc 不匹配回退、未知原样、
     无版本+fof 可见消歧、歧义成员名不映射。
  2. `R1a1BootTest`（mojmap 桩宿主）：分片注册正确（title-mojmap+server-obf+
     presence+core）、verifySentinel 真实织入 PASS、二次调用静态标记位 PASS、
     verifyTitleScreen PASS、两条任务 D 日志均在。
  3. `R1a1ObfTest`（fof.class 可见+mojmap 桩同在=真实 1.21.1 客户端类路径模拟）：
     仅注册 title-obf 分片、`[NEXUS] Runtime IRemapper active: 44 mappings,
     host=1.21.1` 精确格式、fof 经真实 Mixin 管线织入字节变更 +
     `[NEXUS] Mixin applied to fof`、mojmap 分片绝不注册。
  4. `R1a1AliasTest`（无桩类路径）：mojmap TitleScreen.class 原生不可见 → 兜底层
     透明返回 fof.class 字节（CAFEBABE 校验）+ 别名日志；未知类返回 null。
  5. `R1a1ReentryTest`：首层变换织入、嵌套 transform 抑制（原始字节+告警日志）、
     防护释放后恢复。
- 混淆分析（javap）：MixinInfo.handleTargetError 实证 required:false 配置的
  目标缺失仅 WARN 跳过不抛——server-obb 分片 side 注册在 bundler 宿主安全。

## 改动清单
- 新增：`src/nexus/translate/NexusIRemapper.java`、
  `resources/nexus/obf/runtime_mappings.tiny`、`resources/nexus-title-obf.mixins.json`、
  `resources/nexus-title-mojmap.mixins.json`、`resources/nexus-server-obf.mixins.json`
- 修改：`resources/nexus.mixins.json`（瘦身）、`src/nexus/mixin/MixinSupport.java`
  （重写：分片注册+IRemapper 挂载+重入防护+静态标记+应用日志）、
  `src/nexus/mixin/NexusMixinService.java`（getResourceAsStream 兜底层）、
  `src/nexus/core/NexusKernel.java`（仅删 HostWeaver 调用）、
  `src/nexus/translate/HostBridge.java`（仅删 HostWeaver 引用）
- 删除：`src/nexus/weaver/HostWeaver.java`（红线 1 违规残留）
- 未动：`resources/nexus-presence.mixins.json`（注册侧门控）、
  `TitleScreenConfigPlugin.java`、`PresenceConfigPlugin.java`（语义保命）、
  `src/nexus/gui/**`（SA-1.2 领地只读）

## REQUESTS
1. `src/org/bukkit/**` 存在非 R1-1 的编译破损（PluginClassLoader.java:30/33、
   UnsafeValues.java:44 vs BlockData 构造器）且两次编译间错误集在变——疑似并行
   子代理编辑中；非本轮领地，需属主修复后全树构建才可过。
2. 历史注释/日志字符串仍提及 HostWeaver（PresenceConfigPlugin:24,51、
   SideDetector:19,24,216、MixinClientPresence/MixinDedicatedServerPresence 头注）：
   语义按任务要求未动，建议集成阶段统一清理措辞。
3. `runtime_mappings.tiny` 的 literal/add/narrationField 等 owner 未知或 desc
   无法核实的成员未入表（宁缺毋错）；后续可从官方 Proguard 映射补全。
4. verifyTitleScreen 在真实混淆客户端预期 FAIL（mojmap 分片不注册，桩类无
   织入面）——与旧 always-on+plugin-gate 行为等价；GUI 行为级证据走
   obf 分片 + TitleScreenHook（master_test_runner_v8.sh 已按 [NEXUS-GUI-PROOF]
   + "Mixin applied to" 断言，本任务 D 日志即为其 grep 面）。
5. IRemapper 挂载仅 obf 宿主；如需 mojmap 桩宿主也挂载（方向反转）需另立任务评估。
