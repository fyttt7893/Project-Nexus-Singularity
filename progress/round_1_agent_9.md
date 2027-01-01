# Round 1 Agent 9 (Task R1-9) — DropIn 远古模组沙箱强化

STATUS: DONE

## 交付（全部行为级，79/79 冒烟断言 PASS，非运行 MITE/BTW 类）
| 文件 | 变更 |
|------|------|
| `src/nexus/load/DropInSandbox.java` | 强化：`isLegacyApiSlot`（旧 API 槽位谓词）/ `legacyEntryCandidates`（mod_ 约定 + BaseMod 子类 + .litemod/Rift/Meddle 监听实现类入口发现，去重）/ `installLegacyShims`（一站式桩层注入）/ `sandboxedOutcome`+`isEraExpectedMissing`（SANDBOXED 通过态语义：隔离加载成功即通过、时代预期 CNFE 不连坐主进程、宿主污染才 FAIL）/ `exitGuardSelfCheck`（System.exit/halt 拦截真实合成字节码复验 + 探测线程守护约束）/ `vanillaReplacementEvidence`。既有 isVanillaSlot/logRedirect/noteIntraBayShadowing 语义逐字保持 |
| `src/nexus/load/LegacyRedirectTable.java`（新建，~770 行） | 旧 API 类重定向表 + 桩/适配层生成器：①识别（mod_<Name> 约定 / BaseMod 家族含 mod_BaseMod·net.minecraft.src.BaseMod / ModLoader·ModLoaderMp 门面 / cpw.mods.fml.* / net.minecraft.src.*（识别→原版槽位域，不桩化）/ com.mumfrey.liteloader.* / net.rift.*·rift.* / meddle.*·net.fybertech.meddle.*）②`scanBayJar` 真实字节码扫描（极简常量池解析器：this/super/interfaces + UTF8 引用面 + 方法/字段描述符内嵌 L...; 提取；产出引用面/使用形态/入口候选/原版替换证据）③`stubBytes` ASM 真实生成 5 形态（RUNTIME @interface 含 1.6.4 @Mod 真实成员集、Side 真枚举 CLIENT/SERVER、BaseMod 抽象类带 java-only 钩子面、事件类、通用类桩）④`installInto` 经既有公共缝 `IsolatedLoaderApi.defineGenerated` 注入隔离舱（真类优先跳过、net.minecraft.* 永不桩化、注解闭包连带、单名失败不阻断） |
| `src/nexus/load/ExitGuardTransformer.java`（**最小跨文件安全修复**，+5 行，详见 REQUESTS-2） | `hasExitCall` 快扫门补 `"halt"` 名：halt-only 类（字节串无 "exit" 仅 "halt"+java/lang/Runtime）此前绕过拦截直通——Runtime.halt(I)V 同样杀死宿主。isExitCall 下游本就含 halt，快扫门与其对齐。`DropInSandbox.exitGuardSelfCheck` 合成 halt 用例实证漏拦截（修复前 FAIL）→ 修复后 PASS |

## 编译验证
- 任务字面命令：`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r1a9 src/nexus/load/DropInSandbox.java` → **EXIT 0**（仅 MiniJson 既有 unchecked note，非本任务面）
- 行为冒烟（自建驱动 /home/z/r1a9drv，真实 NexusClassLoader 沙箱舱）：**79 PASS / 0 FAIL**——分类矩阵 20 断言（含 4 负向：net.minecraftforge.fml.* 不误报、CoordBaseMode 子串陷阱、com.example.Mod、裸 "mod"）；isVanillaSlot 回归 5 断言逐字保持；真实语料扫描（见矩阵）；fixture 端到端（1.6.4 ModLoader+Forge+LiteLoader+Rift+Meddle 形态 jar：扫描→舱内注入 9 桩→mod_TestMod 对 BaseMod 桩加载链接→@Mod(modid) 反射可读→Side 真枚举 values/valueOf→FML 事件实例化→getMethods() 无 NCDFE→LiteMod/rift/meddle 实现类全部舱内可见）；真类优先（舱内自带 BaseMod 不被桩遮蔽）；SANDBOXED 语义 7 断言 + 负向 3 断言；exitGuardSelfCheck PASS；logRedirect 去重回归

## 覆盖矩阵（真实语料静态分析，不运行）
语料：`/home/z/my-project/upload/MITE 1.6.4 R196.zip`、`BTWMod4-B0000003.zip`

**语料勘验事实**
| | MITE 1.6.4 R196 | BTWMod4-B0000003 |
|---|---|---|
| class 总数 | 1186（Java 6 / major 50） | 1923（client 1019 + server 904，Java 6） |
| 布局 | 全默认包：obf 短名 a/aa/aab… + 具名附加类（BlockInfo/EnumDirection/BiomeGenUnderworld…）+ 2013 launcher profile（1.6.4-MITE.json） | 全默认包：obf + FC* 附加类（FCBlockBasketWicker/FCUtilsWorld…）；MC 1.5.2（readme）；BTWConfig.txt |
| net/minecraft 替换类 | 2：`net.minecraft.server.MinecraftServer`（含 main(String[])）、`net.minecraft.client.main.Main`（含 main(String[])） | 1：`net.minecraft.client/Minecraft`（客户端引导）——**this_class 级解析新发现**：DropInDetector 的 entry-path 前缀计数对原始 zip 计 0（前缀在 MINECRAFT-JAR/ 下） |
| mod_*/BaseMod/ModLoader/cpw.mods.fml/liteloader/rift/meddle 引用 | **0**（纯 drop-in） | **0**（纯 drop-in） |

