# Round 6 · SA-6.2 — IModFileInfo.versionString() 缺口根修（IE 服务端 NSME）

## STATUS

**DONE**（根修落地 + 146 jar 字节码引用面审计 + javac rc=0 + 纯 JVM 冒烟 26/26 PASS + 修前/修后对照复现）。

- 报错原文：`NoSuchMethodError: 'java.lang.String net.neoforged.neoforgespi.language.IModFileInfo.versionString()'`
- 拥有文件（仅改领地内 2 个，同目录）：
  - `src/net/neoforged/neoforgespi/language/IModFileInfo.java`（+versionString/getMods + 2 静态面）
  - `src/net/neoforged/neoforgespi/language/IModInfo.java`（形态根修 class→interface + 行为级补齐）
- 纪律：未改 `src/net/minecraft/**`；无手写 ASM；无 git 操作；未启动游戏；未写回共享 build/
  （编译产物在 `/tmp/sa6_2_classes`，冒烟工程在 `/home/z/sa62_smoke`）。

## ROOT-CAUSE（证据链）

1. **缺口点**（`javap -p -c -cp data/component_pool/ImmersiveEngineering-1.21.1-12.4.2-194.jar
   blusunrize.immersiveengineering.api.IEApi`）：
   ```
   public static java.lang.String getCurrentVersion();
      0: invokestatic  net/neoforged/fml/ModList.get:()Lnet/neoforged/fml/ModList;
      5: invokevirtual net/neoforged/fml/ModList.getModFileById:(Ljava/lang/String;)Lnet/neoforged/neoforgespi/language/IModFileInfo;
      8: invokeinterface net/neoforged/neoforgespi/language/IModFileInfo.versionString:()Ljava/lang/String;
   ```
2. **必崩点**：`ImmersiveEngineering.<clinit>` 第 6 条指令即 `invokestatic IEApi.getCurrentVersion`
   → `putstatic VERSION`——**主类初始化阶段**触发，服务端装载 IE 必失败（与任务报文一致）。
3. **桩缺口**：`src/net/neoforged/neoforgespi/language/IModFileInfo.java`（StubGenerator 生成）只有
   `getFile()` / `getLicense()` 两个 default 方法，无 `versionString()` → `invokeinterface` 解析期 NSME。
4. **同目录关联缺口（交叉核对时发现，一并根修）**：`IModInfo.java` 被生成器判成 **class**，
   但池内 4 处全部以 **invokeinterface** 调用其成员：
   - Mekanism-1.21.1 `ModVersionLoadedCondition` L47 `invokeinterface IModInfo.getVersion:()LArtifactVersion;`
   - IE-1.21.1 `common/util/Utils` L4 `invokeinterface IModInfo.getDisplayName:()Ljava/lang/String;`
   - balm-neoforge-1.21.1 `NeoForgeBalmRuntime` L11 / jei-1.21.1 `ModHelper` L1
     `invokeinterface IModInfo.getOwningFile:()Lnet/neoforged/neoforgespi/language/IModFileInfo;`
   class 形态下这些调用点必然 `IncompatibleClassChangeError`（与 ModContainer v4→v5 反向 ICCE 同族：
   那次是"该是类却做成接口"，本次是"该是接口却做成类"）。

## AUDIT（146 jar 常量池全扫 `net/neoforged/neoforgespi/language/IModFileInfo.*`）

扫描方式：zipfile 逐 class 检索常量池字符串 → 命中 7 个引用类 → 逐类 `javap -p -c` 提取成员引用。

| 成员 | 池内引用 | 处置 |
|---|---|---|
| `getFile():IModFile` | ×2（balm `NeoForgeBalmRuntime`、jei `ModHelper`：`.getOwningFile().getFile().findResource`） | 已有，保留 |
| `versionString():String` | ×1（IE `IEApi.getCurrentVersion`）——**唯一方法缺口** | **本文件根修（default）** |
| `getLicense():String` | ×0 | 已有，保留（不虚构语义） |
| `getMods():List` | ×0 方法调用（真实 API 面存在） | **补（空表行为级兜底，与 ModList.getMods() 同语义）** |
| 类型位引用（无方法调用） | Mekanism `MekAnnotationScanner` / `$ScanData` / `$BaseAnnotationScanner` / `SyncMapper`：`Set<IModFileInfo>`、`List<IModFileInfo>`、形参位 | 无需动作 |
| `getId()` / `getVersion()` | ×0；真实 API 归属 `IModInfo`（`getModId`/`getVersion`，均已具备） | 不在 IModFileInfo 虚构 |
| `getConfigFiles()` | ×0；池内仅 JEI 自身配置管理器出现（非本接口） | 不虚构（归属 `IModFile`/`ModFile`，非本代理文件域） |

