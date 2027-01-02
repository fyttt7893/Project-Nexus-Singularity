# SA-2.10 TranslationEngine obf-owner+mojmap 名加载期放行 —— Round 2 进度

- 代理：SA-2.10（Round 2，SA-1.5 REQUESTS #1 兑现）
- 拥有文件（仅此一份改动，未触碰其他文件，未做 git 操作，未启动游戏，未手写 ASM 修改 net/minecraft 类）：
  - `src/nexus/translate/TranslationEngine.java`（975 → 1117 行，+145/-2）
- JDK：`/home/z/my-project/tools/jdk21`

## STATUS

DONE（任务给定 javac 命令 **EXIT=0**；纯 JVM 冒烟 **25/25 PASS**：remapper 单元面 22/22 + `rewrite()`
真实入口端到端 3/3；核心用例 `owner="fof", name="init", desc="()V" → "aT_"` 双数据源路由均实证）。

## CHANGES（全部在 `TranslationEngine.NamespaceRemapper`）

背景（SA-1.5 REQUESTS #1）：NSME 残余模式——mod 字节引用宿主 **obf owner**（如 1.21.1
TitleScreen=`fof`，多为 TSRG/tiny 预重映射残留）却保留 **mojmap 成员名**（如 `init`）。
原 `mapMethodName` 对非 `net/minecraft/` owner 且非 SRG/intermediary 名**早退直通** →
加载期不改名 → 运行期 `NoSuchMethodError: fof.init()V`（宿主真实成员是 `aT_`）。

