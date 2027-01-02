# SA-1.12 Round 1 — F11 JavaVersionTranspiler 降级转译加固

## STATUS
DONE — 覆盖面核验 + 三项加固全部落地，编译通过，真实 JVM 字节级/装载级自测全部符合预期（含 datafixerupper/authlib 等 3 个真实三方 jar 全量降级零解析失败）。

## 覆盖面清单（核验结论）
| 特性 | 处理 | 证据 |
|---|---|---|
| record -> 普通类 | **新增真实降级**（原实现为 REJECT）：清 ACC_RECORD、删 Record 属性、超类 java/lang/Record->Object（含构造器 invokespecial、类级 Signature 前缀）、equals/hashCode/toString 由 ObjectMethods indy 改写为 RecordBridge 直调（直线码零帧重算）；组件访问器为普通方法原样保留；用户显式覆写成员不动 | Probe/DFU/authlib 共 28 个真实 record 降级；JDK21 装载实测 `isRecord=false`、equals/hashCode/toString 语义与 record 规格一致（`Once[rule=null]`） |
| sealed -> 普通类/接口 | **新增真实降级**（原实现为 REJECT）：PermittedSubclasses 删除（permits 移除） | Shape 接口 V65->V52，属性表已无 PermittedSubclasses |
| switch 模式匹配 | 检测（BootstrapMethods 解析 SwitchBootstraps owner）+ 目标 < V65 一次性 WARN（无法安全去糖，装载/验证不受影响） | PatSwitch V65->V52 实测 WARN 触发 |
| 文本块 | 确认无字节码差异（纯常量池字符串），无需处理 | — |
| nestmates（NestHost/NestMembers） | **成对保留**（Tree 一等字段原样回放，绝不单侧删除）。实测证明：JVM 对 < V55 类文件不启用巢访问检查（属性版本门禁），且 javac V55+ 产物无 access$NNN 桥 -> 跨巢私有访问属执行期已知限制，一次性 WARN 如实告知 | Outer2 V52 输出仍含 NestHost/NestMembers 对；DFU 全量降级 463/467 初始化通过，4 例失败均为该已告知执行期限制（非装载/验证失败） |
| Record 属性 | 删除（recordComponents 置 null） | javap 属性表无 Record |
| PermittedSubclasses 属性 | 删除（目标 < V61） | 同 sealed 行 |
| instanceof 模式匹配 | 纯 checkcast 字节码，无需处理 | — |
| string concat indy | 检测 + 目标 < V55 全局一次性 WARN | Outer/PatSwitch 实测 WARN 触发 |

## CHANGES（仅 src/nexus/load/JavaVersionTranspiler.java）
1. **属性同步处理补齐（ASM Tree API）**：新增 `treeRewrite`（ClassNode 读写，FrameNode 原样回放，延续 flags=0 帧表红线与 getCommonSuperClass 防御）+ `downgradeRecord`（record 四步改写 + 三件套桥接，直线码：无跳转 -> 无 StackMapTable -> 零帧重算）；新增嵌套 `RecordBridge`（反射按组件名读 private final 字段，unnamed module setAccessible 可用，失败优雅降级恒等语义 + 一次性告警，全方法 catch Throwable 绝不外抛）。Tree 失败时：record -> REJECT（无纯字节兜底）；sealed -> 头部级降级 + WARN。
2. **net/minecraft 红线**：`isVanillaNamespace`（点分/内部名/.class 尾三形态）+ 字节内 this_class 双重判定，命中即原字节直通 + 一次性 WARN，绝不进入任何 ASM 改写路径（实测 FakeVanilla 输出与输入逐字节相同）。
3. **失败降级绝不抛出**：`transpile` 外层 catch Throwable -> 原始字节 + 恰好一行 `[F11] transpile failed for <cls> ... original bytecode kept`；全部日志调用经 safeWarn/safeResult 包裹（日志器故障不影响结果）。
4. **CRC32 缓存**：`(CRC32 | length<<32) -> 结果` 进程级 LRU（512 条），命中需全字节比对 + 目标档比对双确认（碰撞不可能返回错误结果）；直通路径不占缓存；新增 `cacheHitCount()` 与 describe() 的 `cacheHits=` 字段。实测：二次调用 hits=1 且同引用返回，同长度篡改字节不误命中；transpileAll 二次调用 9/9 全命中零重写。
5. **字节级扫描扩展（零 ASM 依赖）**：新增 this_class 解析（vanilla 判定）、BootstrapMethods 结构化解析（SwitchBootstraps / ObjectMethods / StringConcatFactory 依赖检出）；module-info 直通、preview 拒绝、condy 拒绝、幂等直通、拒绝指纹去重等既有行为全部保留；每真实降级仍恰好一行 `[TRANSPILER] <cls> V<major> -> V<target>`（可选 `[downgraded: record->plain-class, sealed-permits-removed]` 后缀）。

## COMPILE
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 \
  -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_12_classes \
  src/nexus/load/JavaVersionTranspiler.java
```
结果：**COMPILE-OK**（EXIT=0，零错误；产物含 RecordBridge/CacheEntry 等嵌套类）。依赖方兼容性：V8SelfTest.java、NexusClassLoader.java、NexusKernel.java 单独编译均 EXIT=0（describe()/transpiledCount()/rejectedCount()/passthroughCount() 签名未变，仅新增 cacheHitCount()）。

## 自测证据（JDK 21，全部真实执行）
- record：Probe V65->V52 装载 + equals(同/异/null/异类)/hashCode/toString/访问器全部正确；datafixerupper 25 record + authlib 3 record 真实降级，`PointFreeRule$Once` 桥接语义实测通过。
- 全量 jar 扫描：authlib 109 / datafixerupper 467 / sponge-mixin 4 / log4j-api 4 / snakeyaml 2 / adventure-logger 1 / fabric-loader 1 类降级，**parseFail=0、意外 rejected=0**；DFU 467 类在 JDK21 上 463 类完整链接初始化（4 例为已 WARN 的跨巢私有访问执行期限制）。
- 边界：V70（超 ASM 支持档，V8SelfTest 场景）经头部兜底成功降级；preview(minor=0xFFFF) 与截断类均 REJECTED 保留原字节；net/minecraft 类原字节直通；nest 属性成对保留；CRC32 缓存命中/防碰撞如上。

## REQUESTS
1. **跨巢私有访问的彻底修复**（后续轮次）：对目标 < V55 的降级合成 access$NNN 桥（全程序分析巢成员私有访问点），可把 DFU 的 4 例执行期 IllegalAccessError 归零——本轮已如实 WARN，属已知边界。
2. SwitchBootstraps 去糖（typeSwitch -> if-else 链）与 StringConcatFactory 去糖（indy 拼接 -> StringBuilder）同属后续增强，当前为透明 WARN 口径。
3. 构建侧确认：打包脚本需包含新增嵌套类 `JavaVersionTranspiler$RecordBridge.class`（与外层类同文件编译产物，正常全量编译自动携带）。