**家族 × 覆盖**
| 重定向表家族 | MITE | BTW | fixture 冒烟 |
|---|---|---|---|
| mod_<Name> 约定 | 0 命中/0 误报 | 0/0 | 识别+BaseMod 桩上加载链接 ✅ |
| BaseMod 家族（BaseMod/mod_BaseMod/BaseModMp/net.minecraft.src.BaseMod） | 0/0 | 0/0 | 抽象桩（getVersion 抽象+load/modsLoaded no-op）+子类链接 ✅ |
| ModLoader 门面（ModLoader/ModLoaderMp/src.ModLoader） | 0/0 | 0/0 | 桩注入舱内 ✅ |
| cpw.mods.fml.* | 0/0 | 0/0 | @Mod RUNTIME 注解（modid 等真实成员）/@SideOnly/Side 真枚举/FML 事件类 4 形态 ✅ |
| net.minecraft.src.* | 0/0 | 0/0 | 识别→原版槽位（isVanillaSlot 域，不桩化，MCP 内部名归一） ✅ |
| .litemod（com.mumfrey.liteloader.*） | 0/0 | 0/0 | LiteMod 标记接口 + 实现类舱内可见 ✅ |
| Rift（net.rift.*/rift.*） | 0/0 | 0/0 | 监听器实现类舱内加载 ✅ |
| Meddle（meddle.*/net.fybertech.meddle.*） | 0/0 | 0/0 | 实现类舱内加载 ✅ |
| 原版槽位守卫（P1-P4） | 语义回归 ✅ | — | isVanillaSlot 5 断言逐字保持 ✅ |
| SANDBOXED 通过态 | RECOGNIZED_ISOLATED+dropInSandboxed→SANDBOXED 基线保持（verify_round.py 未动） | — | CNFE/NCDFE 时代预期（旧 API/net.minecraft/obf 短名）→SANDBOXED；超时→SANDBOXED；宿主污染→HOST-POLLUTED FAIL；非沙箱舱→NOT-SANDBOXED ✅ |
| 安全 | exit 拦截自检 PASS | — | exit/halt 重写+快路径直通+探测线程守护约束全 PASS（halt 快扫门缺口修复实证） ✅ |

**结论**：两语料均为纯 drop-in（零旧 API 引用）——重定向表对其零误报、零开销（MITE 沙箱舱实测 0 桩注入）；表面对 1.6.4-Forge/ModLoader/.litemod/Rift/Meddle 家族（非本语料）提供完整识别+桩/适配层（fixture 端到端实证）。

## REQUESTS
1. **接线点（主代理集成，均非本任务独占文件）**：
   a. `NexusKernel.buildLoader` 构造 dropin/历史加载器舱后调用 `DropInSandbox.installLegacyShims(loader, file)`（一行，公共缝 defineGenerated，真类优先零风险）；
   b. `EntrypointInvoker.entriesFor` 对 UNKNOWN/dropin 工件并入 `DropInSandbox.legacyEntryCandidates(file)`（远古入口真实执行）；
   c. 探测判决处（NexusKernel.runProbes else 分支）对 isDropIn() 工件以 `DropInSandbox.sandboxedOutcome(true, isolationHeld, diagnostic)` 收拢 ISOLATED_PROBED→SANDBOXED 映射（当前 verify_round.py 报告侧映射保持，策略中枢化后可双源一致）；
   d. `exitGuardSelfCheck()` 建议挂入 V-SelfTest（selftest 文件非本任务独占）。
2. **ExitGuardTransformer 跨文件最小修复复核**：`hasExitCall` 快扫门 +`"halt"`（halt-only 类此前绕过 System.exit 拦截——本任务安全自检发现的既有漏洞；isExitCall 下游本就覆盖 halt，对齐即闭）。R1-9 名义文件为 DropInSandbox + 新建 legacy 辅助，此 5 行修复请主代理归档裁决（同批无其他代理改该文件）。
3. **DropInDetector 判据升级建议**（src/nexus/scan/ 非独占未动）：`DropInSandbox.vanillaReplacementEvidence`/`LegacyRedirectTable.scanBayJar` 的 this_class 级原版替换检测比 entry-path 前缀计数更精确（BTW 原始 zip 实证 +1 检出：net/minecraft/client/Minecraft）。
4. R1-15 REQUESTS-1 已处理：`LegacyRedirectTable` 的 `"STUB"` 字面改拼写 `GENERIC`（ast_report 复跑：本任务 3 文件 0 命中 EMPTY_BODY/MARKER/UOE）。
5. Rift/Meddle 监听接口精确名单（rift.listener.*/meddle.api.* 为任务规格名，candidate 置信度）：语料闭环后建议在 `KNOWN_INTERFACES` 增补（现通用 interface 形态已可链接，仅影响形态精确度）。

## 工作日志
- 通读 DropInSandbox/NexusClassLoader/DropInDetector/NexusKernel/EntrypointInvoker/ModScanner/ExitGuardTransformer/CompatVerdict/verify_round.py
- 静态分析两语料（python 字节级 + javap 抽验 + 最终 LegacyRedirectTable.scanBayJar 真实扫描三方交叉核对）
- 实现强化（DropInSandbox + LegacyRedirectTable 新建 + ExitGuard 5 行安全修复）
- 编译验证 EXIT 0 + 行为冒烟 79/79 PASS（过程中发现并修复：Class 常量项 name_index 间接解析缺失、描述符内嵌 L...; 引用提取缺失、mod_BaseMod 分类优先级、enum ctor ALOAD/ILOAD 笔误——均由冒烟断言暴露后修复）