交叉版本同证：IE **1.20.1**（`ImmersiveEngineering-1.20.1-10.2.0-183.jar`）`IEApi.getCurrentVersion`
对 `net/minecraftforge/forgespi/language/IModFileInfo.versionString()` 有**同形调用** → 该孪生桩同样缺
`versionString()`（非本代理文件域，见 REQUESTS #1）。

## CHANGES

### 1) `src/net/neoforged/neoforgespi/language/IModFileInfo.java`
- `default String versionString()`：**NSME 根修面**。优先取内核扫描期登记的 mods.toml version
  （`nexus.core.ModArtifact.BY_MODID`，以当前 mod 上下文解析——池内唯一调用形是"mod 取自己的版本"，
  与真实 FML 一致）；无元数据/无上下文 → `DEFAULT_VERSION_STRING = "1.0"`（**绝不 null、绝不抛出**）。
  default 形态使既有匿名实现（`ModList$1` 等）**无需改码即可继承**。
- `default List getMods()`：真实 API 面，空表（迭代零次，避免 `null getVersion` NPE）。
- `static String resolveVersionString(String modId)`：modId → mods.toml version，no-throw。
- `static String currentModIdOrNull()`：`ForgeKernel.currentModId()` 的**反射解耦**访问
  （编译期不引用 ForgeKernel——其传递依赖 `nexus.translate.*` 在并行开发期可能是半成品，
  直接 import 会把外部 WIP 的编译错误传导进本 SPI 包的编译命令；Round 6 实测已发生，改为反射后本包编译独立）。
- `static IModFileInfo of(String modId, String version)`：带 modId/版本的文件视图工厂
  （装载器侧可直接采用，使"跨 mod 查询他人版本"也如实作答；含 `findResource` 非存在路径视图）。

### 2) `src/net/neoforged/neoforgespi/language/IModInfo.java`
- **形态根修**：`class` → `interface` + 全 `default` 方法（方法名/描述符与原桩逐一一致，仅形态变化）。
- 行为级补齐（原桩 7 方法全返回 null，任一消费点即 NPE）：
  `getVersion()` → 真实 `ArtifactVersion`（mods.toml 版本，缺省 "1.0"）；`getLogoFile()` → `Optional.empty()`；
  `getOwningFile()` → 非空 `IModFileInfo` 视图（balm/JEI `.getOwningFile().getFile().findResource(...)` 链不再 NPE）；
  `getConfig()` → 空行为 `IConfigurable`（`getConfigElement` → `Optional.empty()`）；
  `getModId()`/`getDisplayName()` 以当前 mod 上下文作答（无上下文 → "unknown"）；`getDescription()` → ""。
- `static IModInfo of(String modId, String version)`：接口化后不能 `new IModInfo()`，提供工厂给装载器侧使用。

## COMPILE

**A. 任务指定命令（原样执行）——rc=0**
```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" \
  -sourcepath src -d /tmp/sa6_2_classes $(find src/net/neoforged/neoforgespi -name '*.java')
→ EXIT=0（无 error；产物 8 class：IModFileInfo{,$1,$1$1} / IModInfo{,$1,$2} / IConfigurable / ModFileScanData{,$AnnotationData}）
```
> 备注：本轮首次执行该命令时 rc≠0，错误全部来自 `src/nexus/translate/TranslationEngine.java`
> （另一子代理在途编辑，缺 `ArmedRecordRecipe` / `ValueConversionBridge` / `scanMaxLocals`）——
> 由我新加的 `nexus.forge.ForgeKernel` 编译期引用经 sourcepath 级联引入。已通过**反射解耦**
> （`currentModIdOrNull()`）消除级联，复跑 rc=0；同包未改动的 `IConfigurable/ModFileScanData`
> 单独编译亦 rc=0（证明级联确由编译期引用引起，现已切断）。

