# Round 2 Agent 3 (R2-3) — ObfuscationReflectionHelper 接 SRG 链（R1-6 REQUEST #3 落地）

STATUS: DONE

## 任务
net/minecraftforge/fml/common/ObfuscationReflectionHelper（内核 API 面，可动域）行为级接
TranslationSession.srgChain()（ForgeSrgRemapper.resolveField/resolveMethod/mapDescRuntime）。

## 改动（名下仅 1 文件：src/net/minecraftforge/fml/common/ObfuscationReflectionHelper.java）
- 会话定位 currentSession()：①栈帧调用方类加载器（StackWalker RETAIN_CLASS_REFERENCE，
  跳过本类/自身加载器帧）②TCCL 父链兜底；经加载器 public session() 反射取得（NexusClassLoader
  child-first 持会话、本类 parent-first 共享——不引 nexus.load 编译期依赖，避免可动域新引用面）。
  访问器按加载器类缓存（ConcurrentHashMap，负缓存 NO_SESSION；不持舱实例，不碍 R-02 卸载）。
- findField(Class,String)（原 private 公开化，签名/throws 不变）：SRG 形名先
  chain.resolveField(owner, srgName, "")（srg id 全局唯一→名称级键命中）；解析名优先、
  原名回退（旧语义保留），父类链 getDeclaredField；全 miss 抛真实 NoSuchFieldException。
- findMethod(Class,String,Class...)(新增，1.12.2 FML 语义面/unchecked)：参数类型构造 args-only
  desc，desc 候选=运行期 desc + mapDescRuntime 桥译形态（mod 命名空间→宿主 obf；对宿主形幂等）；
  resolveMethod 解析名优先/原名回退；全 miss 抛 IllegalStateException（Forge UnableToFindMethod 语义）。
- getPrivateValue/setPrivateValue 泛型包装：经 findField 自动同链（签名未动）。
- methodExists（Clumps 注册路径）：SRG 形名先 resolveMethod 再存在性检查。
- 诊断：无会话 warn 一行 / 未解析回退 warn 一行 / 命中 info 一行——去重 128、打印 32
  （镜像 ForgeSrgRemapper.recordMiss 防风暴纪律）；isSrgMemberName 本地镜像
  （彼方法包私有，NsmeBridgeSrgMember 同款先例）。
- 引用方向核对：新增 import 仅 nexus.core.NexusLogger / nexus.translate.ForgeSrgRemapper /
  nexus.translate.TranslationEngine（可动域→内核域=合法，内核先加载；NexusLogger 为同域既有惯例，
  ForgeConfigSpec/ModLoadingContext 等先例）；未引入任何内核→可动域引用（全仓 grep：nexus/* 无
  本类引用）。findMethod 全 miss 抛真实异常（R1-6 要求：不静默伪造）。

## 设计事实（如实）
- 运行期无字段类型/方法返回类型：findField desc 传 ""（任务规定）、findMethod desc 为 args-only；
  链 ② 全局键存完整 desc（含返回），故实际命中主力=③ 名称级全局键（链自带设计：
  "srg id 全局唯一——desc 不可得兜底"）+ desc 桥译后的全局键形态。mapDescRuntime 桥在参数类为
  未重映射 SRG 形类名（bay 内以原名 define）时产生非恒等翻译。
- resolveMethod/resolveField 自身全链容错（miss 返 null 记日志），外层再兜一层（反射门面绝不
  中断加载）。

## 验证
1. 任务命令编译：`javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r2a3final
   src/net/minecraftforge/fml/common/ObfuscationReflectionHelper.java` → exit 0。
2. 下游兼容：NexusKernel/NexusClassLoader/TranslationEngine/fml.util+neoforged.util 双桩
   全量编译 → exit 0（API 面兼容）。
3. /tmp 临时行为 main（伪造带 srg 形名会话：ForgeSrgRemapper 私有构造反射实例 + 公共映射表
   直填 + TranslationSession 包私有构造同包可达 + FakeBayLoader 子优先定义 testmod.Caller，
   真实拓扑=mod 类在舱/本类 parent-first 共享）——16/16 断言 PASS，exit 0：
```
[PASS] bay loader defines testmod.Caller (child-first)
[INFO] ObfuscationReflectionHelper: SRG field 'field_99999_x' -> 'realSecret' on testmod.Caller$TestTarget
[PASS] A stack-route findField srg->host hit: realSecret=REAL-VALUE
[PASS] B getPrivateValue wrapper via chain: REAL-VALUE
[PASS] C TCCL-route findField resolved: realSecret
[WARN] ForgeSrgRemapper: SRG field mapping miss ... name=field_88888_y desc= (...load NOT interrupted)
[WARN] ObfuscationReflectionHelper: SRG chain did not resolve field 'field_88888_y' ... — falling back to original name
[PASS] D unresolved srg name falls back to original name
[WARN] ...field_77777_no... falling back to original name
[PASS] E real NoSuchFieldException: java.lang.NoSuchFieldException: field_77777_no
[INFO] ObfuscationReflectionHelper: SRG method 'func_77777_z' -> 'hostMethod' ...
[PASS] F findMethod srg->host: hostMethod() -> HI:ok
[PASS] G findMethod original-name fallback
[PASS] H findMethod miss -> IllegalStateException: ... method 'func_55555_v' (Ljava/lang/String;) not found ...
[PASS] I methodExists srg hit / literal fallback / miss false（三断言）
[WARN] ...name=func_33333_c desc=(Ltestmod/Caller$TestTarget;) ...（原始 desc miss）
[INFO] ObfuscationReflectionHelper: SRG method 'func_33333_c' -> 'bridgedHost' ...
[PASS] F2 desc bridge (mapDescRuntime) route: bridgedHost() -> BRIDGE:REAL-VALUE
[PASS] J set/getPrivateValue via srg chain: CHANGED
[PASS] K non-srg name pure reflection (no session)
[WARN] ObfuscationReflectionHelper: no SRG chain in translation session (session=absent) for field 'field_77777_no2' ... — pure reflection kept (SRG name will miss on obfuscated host)
[PASS] K no-session: pure reflection + real NSFE (warn line above)
R2A3 RESULT: pass=16 fail=0
```
   测试文件在 /tmp（r2a3test），运行后清理不入库。
4. 未动其他文件；无 git 操作；未跑 build.sh / 真实游戏。

## REQUESTS（非本人领地）
1. 无（可选建议）NexusClassLoader 若未来增加"非 public session() 或重命名"，本类
   currentSession 反射定位将静默退化为 TCCL/无会话路径——如需硬保证可在 nexus.load
   暴露常量方法名或在本类侧加自检探针。
2. （可选）fml.util / neoforged.fml.util 两个 ObfuscationReflectionHelper 生成为纯桩
   （findField 返 null）——mod 若用该包变体仍拿不到链；如需同链可由其名下代理转发本类
   （R2-4 名下/StubGenerator 再生成，未动）。
