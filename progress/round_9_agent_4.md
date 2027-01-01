# Round 9 Agent 4 (SA-9.4 / R9-4) 进度

任务: create 族跨 loader 面复验（C 簇 3 槽：create-1.20.1 / create-1.21.1 / create-aeronautics）
承接: R8-4（HostFieldBridge 访问桥）+ R8-5（bundled @Mod 下钻 + ModelBuilder 继承归位）

## 状态
- [x] 00 进度文件建立
- [x] 01 chaos2 C 簇勘验（R01 host=1.21.1 三槽仍 FAILED，新签名三态定性，见下）
- [x] 02 R8-4 遗留 :183 Lazy.of ICCE 根因（CP InterfaceMethodref vs class 桩 tag 失配，R6-2 理论证伪）+ 双 Lazy 桩修复
- [x] 03 bundled @Mod 下钻 chaos2 生效验证（aeronautics classes=1136 + @Mod 构造入栈）+ 内嵌依赖声明可见性修复
- [ ] 04 编译验证 + 伪场景 + 报告（≤120 词）

## 01 chaos2 R01 C 簇勘验（results/round_1/nexus-loader.log:4694-4696）
- create-1.20.1（forge）: `ICCE: Method 'Lazy.of(Supplier)' must be Methodref constant`
  @ AbstractRegistrate:183 ← R8-4 :181 HostFieldBridge 已过（:183 为下一阶）→ ② 根因。
- create-1.21.1（neoforge）: `NSME: Lazy.of(Supplier)` @ AbstractRegistrate:173，
  [NSME-BRIDGE MODLIB_API] 仅分类标注——neoforge Lazy 桩缺静态 of → ② 根因（neoforge 半）。
- aeronautics: `NCDFE com/simibubi/create/foundation/particle/ICustomParticleData`
  @ AeronauticsNeoForge.<init> ← R8-5 下钻生效（外层 classes=0→1136，@Mod 已构造）
  → ③ 依赖声明可见性根因。

## 02 根因（二阶实证，全静态）
- javap Registrate-MC1.20 NonNullSupplier.lazy bci1: `invokestatic InterfaceMethodref
  Lazy.of`——CP tag=InterfaceMethodref；R6-2 桩=class+静态 of → 成员可解析但 tag 失配
  → ICCE 持续（"缺员论"证伪：/tmp/r94/icce A/B/C 实验——class 桩 ICCE 复现，interface 桩 PASS）。
- 全语料 444 引用扫描（LazyRefScan，ASM）：forge owner 441 引用 100% itf=true
  （registrate MC1.20 / Mekanism-1.20.1 / TConstruct-1.16.5）；neoforge owner 3 引用
  100% itf=false（registrate MC1.21）。shape 扫描：零 extends/implements/NEW/ctor 调用
  ——forge Lazy 桩 class→interface 转换语料安全。
- 修法：forge Lazy 桩改 interface（extends Supplier，static of 返回记忆化匿名实现，
  语义 R6-2 平价）；neoforge Lazy 桩保持 class + 补 static of + 记忆化 get()。
  NsmeBridgeForgeLazy.ofBridge 改静态 of 反射优先（接口形态），legacy ctor 回退保留。

## 03 aeronautics 依赖根因 + 修法
- 外层 lowcodefml 壳 toml 仅声明 neoforge/minecraft；内层 aeronautics toml 声明
  create/sable/simulated/jei → modDependencies 只读外层 → create 未挂舱 → NCDFE。
- 修法：JarIntrospector 内嵌下钻时捕获内层 META-INF/{neoforge.,}mods.toml 字节；
  ModScanner 扫描后合并内层 dependencies（MiniToml，双引号/非引号表头双查）；
  DependencyMount 挂载依赖 jar 后对其补 collectJarJar（依赖的 jarjar 链同舱可见）。

