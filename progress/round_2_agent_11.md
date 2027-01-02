# SA-2.11 Round 2 — F11 跨巢访问桥（nestmates 降级增强，SA-1.12 后续）

## STATUS
DONE — `access$NNN` 跨巢访问桥已落地（javac V55 前桥形态），编译通过；纯 JVM 冒烟 + 反向对照 + 顺序语义 + 真实 jar 回归全部通过。Round 1 的「跨巢私有访问执行期 IllegalAccessError」已知限制在**整巢在手**（`transpileAll` / `synthesizeNestBridges`）时被彻底消除；单类路径（类加载器逐类 `transpileIfNeeded`）在「声明者先于访问者被降级」时同样生效，其余情况保留直访 + 如实 WARN（绝不劣化为 NoSuchMethodError）。

## CHANGES（仅 src/nexus/load/JavaVersionTranspiler.java，1074 -> 1794 行）
1. **巢处理分支接入 treeRewrite**：`scan.nest && target < V55`（或显式请求）时新增 `nestBridge` 路径标志，与 record/sealed 同走 ASM Tree API（JDK-only，`ClassNode` 读写，FrameNode 原样回放，延续 flags=0 + `getCommonSuperClass` 红线，零帧重算）。
2. **声明侧桥合成 `synthesizeDeclarerBridges`**：为 nest 参与者（按字节内 `this_class` + `nestHostClass`/`nestMembers` 判定）自身的**私有方法/字段**合成包私有 `ACC_STATIC|ACC_SYNTHETIC` 桥：
   - 实例方法 -> `access$NNN(L<owner>;Args)Ret`（ALOAD 0 + 实参 + `INVOKESPECIAL`）；静态方法 -> `access$NNN(Args)Ret`（`INVOKESTATIC`）；
   - 字段读 -> `access$NNN(L<owner>;)T` / `()T`（GETFIELD/GETSTATIC）；字段写 -> `(L<owner>;T)V`（PUTFIELD/PUTSTATIC）；
   - **final 字段跳过写桥**（putfield/putstatic 对 final 仅允许出现在 `<init>`/`<clinit>`，合成即 VerifyError）；
   - 桥体直线码（无跳转 -> 无 StackMapTable），`maxStack`/`maxLocals` 按描述符精确计算（long/double 计 2 槽；flags=0 不重算，必须显式给足）；
   - **幂等**：`findExistingBridge` 以「synthetic static access$NNN 方法体内恰好引用该成员（字段桥匹配 get/put 操作码）」判定已有桥（含 javac 旧式 access$ 桥），只登记不重复合成；`nextBridgeName` 跳过类内已占用的 access$NNN 名。
3. **访问侧调用点改写 `rewriteNestAccesses`**：把对巢同伴私有成员的 `invoke*`/`get*`/`put*` 换成 `INVOKESTATIC <declarer>.access$NNN`。**操作数栈形态逐位不变**（`[this,args]`/`[obj]`/`[obj,value]` 原样进桥），故原 StackMapTable 帧继续有效、maxStack/maxLocals 无需改动。迭代器外批量替换（避免 CME）。只改写「声明者桥表可见且该成员确为私有」的访问点——**桥表不可见绝不盲改**（盲改会把本来合法的调用变成 NoSuchMethodError）。
4. **进程级桥表 `NEST_BRIDGE_TABLES`**（declarer -> 成员键 -> 桥规格）：单类路径靠它实现顺序容错（宿主先降级即发布桥表，成员后降级时完成改写）；**发布严格后置于序列化成功**（`publishNestResult` / 预通行第 5 步），绝不登记「字面上不存在」的桥。
5. **批量预通行 `nestBridgePrePass` + 显式 API `synthesizeNestBridges(Map)`**：解析 -> 按巢分组（NestMembers 与 NestHost 双向并集，宿主缺席时成员间仍可桥化）-> 声明侧合成建表 -> 访问侧改写 -> 仅重序列化被修改类（其余保持原 byte[] 引用）。两趟提交保证「声明者建表失败则其访问者一律不改写」。`transpileAll` 在目标 < V55 时自动调用（`versionGate` 只处理至少有一名参与者需降级的巢 -> 幂等：已降级集合零改动）。
6. **失败降级（既有语义不变）**：预通行/合成/改写任一异常 -> 该巢不桥化 + 一行 `[F11]` WARN，类仍按原路径完成版本降级（nest 桥缺失时回到 Round 1 的「执行期限制 + WARN」口径）；`transpile` 外层 catch 仍保证原始字节 + 恰好一行 WARN。
7. **缓存行为**：常规结果照旧进 CRC32 LRU（实测同一字节二次调用 hits=1 且同引用返回）；唯一新增例外——留有「桥表不可见」未解决访问点的结果**不缓存**（否则顺序限制会被固化到进程结束；声明者随后降级并发布桥表时，同样字节再降级即可完成改写，RetrySmoke 实测 +5 站点收敛）。
8. **可观测面**：新增 `nestBridgeCount()` / `nestRewrittenCount()`，`describe()` 追加 `nestBridges=<桥数>/<改写站点数>`；每类一行如实结果（`synthesized=N, rewritten=M[, UNRESOLVED=K ...]`，warnOnce 指纹去重）。开关：`-Dnexus.f11.nestBridges=false|off|0|no` 关闭桥化（回到 Round 1 口径）。
9. **红线不变**：net/minecraft 命名空间（键名 + 字节内 this_class 双判定）、module-info、preview(minor=0xFFFF)、非 class 字节在预通行与单类路径均原字节直通，绝不进入 ASM 改写路径。
10. 顺带修复：`anyNeedsDowngrade` 初版误用 `version >>> 16` 取 major——ASM 的 version 编码是 **minor<<16 | major**（`Opcodes.V17 = 0<<16|61`），已改为 `version & 0xFFFF`（该缺陷由冒烟测试捕获：预通行被误判为「无需降级」而整体跳过）。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 \
  -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa2_11_classes \
  src/nexus/load/JavaVersionTranspiler.java