**B. 隔离编译（对 dist 旧产物，验证 API 类型正确性）——rc=0**
```
javac -cp "lib/*:dist/nexus-loader.jar" -d /tmp/sa6_2_classes \
  src/net/neoforged/neoforgespi/language/IModFileInfo.java src/net/neoforged/neoforgespi/language/IModInfo.java
→ EXIT=0
```

**C. 集成回归（全树编译，排除在途 WIP 目录 `src/nexus/translate/`）——无一条与本代理文件相关**
```
javac -cp "lib/*" -d /tmp/sa6_2_all $(find src -name '*.java' | rg -v 'src/nexus/translate/')
→ 仅报 "package nexus.translate does not exist"（WIP 目录被排除所致）；
  过滤 IModInfo|IModFileInfo|neoforgespi → 0 条错误
```

产物形态自检（`javap -p` /tmp/sa6_2_classes）：
```
public interface net.neoforged.neoforgespi.language.IModFileInfo {
  public static final java.lang.String DEFAULT_VERSION_STRING;
  public default net.neoforged.neoforgespi.locating.IModFile getFile();
  public default java.lang.String getLicense();
  public default java.lang.String versionString();
  public default java.util.List getMods();
  public static java.lang.String resolveVersionString(java.lang.String);
  public static java.lang.String currentModIdOrNull();
  public static net.neoforged.neoforgespi.language.IModFileInfo of(java.lang.String, java.lang.String);
}
public interface net.neoforged.neoforgespi.language.IModInfo {
  public static final java.lang.String DEFAULT_VERSION;
  public default ... getConfig/getDescription/getDisplayName/getLogoFile/getModId/getOwningFile/getVersion;
  public static java.lang.String currentModIdOrUnknown();
  public static net.neoforged.neoforgespi.language.IModInfo of(java.lang.String, java.lang.String);
}
```

## SMOKE（`/home/z/sa62_smoke/Sa62Smoke.java`，纯 JVM，不启动游戏）

类路径：`/home/z/sa62_smoke/out : /tmp/sa6_2_classes（新桩，优先） : dist/nexus-loader.jar（其余桩） :
lib/* : ImmersiveEngineering-1.21.1-12.4.2-194.jar : real_client/1.21.1/classpath.txt 全量`
（MC 侧仅用于让 IEApi 类链接通过；**真实 IE 字节码原样执行**，未做任何 ASM 改写）。

**结果：26/26 PASS，rc=0**
```
[A] IModFileInfo is interface (kind=1)                                     PASS
[A] versionString():String exists (NSME root-fix surface)                  PASS
[A] versionString() is default (legacy anonymous impls inherit it)         PASS
[A] versionString() is not static (invokeinterface resolvable)             PASS
[A] getMods():List added (real API surface)                                PASS
[A] getFile():IModFile preserved                                           PASS
[A] getLicense():String preserved                                          PASS
[A] IModInfo is interface (kind root-fix: pool invokeinterface x4)         PASS
[A] IModInfo.getVersion():ArtifactVersion                                  PASS
[A] IModInfo.getOwningFile():IModFileInfo                                  PASS
[B] real IEApi.getCurrentVersion() bytecode path resolved (no NSME; got 1.0) PASS
[C] IEApi.getCurrentVersion() == 12.4.2 after metadata registration (got 12.4.2) PASS
[D] ModList.getModFileById(immersiveengineering) != null                   PASS
[D] invokeinterface IModFileInfo.versionString() resolved (got 12.4.2)     PASS
[D] IModFileInfo.getMods() -> empty list (zero-iteration)                  PASS
[D] factory of(modId,version) answers cross-mod query truthfully (got 6.0.1) PASS
[D] getFile().findResource(...) non-null and absent (Files.exists=false path) PASS
[D] invokeinterface IModInfo.getVersion() resolved (got 12.4.2)            PASS
[D] IModInfo.getModId() == immersiveengineering                            PASS
[D] invokeinterface IModInfo.getOwningFile() non-null (balm/JEI chain safe) PASS
[D] getOwningFile().versionString() == 12.4.2                              PASS
[D] IModInfo.getLogoFile() -> Optional.empty() (non-null)                  PASS
[D] IModInfo.getConfig() non-null behavior view                            PASS
[E] Class.forName(IE main, initialize=false) passed (no NCDFE/VerifyError) PASS
[E] getCurrentVersion method handle typed ()String (linked)                PASS
[E] versionString() stays instance-level (invokeinterface target)          PASS
---- SA-6.2 SMOKE SUMMARY: pass=26 fail=0 ----
```
说明：
- [B]/[C] 走的是 **IE jar 内真实 `IEApi.getCurrentVersion()` 字节码**（`MethodHandles.findStatic` 直调，
  非"复刻指令"），NSME 站点原样执行；[C] 证明版本保真（登记 `ModArtifact.version=12.4.2` 后
  `IEApi.getCurrentVersion()` 返回 `12.4.2`，非占位值）。