## 04 实施（名下文件）
| 文件 | 变更 |
|---|---|
| src/net/minecraftforge/common/util/Lazy.java | class→interface（extends Supplier）+ static of 返回记忆化匿名实现（R6-2 语义平价：不预求值/恰好一次/null 容忍），BehaviorProbe 观测面保留 |
| src/net/neoforged/neoforge/common/util/Lazy.java | 保持 class + 补 static of(Supplier) + get() 记忆化（原 get 恒 null）；不显式空构造器（EMPTY_CTOR 门禁，隐式无参 <init> 即在） |
| src/nexus/translate/nsme/NsmeBridgeForgeLazy.java | ofBridge 两段路由：静态 of 反射优先（接口形态）+ legacy ctor 回退；头注根因修正（缺员论→CP tag 失配） |
| src/nexus/scan/JarIntrospector.java | scanBundledJarJar 捕获内层 mods.toml 字节 → Stats.bundledModTomls（仅外层 0 @Mod 时，R8-5 门不变） |
| src/nexus/scan/ModScanner.java | scanDeep 尾部 collectBundledDependencies（FORGE/NEOFORGE 门 + 双表头查 + 去重 + 过滤同 readForgeToml） |
| src/nexus/core/NexusKernel.java | buildLoader DependencyMount：挂载依赖 jar 后补 collectJarJar(depJar)（R9-4）+ depJarSeen 判重 |

## 05 验证记录（全静态，未跑真实游戏）
1. 编译：全量 7786 源 javac（build.sh 同 CP，未跑 build.sh——混沌互斥锁纪律）exit=0；
   forge Lazy.class=interface+static of，neoforge Lazy.class=class+static of（javap 实锚）。
2. A/B 伪场景（/tmp/r94/harness，真 registrate 字节码 × 桩域父子加载器，unnamed×unnamed）：
   - A1 旧 dist 桩 × MC1.20：ICCE "must be Methodref constant" ——与 chaos2 R01 诊断逐字一致；
   - A2 新桩 × MC1.20：PASS + lazy.get() 双读记忆化一次（r94-value ×2）；
   - B1 旧 dist 桩 × MC1.21：NSME 'Lazy.of(Supplier)' ——与 chaos2 R01 逐字一致；
   - B2 新桩 × MC1.21：PASS + 记忆化 round-trip。
3. 自检：NsmeBridgeForgeLazy.selfTest PASS（behavior=real interface stub）；
   NsmeBridgeConsumption.selfTest PASS（duplicate-member guard 影子拒装=真类优先，
   R9-10 持久化往返同过）；ofBridge 静态 of 路由 + null 容忍 PASS。
4. aeronautics 依赖扫描（真 jar）：deps=[create, sable, simulated, jei, flywheel]
   （create=关键，跨槽挂载将生效；jei 跨生态 v6 守卫跳过、sable 池缺席如实记账）；
   对照 6 个 jarjar 携带组件：其余 5 个外层 @Mod>0 → 零下钻零扰动（supplementaries
   deps=[moonlight,create,amendments,quark,farmersdelight,sodium] 系外层 toml 原值——
   chaos2 R01 DependencyMount 证据吻合，非本轮引入）。
5. code_review.sh：[1/2/3/5/7/8/9/10] PASS；[4/7] FAIL=TranslationEngine（R8 期遗留，
   非本任务）+ ForgePatchMemberBridge WARN（SA-9.3 并行新文件）；[6/7] FAIL=docs
   metric 漂移（并发新文件累计，本轮零新增文件）。

## 06 chaos2 盯梢（任务①持续态）
- R01（1.21.1）C 簇三槽 FAILED_DIAGNOSED（签名见 §01）——旧 dist 诊断，与本轮
  A1/B1 负控逐字一致（根因模型闭环）。
- R02（24w06a）`FATAL: fetch failed`——工程面（资产抓取失败），整轮中止，非 mod 面。
- R03（1.16.5）/R04（1.18.2）进行中。本轮修复需下次 dist 重建后进引擎验证。

## REQUESTS（转主代理）
1. dist 重建时机：chaos2 结束后按 R9-15 互斥锁流程重建——三修复（forge Lazy 接口化 /
   neoforge Lazy 补员 / aeronautics 内嵌依赖可见性 + 依赖 jarjar 链）同批入引擎。
2. C 簇后续失败面预判：create-1.20.1 过 :183 后 t3c/f_256750_ NSFE（SRG_MEMBER 族，
   R9-2 承接中）；aeronautics 过 create 挂载后潜在 sable 缺库（外部依赖，池内无 jar，
   构造链触达即 NCDFE——如实记账，勿造桩）。
3. E2 豁免家族 +1 属 SA-9.3（ForgePatchMemberBridge 新形态 WARN 未复核）——非本任务。

## 纪律
只读盯梢 chaos2（不 pkill / 不重跑）；静态验证（不跑真实游戏）；JDK21 javac；未动 git。
