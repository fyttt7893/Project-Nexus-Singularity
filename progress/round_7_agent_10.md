# Round 7 · SA-7.10 — dist fat jar 排除影子 log4j（SA-6.6 REQUEST #3）

## STATUS
DONE（build_fatjar.py 增加排除面 → fat jar 重建 → 纯净 JVM 冒烟 PASS；改动文件仅 `scripts/build_fatjar.py`）。
纪律：未跑全量 build.sh（脚本只依赖 dist/nexus-loader.jar + dist/lib/*.jar，均存在且稳定，无并发构建进程）；未 git 操作；未启动真实游戏（仅 ClientHarness 桩验证 + SelfTest 自测）。

## ROOT-CAUSE（影子来源查证）
- **影子 = dist/lib/log4j-api-2.22.1.jar 被吸收进 fat jar 根部的那份 log4j-api 副本（202 个类）**，并非独立的 log4j-core/relocate 影子包。
  - 扫描 `dist/nexus-loader.jar + dist/lib/*.jar` 全部 30 只 jar：**只有 `log4j-api.jar` 携带 `org/apache/logging/log4j`（217 项）**，dist/lib **无 log4j-core**（MANIFEST：`Implementation-Version: 2.22.1`）。
  - fat jar 中 `LogManager.class` md5 与 `dist/lib/log4j-api.jar` 完全一致 → 影子就是这份 api 副本（217 项经签名/module-info/versions 排除后余 202 项进入 fat）。
- **危害机制**：fat jar 是自测/ClientHarness 类路径（universal 形态还会前置到启动器类路径首），根部的 log4j-api 副本会**遮蔽宿主自带 log4j**。SA-6.6 冒烟实证：隔离类加载器（nexus-isolated）中 FD `<clinit>` 调 `LogManager.getLogger()` 时，log4j-api 2.22.1 的私有 `LogManager.callerClass(Class)`（栈回溯 `StackLocatorUtil.getCallerClass(3)` 取 caller）返回 null → 抛 `UnsupportedOperationException: No class provided, and an appropriate one cannot be found.`，先于目标缺口炸掉冒烟；删掉影子类、log4j-api 改由类路径后方的 `lib/log4j-api.jar` 提供后链路即正常（同版本字节码，差异在加载来源/类路径次序，故根治法是 fat 内不带 log4j）。
- slf4j-api（org/slf4j/**，54 项）**保留**：纯接口 + 无 provider 时 NOP 降级，不与宿主冲突；mixin/fabric/netty 对 log4j 的引用均有适配器回退，缺失时不炸（冒烟已验证）。

## CHANGES
`scripts/build_fatjar.py`（唯一改动文件）：
1. `is_excluded()` 新增排除面（`merge()` 共用，fat 与 `--universal` 同步生效）：
   - `org/apache/logging/log4j/**`（202 个影子类）
   - `META-INF/services/org.apache.logging.log4j.*`（log4j-api 自带的 PropertySource ServiceLoader 描述符，属同一 artifact；在 services 合并**之前**被 is_excluded 拦下，不会把 log4j provider 描述符注入宿主 ServiceLoader 空间）
2. 模块 docstring 补记该排除规则与依据（SA-7.10 / SA-6.6 REQUEST #3）。
3. 依赖树核实结论写入代码注释：dist/lib 仅 log4j-api 无 core；按任务「以依赖树实际为准」——lib 内是 log4j-api 而非 core，但**该 api 副本本身就是影子**（fat 里的副本遮蔽宿主），故整体排除、log4j 一律由宿主/冒烟类路径提供。

## SMOKE
重建：`python3 scripts/build_fatjar.py /home/z/my-project/nexus-main` → `classes merged: 29099, service files: 10, size: 43.8 MB` / `FAT JAR OK`（exit 0）。
产物核验：`unzip -l dist/nexus-loader-fat.jar | grep -c 'org/apache/logging/log4j'` → **0**；`org/slf4j/` → **54 项保留**；MANIFEST 保留 Premain/Agent/Main-Class=SelfTest。

**冒烟（纯净 JVM，仅 fat jar 在类路径）**：`java -cp dist/nexus-loader-fat.jar nexus.load.ClientHarness --verify-gui`（JDK21，/tmp/sa710_smoke/run2）→ **exit=0**，输出 105 行，`log4j|callerClass|NoClassDef|UnsupportedOperation|ERROR` 命中 **0**。尾部：
```
[2027-01-02 10:22:04.337Z] [INFO] [NexusLoader] F3 GUI: TitleScreen init() injected successfully. Nexus button added.
[NEXUS-GUI-PROOF] TitleScreen button successfully injected. Children count: 1
NEXUS-GUI-VERIFY: PASS
```
对照：排除前同命令也是 PASS（当前 10:12 版 fat 已随 dist/lib 对齐 2.22.1，纯净 JVM 单 jar 场景不触发 callerClass 崩溃；崩溃态在 SA-6.6 的「fat 前置 + 宿主类路径」组合中）——本次排除是把该冲突类别整体移除，宿主/隔离类加载器场景不再可能由 fat 侧供 log4j。
加测（同一新 fat jar）：`java -jar dist/nexus-loader-fat.jar`（SelfTest 主入口）→ exit=0，`SELFTEST final: ALL PASS`（T3G version-detector 236/236 断言），无 log4j 异常 → fat jar 自测入口在无内嵌 log4j 下完好。

## REQUESTS
1. **【universal 同步重建】** 排除逻辑已在 `merge()` 共用，但按任务纪律本次**只重建了 fat jar**；`dist/nexus-loader-universal.jar`（10:12）仍含 202 个影子 log4j 类——该形态前置启动器类路径首、遮蔽宿主 log4j 的风险最高。建议 universal owner 跑一次 `python3 scripts/build_fatjar.py <root> --universal`（秒级，无需 build.sh）。
2. **【build.sh 集成确认】** build.sh [5/6] 若重建 dist/lib（拉新版本 log4j-api），fat 吸收时同样会被新排除面拦下，无需额外动作；请在下次全量构建后复核 fat 内 log4j 计数仍为 0（`unzip -l dist/nexus-loader-fat.jar | grep -c org/apache/logging/log4j`）。
3. **【对齐 SA-6.6 #3】** 其「或与 lib 2.22.1 对齐」一支已由重建自然满足（重建前影子已=2.22.1），本任务取「排除」根治支；SA-6.6 冒烟的 fatx「手工删 202 类」步骤此后可省略（fat 直接解包即无 log4j）。