```
结果：**EXIT=0（零错误）**。产物：`JavaVersionTranspiler.class` + 嵌套 `NestBridge` / `NestBridgeResult` / `RecordBridge` / `CacheEntry` / `ClassFileScan` / 匿名 ClassWriter×3。
依赖方兼容性（单独编译，均 EXIT=0，仅 deprecation/unchecked 提示）：`V8SelfTest.java`、`NexusClassLoader.java`、`NexusKernel.java`、`nexus/compat/JavaVersionTranspiler.java`（既有 API 签名零改动，仅新增 2 个 getter + describe() 追加字段）。

## SMOKE（JDK 21.0.13.1，全部真实执行；源码与驱动在 /home/z/my-project/sa211_smoke）
1. **nestmate 冒烟（Outer + Outer$Inner 互访私有成员，V65 -> V52）**：`transpileAll` 产出 10 座桥、改写 7 个跨巢私有站点（Inner->Outer 5：字段读/写、私有实例方法、私有静态方法；Outer->Inner 2）。
   - javap（V52 宿主）：`access$000(Lsmoke/Outer;I)I`、`access$001()Ljava/lang/String;`、`access$002(Lsmoke/Outer;)I`、`access$003(Lsmoke/Outer;I)V`、`access$004()Ljava/lang/String;`、`access$005(Ljava/lang/String;)V`、`access$006(Lsmoke/Outer;)J`；
   - javap -c（V52 成员）：`invokestatic smoke/Outer.access$002:(Lsmoke/Outer;)I` / `access$000` / `access$001` / `access$003`；
   - **真实 JVM 执行**：V52 类在 JDK21 上（无 nest 访问）装载 + 执行 `runInner=120, probe=83`，与 V65 原件 golden **逐值一致**；
   - 幂等：重复 `transpileAll` 逐字节相同；对已 V52 集合再降级零改动。
2. **反向对照（关闭桥化）**：同样 V52 降级后执行 -> `IllegalAccessError: class smoke.Outer$Inner tried to access private field smoke.Outer.counter`（精确复现 Round 1 限制，证明修复来源就是桥）。
3. **顺序语义（单类路径 = 类加载器真实形态）**：hostFirst -> 成员改写 5 站点、执行通过（120）；memberFirst -> 成员保留直访 + `UNRESOLVED cross-nest sites=5` 如实 WARN、执行期 IllegalAccessError（**不是** NoSuchMethodError），且该结果不缓存 -> 宿主发布桥表后同样字节重跑即收敛（+5 站点）。
4. **组合面**：record 降级 + 巢桥同时生效（ACC_RECORD 清除、超类 -> Object、Record 属性删除、私有 `secret()` 桥化，`Rec(21).runHelper()=42` 真实执行）；私有构造器跨巢访问维持 IllegalAccessError（本轮边界，非 NoSuchMethodError）；真实 `net/minecraft/Fake` 类在预通行中逐位不变（红线）。
5. **真实 jar 回归（datafixerupper 467 类，V61 -> V52）**：transpiled=467 rejected=0，**856 座桥 / 170 个跨巢私有站点改写**，467/467 类装载 + 初始化通过（含 140 座带 long/double、32 座带数组的桥 -> 验证器对 category-2 槽位计算认可）；桥化开关关闭时同样 467/467（无回归），Codec 编解码负载两种模式输出一致；体积代价 +3.7%（2.09MB -> 2.17MB）。

## REQUESTS
1. **装载器侧整巢接线（建议下一轮）**：`NexusClassLoader` 目前逐类 `transpileIfNeeded`（单类路径，顺序受限）。建议在 jar 预扫阶段按 NestHost/NestMembers 聚类，对整巢调用一次 `synthesizeNestBridges`（或批量 `transpileAll`），即可把 memberFirst 情形也归零；本任务未改该文件（文件所有权限制）。
2. **私有构造器跨巢桥化**：需把 `NEW+DUP+invokespecial <init>` 三指令序列改写为 `INVOKESTATIC access$NNN` 返回实例，涉及未初始化帧（StackMapTable 中的 uninitialized 类型），需帧重写或「仅当 NEW 与 invokespecial 之间无 FrameNode 时改写」的保守策略。
3. **接口私有方法桥化**：需 `INVOKEINTERFACE` 形态桥（javac 对接口私有方法即发 invokeinterface），本轮为避免产出未验证字节码如实跳过。
4. **MethodHandle / invokedynamic 引用私有成员的跨巢访问**：需重写 BootstrapMethods 参数（CONSTANT_MethodHandle -> 桥方法句柄），与 SwitchBootstraps / StringConcatFactory 去糖同属后续增强。
5. **保守桥化的体积**：当前为声明侧「全部私有成员」桥化（单类路径无法知道哪些成员被访问，只能保守），DFU 实测 +3.7%。若未来接入整巢预扫，可改为「按需桥化」进一步压缩。
