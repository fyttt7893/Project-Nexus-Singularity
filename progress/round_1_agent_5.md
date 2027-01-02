# Round 1 · SA-1.5 · T3-Q 跨命名空间 NoSuchMethodError（NSME）Top-5 攻坚

## STATUS
DONE（代码 + 自检 + 编译通过；接线请求见 REQUESTS）。改动范围严格限于 `src/nexus/translate/nsme/**`，
未触碰 net/minecraft 字节码、未新增依赖、未 git 操作、未跑真实游戏。

## ANALYSIS
### 数据源
- `data/nsme_decisions.json`：**不存在**（冷启动常态；GAP-LEARNED 落盘机制尚未在真实宿主产生过决策）。
- `results/dual_end/dual_1.21.1.json`：仅 4 槽（Clumps 等）全 CLIENT_ONLY / NEXUS_LOADED，**无 FAILED、无 diagnostic 字段**，
  其余 dual_*.json 亦 0 条 NSME/NSFE——该目录对 Top-5 统计无贡献。
- 改用 `results_v8_0/round_{1..16}/nexus-report.json`（源码注释所引的「十六轮」证据面）：64 文件 408 处
  NoSuchMethodError/NoSuchFieldError 原文，去重得 32 个 (owner,name,desc) 字面形态，按语义成员归并为 Top-5：

| # | 语义模式（JVM 原文归并） | 槽数 | 亚族（classify） | 1.20.1 含义 → 1.21.1 宿主 |
|---|---|---|---|---|
| 1 | `'int org.bukkit.scheduler.BukkitScheduler.scheduleSyncDelayedTask(Plugin, Runnable)'`（LuckPerms-Bukkit 5.5.95） | 16 | BUKKIT_API | 内核桩 API 面：桩现已含该重载 |
| 2 | `'void net.neoforged.neoforge.client.gui.ConfigurationScreen.<init>(ModContainer, Screen)'`（Mekanism-1.21.1，name=`<init>`） | 16 | MODLIB_API（构造器形） | 内核桩 API 构造器面：V9.5 桩已含该构造器 |
| 3 | MC 核心类成员残留（balm / waystones / Mekanism）：`akr\|ahg\|ajh\|yt.m_135827_()` ×13（=ResourceLocation.getNamespace）、`vw\|ui\|uu\|py.m_130070_(String)` ×13（=FriendlyByteBuf.writeUtf）、`ahg\|ajh\|vk\|yt.fromNamespaceAndPath(String,String)` ×12（mojmap 名残留）、`x\|ad.m_137492_(String, vk\|yt)` ×6（=Util.makeDescriptionId） | 44 | FORGE_SRG_MEMBER（方法）/ MOJMAP_MEMBER_ON_OBF_OWNER | TSRG 链 + mojmap 前向映射均可解（自检实证 b / a / a / a） |
| 4 | `Class dga\|cws\|dac does not have member field 'dfy\|cwq\|daa field_10369'`（fabric-carpet） | 20 | FABRIC_INTERMEDIARY_MEMBER | = Blocks.STRUCTURE_VOID；1.21.1 tiny official → `kN` |
| 5 | `Class ctb\|clf\|cou [或 net.minecraft.world.item.CreativeModeTabs] does not have member field 'akq\|ahf\|ajg f_256750_'`（create-1.20.1 Registrate） | 10 | FORGE_SRG_MEMBER（字段） | = CreativeModeTabs.SEARCH；1.21.1 宿主 → `i` |

合计 106 槽。注意：这些结果产生于桥接代码落地之前（V8.0），Top-5 是「必须被当前梯覆盖」的回归面。

### 关键勘验结论（全部静态，数据可溯源）
- `m_130070_` 并非 tryParse：tsrg 行 `sf net/minecraft/src/C_4983_` + `a (Ljava/lang/String;)Lsf; m_130070_`，
  1.20.1 client/server 映射 `sf`=FriendlyByteBuf、`writeUtf(String)->a`；1.21.1 宿主 `vw`=FriendlyByteBuf、`writeUtf->a`。
  （首轮自检误设期望 `c` 被链输出纠正——链是对的。）
- 1.20.1 / 1.21.1 的 client 与 server 官方映射 obf 名一致（ResourceLocation=acq/akr、FriendlyByteBuf=sf/vw、Blocks=dga、
  CreativeModeTabs=ceg/ctb），Fabric tiny 的 official 列在专用服宿主同样可用（无跨侧漂移）。
- `dist/nexus-loader-fat.jar` 内 `ConfigurationScreen` 桩字节**已含** `(ModContainer, Screen)` 构造器；
  `dist/nexus-loader.jar` 不含该桩（下沉 jar）——内核链以外核验会误报「owner 不可达」。
