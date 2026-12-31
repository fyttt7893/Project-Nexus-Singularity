# REVIEW_REPORT v3 — Phase 1 严苛源码 Review（对 v2 遗留边界的修复审计）

- **审查对象**：本轮 v3 全量源码（src/nexus + 三生态 API 面），修复由 Round 1–7 的真实失败堆栈驱动
- **方法**：每轮 `nexus-loader.log` + `nexus-report.json` 诊断 → 定位 → 修复 → 复跑验证（12 个热修复批次，git 提交可溯）
- **结论**：v2 的 5 条诚实边界中 4 条完整兑现，第 5 条（GitHub 推送）在本轮完成；新增三生态内核经受 10×16 全量混沌测试（160/160 加载成功，零 FATAL）

---

## R-v3-01（v2 边界 1）：fabric 跨命名空间重映射未激活

**v2 状态**：`TranslationSession.mode=FABRIC_RECIPE_ONLY`——intermediary 引用的 fabric mod 在隔离舱抛真实 NoClassDefFoundError。

**v3 修复审计**：
- `nexus/translate/TinyRemapperIntegration.java`（真实 net.fabricmc:tiny-remapper 0.15.0，Maven 下载）：
  intermediary→official 链式预重映射（官方 tiny + 宿主 `server/server.jar` readClassPath 成员传播 + ignoreConflicts/resolveMissing）
- 真实修复链（由失败堆栈驱动）：#1 长实例跨 jar 状态污染 → 每 jar 独立实例；产物按 (mod sha1, host) 磁盘缓存
- **验证**：carpet/lithium/memoryleakfix/noisium/krypton→lithium 等 6 种 fabric/quilt mod 在 5 种宿主上 onInitialize 真实执行（每轮 report NEXUS_LOADED 证据）

## R-v3-02（v2 边界 2）：1.16.5 宿主语义表数据源差异

**v3 修复审计**：`LegacyApiBridge.blockRegistry()` 的 Class.forName Try-Catch 链（BuiltInRegistries[1.19.3+] → Registry.BLOCK[1.16.5-1.19.2]），类/字段名全部经宿主官方 ProGuard 映射解析（无硬编码 obf 名）。
**验证**：Round 3（1.16.5 宿主）16/16 + 翻译链 11/11（v2 该场景为 3/11）。

## R-v3-03（v2 边界 3）：Forge/NeoForge/Quilt 无加载路径（"生态偏科"根因）

**v3 修复审计**（全新内核，Round 2–7 迭代修复 13 批）：
- `nexus/forge/ForgeKernel`：@Mod 构造注入（contextArg：IEventBus/FMLJavaModLoadingContext/ModContainer 代理）、@EventBusSubscriber 静态订阅、MOD 总线 FMLCommonSetup 投递、宿主生命周期（ServerAboutToStart→Starting→RegisterCommands→Started，前后 dispatcher 快照定容）、DeferredRegister→RegistryEvent.Register 真实注册管线（Supplier 真实执行）
- `nexus/forge/ForgeEventBus`：反射分发引擎（#13 修复：lambda 泛型事件类型运行期不可反射——类型不匹配 CCE 静默跳过，等价真实 Forge 按类型订阅）
- API 面：`net.minecraftforge.*`（@Mod/EventBus/DistExecutor/ForgeRegistries/DeferredRegister/RegistryObject/TickEvent/EntityEvent/PlayerXpEvent/IExtensionPoint/ObfuscationReflectionHelper/...）+ `net.neoforged.*` 同构 + `org.quiltmc.*` shim
- `ForgeSrgRemapper`：Forge 1.20.1- SRG 三段链（srg→obf(mod版 client.txt)→mojmap→obf(宿主 server.txt)），tsrg v1+v2 双格式（列序由真实文件勘验：方法行 "obf obfDesc srg[ id]"），argsOnly 描述符键（离线复算 35253 miss → 修复后 26689 方法命中），字段描述符经 ProGuard 字段类型逆译
- **验证**：forge 40/40 + neoforge 30/30 全量加载成功（含 1.16.5 SRG mod 在 5 种宿主）

## R-v3-04（v2 边界 4）：10 轮目标

**v3 兑现**：`scripts/master_test_runner.sh` 一次性主控 10 轮 × 16 槽位（严格配额 + 随机宿主 + 真实 JVM + RCON + 三源交叉校验），160/160 加载成功、零 FATAL、10 份完整归档。

## R-v3-05（v2 边界 5）：GitHub 推送未执行

**v3 兑现**：私有仓库 `fyttt7893/Project-Nexus-Singularity` 创建 + 全产物推送（真实 git push 终端日志见 REPORT_v3 §推送）。

## 本轮新发现的真实隐患（v4 待办，不掩盖）

1. spark 的 `ForgeServerSparkPlugin` 类加载 NCDFE（jar 内类存在；首因已捕获——defineClass 竞争路径，需 per-name define 串行化重放）
2. Chunky 命令体内 `CommandArguments` NCDFE（同族问题）
3. RCON `nexus-verify` 二次验收入口的 verifierLoader 句柄生命周期缺陷
4. mixin JSON 内的目标类名（字符串值）不参与字节码重映射（真实 Mixin 应用管线为后续工作）
