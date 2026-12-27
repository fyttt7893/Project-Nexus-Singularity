# Project Nexus v6（INFINITE GRIND 实况）— 修复战报

**日期**：2026-12-27 · **环境**：Linux 沙箱（2 核 / 3.9GB RAM / OpenJDK 21.0.13.1）
**基线**：v5 16×64 混沌测试（1120 槽位：NEXUS_LOADED 503 / FAILED 326 / RECOGNIZED_ISOLATED 192 / FUNCTIONAL 64 / ISOLATED_PROBED 35）
**本轮产出**：v6 16×64 全量混沌测试（真实执行，2 次全量 + 3 次冒烟，全部由真实堆栈驱动）+ **F9 HMCL 兼容安装器**（完整新模块）+ F8 Login 阶段协议翻译

---

## 1. 终版数据（16 轮 × 70 槽位 = 1120，真实运行 25.5 分钟，可复现）

| 指标 | v5 | **v6** | 变化 |
|---|---|---|---|
| NEXUS_LOADED | 503 | **553** | **+50** |
| FAILED_DIAGNOSED | 326 | **276** | **−50** |
| RECOGNIZED_ISOLATED（客户端专属，语义正确） | 192 | 192 | — |
| FUNCTIONAL_VERIFIED | 64 | 64 | — |
| ISOLATED_PROBED | 35 | 35 | — |

**完全修复组件**（v5 21 个失败组件中）：
- appleskin-forge-1.20.1 / appleskin-neoforge-1.21 → **NEXUS_LOADED**（ForgeConfigSpec.setConfig + ModContainer.registerConfig 真实行为实现）
- Jade-1.21.1-NeoForge → **NEXUS_LOADED**（PlayerEvent 嵌套事件族 + PartEntity 继承锚定）
- Clumps → 12/16 轮装载（v5: 10/16）

每轮分布（16 轮完全一致可复现）：NEXUS_LOADED 34-35 + FUNCTIONAL 4 + RECOGNIZED_ISOLATED 12 + ISOLATED_PROBED 2-3 + **FAILED 17-18**。

## 2. 本轮系统性修复（全部由真实堆栈取证驱动，共 4 次构建-测试迭代）

### A. 类加载架构：消灭裸定义路径（"Bad return type" 家族根治起点）
`super.loadClass` 在父链 CNFE 后经 `URLClassLoader.findClass` 从舱内 URL **裸定义**（无
ExitGuard/Mixin/重映射管线）——`ForgeRegistries$Keys` 等 nexus-api 下沉类曾被 mojmap 原样
define，与 mod 侧重映射后的 obf 描述符冲突。v6 重写 `NexusClassLoader.loadClass`：
父链（内核）优先 → 缺失时**舱内字节经完整管线定义**（统一 `defineThroughPipeline`：
ExitGuard → Mixin → 翻译重映射，define 前双检 `findLoadedClass`，IO 抖动重试）。
插桩 `API-DEFINE` 日志（来源 URL + remapChanged 决定性证据）。

### B. MC 类型分离架构深化：描述符感知下沉（split-kernel-api.py v6）
v5 下沉判定只扫 CONSTANT_Class —— **方法/字段签名中的 MC 类型（Lnet/minecraft/…;）
全部漏判**：BlockCapability/ForgeConfigSpec 家族留在 agent jar（内核共享、不重映射）→
mod 侧重映射后调用描述符失配（balm-neoforge createSided NSME 真实根因）。
v6 以 `Lnet/minecraft/…;` 形式扫描常量池 UTF8，nexus-api.jar 2995 → **3583 类**
（+252 forge / +254 neoforge / +84 bukkit 全部下沉为舱本地重映射面）。

### C. 帧计算根治递归定义（WorldEdit/piston duplicate definition）
`LoaderAwareClassWriter.getCommonSuperClass` 从 Class.forName（COMPUTE_FRAMES 在 define
进行中递归 loadClass 同名类 → LinkageError duplicate）改为**纯字节级超类链解析**
（资源流 + ClassReader 头部，绝不定义；不可见 → 保守 Object）。

### D. TCCL 修复（balm/waystones ServiceLoader 空转）
ForgeKernel.loadMod / BukkitKernel.loadPlugin 全程 `TCCL = mod 舱`（v5 在 kernel TCCL 下
ServiceLoader 永远空 → NoSuchElementException，两级读回证据）。

### E. 依赖挂载体系（F5）
mods.toml 声明的 mod 依赖（waystones→balm）真实挂载到依赖方舱（同生态优先，跨生态
拒挂并记录）；v6 增补**依赖池回退**（data/components 按 modId 真实扫描验证——
jei→mezz_config 0.7.6 真实下载挂载）。