- `NsmeBridgeRegistry.classify` 原规则把 `net/minecraft/...` owner + mojmap 名误判为 MODLIB_API（自检实证 ResourceLocation.tryParse 落入 API 面 MISS）。
- 通用桥若与可预定义缺员桥同优先级，ConcurrentHashMap 任意序会让通用桥的 resolved 方案遮蔽 `configspec-configure`
  → `NsmeBridgeConsumption` 学习面 dispatch=false（自检回归实证，已用优先级序修复）。

## CHANGES
### 新增 `src/nexus/translate/nsme/NsmeTopPatternResolver.java`
Top-5 统一解析梯（纯数据 + 只读反射/ASM，全程 try/catch，每符号恰一行 `[NSME-RESOLVE]` 结构化日志）：
- **O owner 归一**：原样 → 宿主 `ProguardMappings.obfToClass`（obf→mojmap）→ `NexusIRemapper.active().unmap()`
  （第二数据源）→ `classToObf` / `NexusIRemapper.map()`（mojmap→obf **前向映射**，供宿主加载器反射定位）。
- **D desc 归一**：原样 → `backTranslateDesc`（obf→mojmap）→ IRemapper `unmapDesc/mapDesc`。
- **N name 归一（按亚族）**：SRG id → TSRG 链三级（`NsmeBridgeSrgMember.resolveMethodName/Field`）→ `HostMemberAdapter`
  跨版适配表（RENAME/DESC_WIDEN 直配；SEMANTIC_SHIFT/DELETED 出 hint）；intermediary → tiny 单类 + 宿主反射层级上溯；
  mojmap 名 → `memberToObf(mojmapOwner, name, args)` → `NexusIRemapper.mapMethodName/mapFieldName` 兜底。
- **API 面（TOP1/TOP2）**：经加载器资源流读类字节，**ASM 只读解析成员表**（不加载/不链接/不初始化——桩类 extends 的
  MC 父类在链外不可达时 `Class.forName` 会误报不可达）；构造器按裸 desc 精确匹配；精确在位 → RESOLVED
  `path=api-face-present:stub:asm`，否则 MISS + `API_GAP arity/desc-widening candidates=[...]` 可行动提示。
  资源流不可得时回退反射。
- **R 反射深查**：`findHostMethodDeep/findHostFieldDeep`（见下）。
- 作为 `NsmeBridgeRegistry.Bridge`（id=`api-face`，priority=-100 排最后）注册：仅 BUKKIT_API/MODLIB_API/UNKNOWN 亚族、
  仅桩域精确在位时返回 resolved 方案（消费方反射核验据此判定「舱内副本陈旧」而非误升级）。
- `HostContext.live()`：从 `TranslationEngine.get()` 取宿主映射 + 宿主 app 加载器；未 boot 自动降级 empty。
- `selfTest(home)`：7 条 Top-5 真实原文 → tag/family 断言；data/mappings 在位时追加真实数据断言
  （1.21.1 宿主映射：TOP3 mojmap 前向 ×2、TOP1 桩面、TOP2 构造器面、ASM 构造器扫描、ctor-face 正向；
  TSRG 链（mcp_config_1.20.1.zip + 1.20.1_client_mappings）×4：m_135827_→b、m_130070_→a、f_256750_→i、
  m_137492_→a；1.21.1 tiny：field_10369→kN；MISS 面零抛出）。

### 修改 `NsmeBridgeSrgMember.java`
- 新增 `findHostMethodDeep / findHostFieldDeep(ClassLoader, List<String> ownerCandidates, name, desc)`：
  superclass + **接口 BFS**（默认方法、父接口声明、接口常量字段可达；seen 去重；节点上限 4096）、
  多 owner 候选、字段类型 desc 用 `ASM Type.getDescriptor` 精确比较（兼容数组/原语）。
- 旧 `findHostMethod / findHostField` 委托深化版（旧语义为其子集，签名不变）。

### 修改 `NsmeBridgeFabricMember.java`
- 新增 `resolveMojmapMemberOnObfFallback`：宿主 ProguardMappings 视图缺席/未命中（内核重试面
  `BridgeContext(null,null,tiny)` 即此形态）时经 `NexusIRemapper`：obf owner --unmap--> mojmap owner，
  mojmap 名 --mapMethodName/mapFieldName--> 宿主 obf 名。
- 桥 `resolve()` 的 MOJMAP_MEMBER_ON_OBF_OWNER 分支在 Proguard 视图 miss 后接入该兜底（path `iremapper-mojmap-on-obf`）。

