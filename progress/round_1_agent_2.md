# SA-1.2 Round 1 — 版本化 TitleScreen mixin 证据加固

## STATUS
DONE — 5 个版本化 mixin 均已加入运行时证据打印，编译通过（javac EXIT=0），未跑游戏、未改 net/minecraft 类、无新增依赖。

## CHANGES（逐文件）
所有改动均位于 `nexus$onInit(CallbackInfo ci)` 内、`NexusHooks.onTitleScreenInit(this)` 之前，新增两行中文注释 + 一行 `System.out.println`（纯 JDK，无第三方引用）：

1. `src/nexus/mixin/client/titlescreen/MixinTitleScreen_V1_16_5.java`（宿主 doy，`b()V`）
   - 新增：`System.out.println("[NEXUS-TITLE-MIXIN] " + this.getClass().getName() + " init TAIL reached (mixin=MixinTitleScreen_V1_16_5)");`
   - 注释说明：V9.7 红线 1（真实截图+特征日志双重验证），确认注入执行在混淆宿主 doy 上。
2. `src/nexus/mixin/client/titlescreen/MixinTitleScreen_V1_18_2.java`（宿主 eeb，`b()V`）
   - 同上，mixin=MixinTitleScreen_V1_18_2。
3. `src/nexus/mixin/client/titlescreen/MixinTitleScreen_V1_20_4.java`（宿主 fdg，`aN_()V`）
   - 同上，mixin=MixinTitleScreen_V1_20_4。
4. `src/nexus/mixin/client/titlescreen/MixinTitleScreen_V1_21_1.java`（宿主 fof，`aT_()V`）
   - 同上，mixin=MixinTitleScreen_V1_21_1。
5. `src/nexus/mixin/client/titlescreen/MixinTitleScreen_V24W06A.java`（宿主 fhk，`aO_()V`）
   - 同上，mixin=MixinTitleScreen_V24W06A。

保持不变：`@Mixin(targets="<obf>", remap=false)`、`@Inject(method="<obf init>()V", at=@At("TAIL"), remap=false)`、`CallbackInfo` 用法、方法名 `nexus$onInit`。
预期日志样例（真实 1.21.1 客户端）：`[NEXUS-TITLE-MIXIN] fof init TAIL reached (mixin=MixinTitleScreen_V1_21_1)`。

## COMPILE
命令：
```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_2_classes src/nexus/mixin/client/titlescreen/*.java
```
结果：EXIT=0，无警告输出。

## SELF-CHECK（编译产物列表，/tmp/sa1_2_classes）
- nexus/mixin/client/titlescreen/MixinTitleScreen_V1_16_5.class
- nexus/mixin/client/titlescreen/MixinTitleScreen_V1_18_2.class
- nexus/mixin/client/titlescreen/MixinTitleScreen_V1_20_4.class
- nexus/mixin/client/titlescreen/MixinTitleScreen_V1_21_1.class
- nexus/mixin/client/titlescreen/MixinTitleScreen_V24W06A.class
- nexus/hooks/NexusHooks.class（-sourcepath 隐式编译的依赖）

字节码核验（javap -v）：
- 5 个 class 的常量池均含 `[NEXUS-TITLE-MIXIN] \u0001 init TAIL reached (mixin=Mixin...` 字符串配方（\u0001 为 makeConcatWithConstants 参数占位符，对应 `this.getClass().getName()`）。
- 5 个 class 均保留 `remap=false` 注解属性；javap -c 显示调用顺序为 `getClass().getName()` → `println` → `NexusHooks.onTitleScreenInit`。
- 未使用 invokedynamic 之外的第三方类；Mixin 注解仅由 sponge-mixin.jar 提供编译期符号（原有依赖，未新增）。

## REQUESTS
无