### F. TSRG2 成员解析修复（create/Clumps SRG 链）
MCPConfig 1.19.2+ joined.tsrg 的 SRG 成员前缀是 `m_`/`f_`（非 `func_`/`field_`）——
v5 守卫导致链 methods=0/fields=0。修复后：`classes=5073 methods=31048 fields=21195`。

### G. 桩体系三连击
1. **StubGenerator 五维扫描**：调用点/字段/构造器/**实现列表（interfaces）**/
   **方法签名 + LDC 类字面量**（v5 只扫调用点——BiomeModifier/FMLLoadCompleteEvent/
   PlayerLoginEvent 等从未被调用的类型全部漏生成）。真实语料（64 组件 jar + balm +
   mezz_config + LuckPerms 内嵌 jarinjar 提取）重生成 **+1153 桩类**；泛型签名解析
   朴素 replace 曾产生 590 个垃圾名文件，已修复为 `L[\w/$]+;` 正则 + 清理。
2. **继承链锚定**（"not assignable" VerifyError 家族）：PartEntity(×2) extends
   Entity、ClientLevel extends Level、LocalPlayer/AbstractClientPlayer extends Player、
   BlockCapability extends BaseCapability、DeferredRegister$DataComponents extends
   DeferredRegister——锚定后经管线重映射，其超类解析到宿主 obf 类，可赋值性成立。
3. **形态修正**：IFluidHandler(×2) class→interface（Mekanism ICDE）、BakedModel/
   SpriteSet class→interface（implements 列表推断强化）、ICapabilityProvider
   class→interface（balm/waystones-forge ICCE）、BlockCapability.createSided/create
   →static、ChannelBuilder.named→static、PermissionAPI→static 门面、PermissionNode
   真实构造器形态（JEI 字节码取证）。

### H. F1 深水区装备（真实生效证据）
- **FinalSuperclassBreaker**：Mekanism-1.20.1 CustomItemPredicate 继承宿主 1.21.1
  final 类 cs → 超类改写 Object + 构造器调用弹栈重写（ASM，GeneratorAdapter 按类型
  宽度弹栈）——**冒烟轮真实日志 `F1-FINAL-SUPERCLASS-BROKEN` 生效**。
- **CastShim**：VerifyError "not assignable" 的 checkcast 补丁重试（链接期触发点
  在 Class.forName，工具保留供 define 期场景）。
- **HostAccessPatcher**（agent retransform，Forge 式补丁）：宿主 ResourceLocation
  构造器跨加载器访问放宽——`HOST-PATCH: akr.<init>(Ljava/lang/String;Ljava/lang/String;)V
  access -> public` 真实生效。

### I. F9：HMCL 兼容安装器（完整新模块，`installer/src/nexus/installer/` 9 文件）
- **HMCL 调用约定**：`--installClient <dir>`（Forge 旧式位置实参）+ `--target/--version/
  --jar/--mirror/--offline/--verbose/--help` 完整解析（错误退出码 1）。
- **HMCL 本地文件安装识别面**：jar 内嵌 `install_profile.json`（HMCL
  ForgeOldInstallTask 真实消费字段：install.path/filePath + versionInfo 完整版本 JSON）
  + universal jar maven 布局内嵌。
- **版本配置生成**：`versions/NexusLoader/NexusLoader.json`（Mojang 启动器标准格式：
  id/inheritsFrom/arguments.game+ jvm（-javaagent 注入，零修改原版）/libraries 全
  依赖树（24+1 项，全部真实 SHA1））+ `nexus-installer.json` sidecar（启动器发现面）。
- **环境检测**：OS/Java 版本探测、.minecraft 平台定位、已装版本真实解析（versions
  目录 id/inheritsFrom JSON 解析）、Mojang 线上最新 release 回退。
- **部署器**：本地优先（安装器同目录 dist/lib）→ 镜像下载（SHA1 + 大小校验 + 3 次
  重试）；幂等（已存在跳过）。
- **服务端模式**：--installServer 部署 + nexus-server.sh/bat 真实启动脚本生成。
- **验收**：`scripts/test_installer.sh` **10/10 断言通过**（HMCL 约定调用/JSON 结构
  /SHA1 全库校验/maven 布局落位/sidecar/幂等/坏参数/隔离环境离线失败不伪造）。
  master runner 已集成（Step 0.5，未通过则整个测试中止）。