### 修改 `NsmeBridgeRegistry.java`
- `Bridge` 新增 `default int priority()`；`dispatch` 按 priority 降序遍历（修复通用桥遮蔽缺员桥的回归）。
- `classify`：`net/minecraft/`、`com/mojang/` owner + mojmap 名 → MOJMAP_MEMBER_ON_OBF_OWNER（原误判 MODLIB_API）。
  ※ 内核 `nsmeSubfamilyShort` 对此类符号的短名将由 MODLIB_API 变为 SIGNATURE_POLLUTION（更准确，family 计数口径变化需知悉）。
- 静态块 `NsmeTopPatternResolver.install()`（bridges=3）。

### 修改 `NsmeBridgeConsumption.java`
- `learnFromDiagnostic` 开头调用 `NsmeTopPatternResolver.resolveDiagnostic(diagnostic, HostContext.live())`
  ——生产日志面：每条可解析 NSME/NSFE/ICCE 诊断恰一行 `[NSME-RESOLVE]`（RESOLVED→INFO，MISS/API_GAP→WARN），
  非 NSME 家族零日志零扰动；不改变学习/落盘语义（selfTest 保持 PASS）。

## COMPILE
- 规范命令（任务步骤 4）：
  `cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_5_classes $(find src/nexus/translate/nsme -name '*.java')`
  → **EXIT=0，0 error**（nsme 包 45 个 class）。
  备注：中途一次编译因 `src/nexus/translate/ForgeSrgRemapper.java` 处于他代理（SA-1.6）并发编辑的中间态而报 14 处
  cannot-find-symbol（非本任务文件）；待其落定后重跑即通过。期间用 `dist/nexus-loader.jar` 提供依赖做了隔离编译验证（同样 0 error）。
- 自检（JDK21，`/tmp` 驱动类，不入仓）：
  `NsmeBridgeRegistry PASS(bridges=3)` · `NsmeBridgeSrgMember PASS` · `NsmeBridgeFabricMember PASS` ·
  `[NSME-RESOLVE] self-test: PASS` · `NsmeBridgeConsumption PASS` · `NsmeBridgeConfigSpec PASS` ·
  `NsmeBridgeForgeLazy PASS` · `NsmeBridgeForgeNetwork PASS` · `ForgePatchMemberBridge PASS` ·
  `SrgGapReport PASS(15)` · `HostMemberAdapter 17 checks`。
- 日志契约核验：一次自检 12 个符号 → 12 行 `[NSME-RESOLVE] top=... family=... symbol=... owners=[...] outcome=RESOLVED|MISS path=... host=...|hint=...`，
  无续行；outcome 分布 11 RESOLVED / 1 MISS（SRG 链未挂载的预期 MISS）。

## REQUESTS
1. **（主代理/SA-2.4，TranslationEngine 非本任务文件）** `NamespaceRemapper.mapMethodName/mapFieldName` 对
   「owner 已是宿主 obf（或 mojmap）而成员名为 mojmap」的早返回放行：当 `hostMappings.obfToClass.containsKey(owner)` 时，
   用 `NsmeTopPatternResolver.resolve(symbol, HostContext.live())` 的 hostName 改写——TOP3 balm `fromNamespaceAndPath`
   类残留的加载期消解点（当前梯只在诊断后兜底）。
2. **（主代理，NexusKernel 非本任务文件）** `nsmeFabricMemberRetry` 的 BridgeContext 补宿主映射视图
   （`ProguardMappingsHost` 适配 `TranslationEngine.get().hostMappings()`）+ 舱 host 回退链的 **app 加载器**
   （勿传舱加载器——舱字典记账污染），使 TOP3 SRG/mojmap 两形态在重试面同样可解；或在 annotate 路径直接消费
   `NsmeTopPatternResolver.resolveDiagnostic(..., HostContext.live())` 的 Outcome。
3. **（SA-1.6，ForgeSrgRemapper 非本任务文件）** 生产 `HostContext.live()` 无 srgChain 访问器（`TranslationSession.srgChain()`
   需 session）；建议在 TranslationEngine 暴露当前会话的 SRG 链或由 kernel 在 annotate 路径透传，否则 SRG 族在诊断面只能靠
   反射/IRemapper 兜底。
4. **（桩 owner）** TOP1/TOP2 桩已含目标成员：确保 `dist/nexus-loader.jar`/下沉 jar 重新打包包含
   `net/neoforged/neoforge/client/gui/ConfigurationScreen`（当前仅在 fat/universal jar 中）；`org/bukkit/scheduler/BukkitScheduler`
   2 参重载在位。可将 TOP2 构造器面纳入 GAP-LEARNED 可预定义缺员（`NsmeBridgeConsumption.GAP_DEFS` 泛化到 `<init>` 形态）。
5. **（观察）** `data/nsme_decisions.json` 尚不存在——GAP-LEARNED 跨 JVM 落盘尚未在真实宿主触发；下一轮混沌测试后请回读
   `[NSME-RESOLVE]` 行的 outcome/top 分布作为本梯的真实宿主验证面。
