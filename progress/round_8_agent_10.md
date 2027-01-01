# Round 8 — Agent 10 (SA-8.10 / Task R8-10)

**Task**: slimefun BukkitKernel ITE 根修（H 簇 1 槽）
**Target**: `BukkitKernel.loadPlugin` 反射构造失败根因（MODLIB_API 面）
**STATUS**: DONE

## 状态
- [x] 进度文件创建（首步纪律）
- [x] 读 round8_dispatch_plan.md R8-10 行（§2 L60：`BukkitKernel.loadPlugin` 反射构造失败根因 MODLIB_API 面，预期 1 槽）
- [x] 读 BukkitKernel.java loadPlugin 链（L91-148）+ 桩面 JavaPlugin/PluginBase/PluginYaml
- [x] 混沌归档 slimefun 证据（round_6~16 共 11 轮同签名 FAILED_DIAGNOSED，全为 ITE ← NSME）
- [x] 根因修复（2 处，见下）
- [x] 伪场景验证（5 组，全 PASS）
- [x] 编译验证（全树 7779 文件 javac 21 exit 0）
- [x] 最终报告（≤120 词，见文末）

## 一、证据链（只读归档 + javap 定形）

1. **归档诊断栈**（results/round_6..16/nexus-loader.log，逐轮同签名；R06 实例 L3657）：
   `MODLIB_API: load failed: InvocationTargetException | ... | nexus.bukkit.BukkitKernel.loadPlugin(BukkitKernel.java:109) <- NoSuchMethodError: 'java.lang.ClassLoader io.github.thebusybiscuit.slimefun4.implementation.Slimefun.getClassLoader()' | nexus-probe-Slimefun//...Slimefun.<init>(Slimefun.java:227)` [NSME-BRIDGE MODLIB_API METHOD .../Slimefun.getClassLoader()Ljava/lang/ClassLoader;]
   —— v9.6 当前归档 R06-R16（11 轮）+ round_1/2/3/5 期 ITE(null) 截断族，16 轮未愈。
2. **javap 定形**（data/heavy_pool/slimefun-united-4.10-alpha.jar，md5 f694a03a，与 quarantine/components 同一）：
   `Slimefun.<init>` 无参构造器 offset 386-411 = **Slimefun.java:227**：
   `aload_0; invokevirtual getClassLoader:()Ljava/lang/ClassLoader; invokevirtual Object.getClass(); invokevirtual Class.getPackageName(); ldc "org.mockbukkit.mockbukkit"; String.startsWith` —— MockBukkit 探测，真实 Bukkit API `JavaPlugin.getClassLoader()`。
3. **桩面缺口**：src/org/bukkit/plugin/java/JavaPlugin.java 无 `getClassLoader()`（PluginBase/Object 亦无）→ 构造器尾部 invokevirtual 解析失败 → NSME → ITE。
4. **假设勘误**：派发假设"缺参/异常吞噬"实勘不成立——真实 Bukkit 亦无参构造；诊断链完整（R7-6 深度 14）无吞噬。"缺参"真实形态 = 构造未 setAccessible（非 public 主类 IllegalAccessException 面）。

## 二、修复（2 处）

| # | 文件 | 内容 |
|---|---|---|
| A（根因·MODLIB_API） | `src/org/bukkit/plugin/java/JavaPlugin.java` | 补真实 Bukkit 签名 `protected final ClassLoader getClassLoader()` → 返回 `getClass().getClassLoader()`（舱加载器 = 真实 PluginClassLoader 对位；R8-10 注释，沿 V9.5-R2 getFile 同波模式）。scope 注记：JavaPlugin.java 无 R8 其他代理认领（R8-3=permissions/**），与派发"MODLIB_API 面"一致 |
| B（名下·构造链对齐） | `src/nexus/bukkit/BukkitKernel.java` | loadPlugin 构造段对齐真实 JavaPluginLoader：`asSubclass(JavaPlugin.class) + getDeclaredConstructor() + setAccessible(true) + newInstance()`（真实装载器语义，非 public 主类/构造器可构造） |

## 三、伪场景验证（/tmp/r810，纯 JVM，无真实游戏；before=pre-fix 基线全树编译 / after=修复树）

| 组 | 场景 | 结果 |
|---|---|---|
| 1 | BEFORE：伪主类（plugin.yml main 形态复刻 + ctor 尾部逐字节码复刻 Slimefun.java:227）经真实 loadPlugin | **精确复现归档签名**：`ITE ← NoSuchMethodError: 'java.lang.ClassLoader sf.Slimefun.getClassLoader()' at BukkitKernel.loadPlugin:109 ← <init>` ✓ |
| 2 | AFTER：同伪主类（同一字节码）经修复后真实 loadPlugin | `plugin=true diagnostic=NONE (LOADED)` ✓ |
| 3 | AFTER：package-private 主类+构造器（Fix B setAccessible 面） | `LOADED` ✓ |
| 4 | Fix B 前语义（无 setAccessible）同主类 | `IllegalAccessException`（证 Fix B 补缺）✓ |
| 5 | **真实 slimefun-united-4.10-alpha.jar 主类**构造段（boot()+PluginYaml 解析真实 plugin.yml+修复语义） | `CONSTRUCT_OK Slimefun v4.10-alpha+050decd`（越过 Slimefun.java:227 原 NSME 站点，构造器完整走通）✓ |

## 四、编译验证
- 全树 7779 文件 `javac -encoding UTF-8 -nowarn -proc:none -cp lib(30 jars)` **exit 0**（before 基线树同 exit 0）。
- javap：cp_after `protected final java.lang.ClassLoader getClassLoader()` 在位；BukkitKernel 构造段含 `Constructor.setAccessible(Z)`。

## 五、边界与后续
- 本修=构造面（ITE 根因闭环）。slimefun 构造通过后 onLoad/onEnable 面尚未实测（离线无宿主），下一混沌轮将暴露后续层（洋葱外层已剥）。
- 编译期间树内并发编辑（R8-1 EntrypointInvoker 增删）导致两次全树清单失效，重建清单后 exit 0——非本任务面。
- upload/ 目录无 slimefun jar；混沌归档槽位 jar = data/heavy_pool（=quarantine=components，md5 一致），伪场景即用该 jar 的 plugin.yml main 类形态。

## 六、最终报告（≤120 词，贴主代理）

R8-10 完成。归档证据（R01-R16 全 16 轮）：slimefun ITE ← NSME `Slimefun.getClassLoader()`，栈点 BukkitKernel.loadPlugin:109 ← Slimefun.<init>:227。javap 定形：构造器尾部 MockBukkit 探测 `getClassLoader().getClass().getPackageName().startsWith("org.mockbukkit…")`；桩面 JavaPlugin 缺真实 API `protected final ClassLoader getClassLoader()` ——派发假设"缺参/异常吞噬"勘误为 MODLIB_API 缺方法。修复：① JavaPlugin 补 getClassLoader()（返回舱加载器）；② 名下 BukkitKernel 构造段对齐真实 JavaPluginLoader（asSubclass+setAccessible）。伪场景 5 组全 PASS：before 精确复现归档签名；after 伪主类+真实 slimefun jar 主类均 CONSTRUCT_OK/LOADED。全树 7779 文件 javac 21 exit 0。后续：onLoad/onEnable 面待下轮实测。