1. **早退门放行**（`mapMethodName`）：guard 追加 `&& !isObfOwner(owner)`——owner 命中宿主
   ProGuard 反向表（`hostMappings.obfToClass`）或 NexusIRemapper 反向表（`active().unmap(owner)`
   变形）时进入缓存 + `resolveMethodName` 链；其余非 MC owner（java/*、mod 自有类）保持
   既有零开销直通（最多两次 HashMap 探测）。
2. **新链 `resolveObfOwnerMojmapName(owner, name, desc, field)`**（包内可见，供冒烟直测），
   挂在链尾（方法链序：ProGuard→walkHierarchy→SRG→Fabric→**obf-owner-mojmap-name**→recordUnmapped；
   字段链序：ProGuard→SRG→Fabric→**obf-owner-mojmap-name**），任一命中即返回：
   - **数据源 1（宿主 ProGuard 反向表，权威宿主版本数据）**：`obfToClass(owner)`（obf internal →
     mojmap FQCN）→ `memberToObf(memberKey(mojmapOwner, name, args))`；方法额外经既有
     `walkHierarchy(mojmapOwner, …)` 沿宿主真实类层级回退（覆盖父类/父接口声明成员）。
   - **数据源 2（NexusIRemapper，任务指定路径）**：`unmap(owner)` 得 mojmap owner →
     `mapMethodName/mapFieldName(mojmapOwner, name, desc)` 得宿主 obf 成员名；desc 含 obf 类型时
     先 `unmapDesc` 归一为 mojmap 形态双试一次（tiny 表成员 desc 为 mojmap 形态）。未挂载
     （`active()==null`）即跳过。
   - **红线**：全程 try-catch Throwable 绝不抛异常；`<init>`/`<clinit>` 不参与（既有语义）；
     未知 owner/成员名一律直通（`to.equals(name)` 视为未命中），保留真实 NSME 可诊断性；
     desc 不匹配宁可不映射（`fof.init(I)V → init`，与 IRemapper desc 消歧语义一致）。
   - 已是 obf 成员名的引用（如 `fof.aT_()V`）不会被误改（mojmap 表无该键 → 直通）。
3. **`[TRANSLATE]` 日志**（`logTranslate`，每符号一行、静态去重集有界 4096 防刷屏）：
   - 命中：`[TRANSLATE] METHOD fof.init()V -> aT_ (obf-owner + mojmap-name passthrough, via=proguard|proguard-hierarchy|iremapper)`
     / `[TRANSLATE] FIELD fof.panoramaFade:F -> x (…)`；
   - 未解（obf owner 确认但各链均 miss，供 NSME 报告工具定位残余）：`[TRANSLATE] METHOD fof.foo()V -> MISS (…, via=miss)`；
   - `<init>`/`<clinit>` 的有意跳过不记 MISS；日志自身 try-catch，失败不影响放行。
4. `NamespaceRemapper` 类 javadoc 补 SA-2.10 说明。**未改动**：`remapNamespace` 字节门
   （`referencesMinecraft`，热修 #28 ClassCircularityError 约束）、`map()` 类名链、desc 链
   （ASM `mapDesc`→`map()` 既有行为，obf 类型本就直通）、TranslationEngine 其余 900+ 行。

## COMPILE

- **任务给定命令**（原样）：
  `cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa2_10_classes src/nexus/translate/TranslationEngine.java`
  → **EXIT=0**（仅 deprecation note，与本改动无关）。
- 附加闭包编译（`src/nexus/translate/*.java` + `src/nexus/translate/nsme/*.java`，含并发代理正在
  编辑的 ForgeSrgRemapper）→ **EXIT=0**，无连带破坏。

## SMOKE（纯 JVM，JDK21，不启动游戏、不加载宿主 MC 类；驱动类在 /home/z/sa2_10_run，不入仓）

**Sa210Smoke（remapper 单元面，22/22 PASS）**——引擎 A=真实 1.21.1 宿主 ProGuard 映射 +
NexusIRemapper（内置 tiny 表 119771 条，反射置 active）；引擎 B=空 ProGuard 视图（逼出
IRemapper 路由）；引擎 C=双数据源缺席（直通不抛）。关键输出：

```
IRemapper loaded: entries=119771 unmap(fof)=net/minecraft/client/gui/screens/TitleScreen
--- [A] host ProGuard 1.21.1 mappings route ---
[INFO] [TRANSLATE] METHOD fof.init()V -> aT_ (obf-owner + mojmap-name passthrough, via=proguard)
[PASS] A1 fof.init()V -> aT_
[PASS] A2 mojmap TitleScreen.init()V -> aT_        （既有 mojmap-owner 路径回归不变）
[PASS] A4 FIELD fof.panoramaFade:F -> x
[PASS] A5 desc mojmap->obf -> (Lfof;)V             （desc 链：mojmap 类型→obf）
[PASS] A6 desc obf passthrough -> (Lfof;)V         （desc 链：obf 类型直通）
[PASS] A8 unknown owner -> init                   （未知直通）
[PASS] A9 already-obf name -> aT_                 （已 obf 名不被误改）
[PASS] A10 desc mismatch -> init                  （宁可不映射）
[PASS] A11 <init> untouched -> <init>
[PASS] A12 unknown member MISS -> noSuchMethodMoj
--- [B] IRemapper-only route (empty ProGuard view) ---
[PASS] B1 fof.init()V -> aT_
[PASS] B2 FIELD fof.panoramaFade:F -> x
[INFO] [TRANSLATE] METHOD apn.initServer()Z -> e (obf-owner + mojmap-name passthrough, via=iremapper)
[PASS] B5 apn.initServer()Z -> e
--- [C] no data source: passthrough (no throw) ---
[PASS] C1 fof.init()V passthrough -> init
[PASS] C3 helper null-safe / C4 helper ctor-skip -> null
=== SA-2.10 smoke PASS: 22/22 ===
```

**Sa210AsmSmoke（`rewrite()` 真实入口端到端，3/3 PASS）**——合成 mod 类
（GETSTATIC Blocks.AIR 过字节门 + GETFIELD fof.panoramaFade:F + INVOKEVIRTUAL fof.init()V）
经 `rewrite → rewriteCalls → remapNamespace(ClassRemapper)` 全链：

```
[INFO] [TRANSLATE] FIELD fof.panoramaFade:F -> x (obf-owner + mojmap-name passthrough, via=proguard)
[INFO] [TRANSLATE] METHOD fof.init()V -> aT_ (obf-owner + mojmap-name passthrough, via=proguard)
[INFO] NamespaceRemapper: testmod.Sa210Callee remapped to host namespace
[PASS] D1 GETFIELD fof.panoramaFade:F -> fof.x:F seen=fof.x:F
[PASS] D2 INVOKEVIRTUAL fof.init()V -> fof.aT_()V seen=fof.aT_()V
[PASS] D3 mojmap GETSTATIC Blocks.AIR remapped to host obf (pre-existing chain intact) seen=dga.a:Ldtc;
=== SA-2.10 ASM smoke PASS: 3/3 ===
```

## REQUESTS

1. **（本文件属主，下轮裁定）`remapNamespace` 字节门未扩展**：`referencesMinecraft(bytes)` 仅识别
   `net/minecraft` / `class_` 字节（热修 #28 ClassCircularityError 约束——无此类引用的类直通
   不触发帧重算）。因此**只含 obf 短名引用、零 net/minecraft 字节**的类不会进入重映射器，
   本轮放行对其实际不生效（该形态理论上少见：预重映射残留类通常仍含 forge/mojang 引用，
   `net/minecraft` 子串亦匹配 `net/minecraftforge`）。若 NSME 报告出现此类类名，建议定向扩展
   字节门（如 IRemapper 挂载时快扫宿主 obf owner 字节），需重新评估 #28 回归面，故本轮未动。
2. **（SA-2.3，nsme_report.py，可选）**：`[TRANSLATE]` 行可直接解析——格式契约：
   `[TRANSLATE] (METHOD|FIELD) <owner>.<name><desc|:desc> -> (<obfMember>|MISS) (obf-owner + mojmap-name passthrough, via=proguard|proguard-hierarchy|iremapper|miss)`；
   建议纳入 NSME 报告的「加载期已放行/残余 MISS」两栏统计（MISS 行 = 确认 obf owner 但各链
   未解的真实残余面）。注意：已 obf 名引用（如 `fof.aT_()V`）也会记一行 MISS，属预期诊断
   非回归。
3. **（观察，未改）字段链无宿主层级回退**：obf-owner 字段的 ProGuard 路由不做父类层级上溯
   （既有 `walkHierarchy` 为方法专用）；父类声明字段的 obf-owner+mojmap-名形态依赖
   IRemapper 路由覆盖。ProGuard 按声明类记录，若真实宿主出现该形态 MISS，再评估为字段
   增加层级走查。
4. **（提请知悉）行为边界**：本链只在**既有各链全部 miss 后**兜底（链尾），对 mojmap owner、
   SRG、intermediary 形态的既有解析结果零影响（A2/D3 回归实证）；`isObfOwner` 对每个
   非 MC owner 的方法指令新增至多两次 HashMap 探测，仅对进入重映射器的类生效。