- 冒烟用 `ModList.register(new ModContainer("immersiveengineering"))` + 反射置 `ForgeKernel.CURRENT_MOD`
  模拟内核装载 IE 时的真实上下文（内核在 `loadMod` 内部设置该 ThreadLocal，冒烟只能外部模拟）。

**修前 / 修后对照（`/home/z/sa62_smoke/IeNsmeProbe.java`，执行与 IE 完全相同的三条指令序列）**
```
BEFORE（运行期只有 dist/nexus-loader.jar 旧桩）：
  PROBE FAIL java.lang.NoSuchMethodError: 'java.lang.String net.neoforged.neoforgespi.language.IModFileInfo.versionString()'
AFTER（运行期 /tmp/sa6_2_classes 新桩优先）：
  PROBE OK versionString()=1.0
```
→ 与任务报文**逐字一致**的 NSME 已复现并消除。

## REQUESTS / NEXT

1. **【P1 · Forge 1.20.1 孪生缺口】`src/net/minecraftforge/forgespi/language/IModFileInfo.java`**：
   补 `default String versionString()`（同形语义，可照搬本文件实现，把 `net.neoforged.*` 换成
   `net.minecraftforge.*`）。证据：`ImmersiveEngineering-1.20.1-10.2.0-183.jar` 的
   `IEApi.getCurrentVersion()` 第 8 条指令 `invokeinterface net/minecraftforge/forgespi/language/IModFileInfo.versionString:()Ljava/lang/String;`，
   1.20.1 客户端/服务端装载 IE 会撞同一面 NSME。同目录 `net/minecraftforge/forgespi/language/IModInfo.java`
   同样被生成成 class（1.20.1 池内 invokeinterface 调用面），建议一并 interface 化（照 IModInfo.java 改法）。
2. **【P2 · ModList 采纳工厂（跨 mod 查询保真）】`src/net/neoforged/fml/ModList.java`（SA-5.1 领地）**：
   `getModFileById(id)` 现返回匿名 `IModFileInfo`，其 `versionString()` 走默认面＝"以**当前** mod 上下文解析"。
   若 mod A 查询 mod B 的版本，会答成 A 的版本（池内当前无此调用形，仅 IE 查自己）。
   建议改用 `IModFileInfo.of(modId, null)`（本文件新增工厂）——一行替换即保真。
3. **【P1 · ModContainer.getModInfo() 缺失】`src/net/neoforged/fml/ModContainer.java`（SA-5.1 REQUESTS #5 未落地）**：
   Mekanism `ModVersionLoadedCondition` L44 `invokevirtual ModContainer.getModInfo:()Lnet/neoforged/neoforgespi/language/IModInfo;`
   → 现 NSME；补该面时请用 `IModInfo.of(modId, version)` 构造（接口化后不能 `new IModInfo()`），
   并返回非 null 实例（Mekanism 紧接着 `invokeinterface getVersion()` + `ArtifactVersion.toString()`）。
4. **【P3 · 构建集成】dist/ 未重建**：本轮只做源码 + 隔离编译/冒烟；`dist/nexus-loader.jar` 内仍是旧
   `IModFileInfo`（无 versionString）与旧 class 形态 `IModInfo`，需主代理统一构建后 NSME 才在真实运行时消失。
5. **【P3 · 版本元数据覆盖面】**：`versionString()` 的保真依赖 `ModArtifact.BY_MODID` 在扫描期登记的
   mods.toml `version`；若某些 mod 的 version 字段解析为空（历史桩/非标准元数据），将回落 "1.0"
   ——建议扫描侧对空 version 做 jar 文件名/`META-INF/MANIFEST.MF` 兜底（非本代理文件域）。
