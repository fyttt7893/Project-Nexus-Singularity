# Round 2 Agent 5 — ContentInjector 桩签名修正 (Task R2-5)

STATUS: DONE

## 结论
桩为 src/net/minecraftforge/ 源码桩（StubGenerator 离线生成，无运行期生成/winner 选择机制，
ContentInjector 亦无 stubSignatureSpec 消费点）→ 按任务形态 (a) 修源码桩。

## 变更（名下文件）
- src/net/minecraftforge/network/NetworkRegistry.java：newEventChannel 新增 **Object 容忍重载**
  `(Object, Supplier<String>, Predicate<String>, Predicate<String>) -> EventNetworkChannel`，
  desc 逐字等于 NsmeBridgeForgeNetwork.stubSignatureSpec()[2]（objectParamsDesc）；实现委托
  NsmeBridgeForgeNetwork.newEventChannelBridge，桥返回非 EventNetworkChannel 实例时同域直建兜底
  （绝不抛错/绝不返回 null）。原 V9.5 mojmap 签名方法原样保留（兼容 mojmap 宿主）。
- src/net/minecraftforge/network/event/EventNetworkChannel.java：无需微调（隐式 public 无参
  构造器满足桥反射构造）。
- 引用方向：net/minecraftforge（可动域）→ nexus.translate.nsme（内核域）合法；反向（nexus/** →
  net/minecraftforge/network）grep 零命中；split-kernel-api.py 审计面不受影响（内核域引用下沉类
  才 exit 4，本向不触发；NsmeBridgeForgeNetwork 不在 movable 集，闭包不下沉）。bay 链解析经
  NexusClassLoader 父链（内核）优先路径，可动域类链接内核类可达。

## 编译
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src
-d /tmp/r2a5 NetworkRegistry.java EventNetworkChannel.java → COMPILE_OK

## /tmp 自测（/tmp/r2a5/selftest.out，JAVA_EXIT=0）
```
[R2A5] declared: ...NetworkRegistry.newEventChannel(Lnet/minecraft/resources/ResourceLocation;...)Lnet/minecraftforge/network/event/EventNetworkChannel;
[R2A5] declared: ...NetworkRegistry.newEventChannel(Ljava/lang/Object;Ljava/util/function/Supplier;Ljava/util/function/Predicate;Ljava/util/function/Predicate;)Lnet/minecraftforge/network/event/EventNetworkChannel;
[R2A5] PASS - spec[2] objectParamsDesc present on stub
[R2A5] PASS - spec[3] mojmapParamsDesc present on stub
[INFO] [NexusLoader] NsmeBridgeForgeNetwork.newEventChannelBridge: name=minecraft:jei proto=15.75.0.244
[R2A5] PASS - Object-arg call non-crash + non-null      ← 反射调 Object 版 #1（模拟 obf ahg 实例）
[INFO] [NexusLoader] NsmeBridgeForgeNetwork.newEventChannelBridge: name=null proto=15.75.0.244
[R2A5] PASS - null-arg call non-crash + non-null        ← 反射调 Object 版 #2（null 形参）
[R2A5] PASS - mojmap-arg call non-crash + non-null      ← mojmap 版兼容保留
[R2A5] NsmeBridgeForgeNetwork self-test: PASS            ← 桥自检无回归（污染检测命中重载族）
[R2A5] ALL PASS
```

## REQUESTS
1. → SA-1.1（NamespaceRemapper 领地）：remapper 侧消费 stubSignatureSpec()——mod 调用点 owner
   为桩域（net/minecraftforge）时，desc 内已译 obf 的 ResourceLocation 形参应归一为
   java/lang/Object（落 Object 容忍重载）或保留 mojmap（落原重载）；descTypeRefs/ctorRefs 路径
   补齐（R1-5 已定位）。桩侧六键容面已就绪（两种 desc 并存）。
2. → T3-Q / 主代理：重打包 dist 后真机验证 jei `NetworkRegistry.newEventChannel` NSME 消除
   （本任务禁 build.sh，仅 /tmp 验证）。
3. → SA-1.1（StubGenerator 名下）：若离线生成器重生成 NetworkRegistry.java，模板须保留本 Object
   容忍重载（当前生成头无该逻辑，重生成会回退本修复）。