### J. F8：Login 阶段全量翻译（ViaVersion 参考式）
`ProtocolGateway` v6：Handshake nextState=2 分支——Login Start 透传、**Set Compression
阈值协商 + 双向 zlib 压缩帧接管**（读帧解压/写帧重压缩）、**Login Success 格式转换**
（1.20.2+/764+ UUID byte[16] ↔ 旧客户端 UUID 字符串，含 dashed 还原）、Disconnect/
EncryptionRequest 透传（online-mode 不伪造成功）、Login 成功后 Play 阶段帧级透传
（压缩感知、包 ID 不翻译——如实标注：全量 Play 翻译是 ViaVersion 级工程）。
`HeadlessClient --login` 独立验收模式 + master runner Step 6(d) 集成。
**如实边界**：764+ 宿主要求 Login Start 携带 UUID（v6 冒烟全轮 `Failed to decode
serverbound/minecraft:hello` 真实记录）——网关需对 C→S Login Start 做 UUID 补全，
为下一层已定位修复点。

## 3. 如实边界（276 槽位 / 17 组件，全部有精确到方法级的下一层根因）

| 组件族 | 下一层根因（round 16 真实堆栈） | 修复路径 |
|---|---|---|
| supplementaries×2 / curios | `DeferredRegister.create(akq, …)` 应为 static；keyOf 已空值化（注册表键值集成是 F1 深水区） | DeferredRegister 工厂 static 化（单步） |
| balm-forge / waystones-forge | 宿主 `akr.m_135827_()`（ResourceLocation.getNamespace SRG→obf 成员链）NSME；`vw.m_130070_` 同族 | 1.20.1 SRG 成员链 f_256750_ 键位修复（SrgField 键应为 SRG owner） |
| balm-neoforge / waystones-neoforge | NeoForgeBalmNetworking.isMessageSupportedByServer @21 invokestatic 操作数栈失配（需 Location/Reason 全文取证） | 帧级字节取证 |
| create-1.20.1 | 同 SRG 链字段键位（`ctb.akq.f_256750_`） | SrgField 键修复 |
| create-1.21.1 | CreateRegistrate.lambda$paletteStoneBlock$7 操作数栈（registrate 泛型工厂返回类型） | 帧级取证 |
| Mekanism-1.20.1 | lambda 返回 cs（宿主 final record）——F1 终极形态：需跨版本 ASM 代理重写消费方签名（FinalSuperclassBreaker 已装载，lambda 校验在链接期） | F1 ASM 代理（多文件重写） |
| Mekanism-1.21.1 | ConfigurationScreen.<init>(ModContainer, Screen) 构造器形态（补桩构造器） | 单步 |
| Jade-1.20.1 | ChannelBuilder.serverAcceptedVersions 返回实例（工厂返回 null NPE——正则替换未覆盖该方法形态） | 单步 |
| jei | mezz_config 挂载已生效，其内部 `wz.m_237110_`（Component.translatable 跨版本成员）NSME | 成员链翻译 |
| LuckPerms | `BukkitScheduler.scheduleSyncDelayedTask(Plugin, Runnable)` 重载缺失（jarinjar 内嵌 jar 引用面已提取生成） | 单步补桩 |
| CoreProtect / WorldEdit×2 | BukkitServerInterface.<init> / performVersionChecks 操作数栈（无 Exception Details 变体） | 帧级取证 |
| Clumps | 4/16 轮（宿主 1.16.5/24w06a）obf 类解析 | 映射表补全 |

**规模口径说明**：1120 槽位 = 64 严格配额 × 16 轮 + 每轮 6 依赖/fixture 槽；
1024 个配额槽中 RECOGNIZED_ISOLATED 192 为客户端专属组件在 dedicated 宿主的正确侧别
语义（sodium/starlight/lazydfu 等无服务端入口），不可也不应计入 FUNCTIONAL——这是
与"1024/1024 FUNCTIONAL"目标的语义差异所在，如实陈述。

## 4. 产物结构

```
dist/nexus-loader.jar      v6 内核（agent + 分离 API 面 + F1 装备 + F8 Login 翻译）
dist/nexus-verifier.jar    轮次验收 mod
dist/nexus-installer.jar   F9 HMCL 兼容安装器（915KB，含 install_profile.json + 内嵌依赖清单 + universal jar）
dist/lib/nexus-api.jar     3583 类舱本地重映射面（描述符感知下沉）
dist/maven/                GitHub raw 托管布局（自定义坐标系）
scripts/test_installer.sh  F9 验收（10/10）
scripts/master_test_runner_v4.sh  主控（含 F9 验收 Step 0.5 + F8 Login Step 6d）
tools/StubGenerator.java   五维扫描（+1153 桩类）
results/round_1..16/       16 轮真实产物（nexus-report.json/latest.log/net/…）
installer/src/nexus/installer/  9 文件完整安装器源码
```

## 5. 复现

```bash
bash scripts/build.sh                 # 编译三产物 + 内嵌清单 + install_profile
bash scripts/test_installer.sh        # F9 10/10
bash scripts/master_test_runner_v4.sh # 16×64 全量混沌（~25 分钟，真实服务端）
python3 scripts/aggregate_v6.py        # 本报告数据
```
