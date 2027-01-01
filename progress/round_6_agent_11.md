# R6-11 (dispatch R6-12) FMLPostInitializationEvent 桩 — SA-6.11

- STATUS: DONE
- 目标: SRParasites ×4（SERVER_ONLY 旁系）→ DUAL_OK；新桩 net/minecraftforge/fml/common/event/
- 依据: dispatch_plan L77-78（+4），L98；R4-2 REQUESTS #3；progress/round_5_agent_7.md（SLOT-0093~0097 家族同根因）

## 引用面清单（SRParasites-1.12.2v1.9.21.jar 常量池勘验，strings+javap）

| 事件（net/minecraftforge/fml/common/event/） | 引用数 | 状态 |
|---|---|---|
| FMLPreInitializationEvent | 19 | 已有桩（缺 getModLog，见附注） |
| FMLServerStartingEvent | 5 | 已有桩 |
| FMLPostInitializationEvent | 4 | **本次新建** ✓ |
| FMLInitializationEvent | 4 | **本次新建** ✓（getMethods 参数类型逐个解析，必须同批） |

引用点：SRPMain.PreInit/Init/Postinit/Serverinit 方法表 + CommonProxy.preInit/init/postInit/serverInit 签名
（均仅参数类型引用，无方法调用面——真实 Forge 1.12.2 两个事件即标记类）。

## 交付

1. 新建 `src/net/minecraftforge/fml/common/event/FMLPostInitializationEvent.java`（平级 class，家族形态一致；
   行为级：显式无参 `<init>()V` 内 BehaviorProbe.record，签名与隐式构造器逐字等值，反射构造零影响）。
2. 新建 `src/net/minecraftforge/fml/common/event/FMLInitializationEvent.java`（同上）。

## 验证（静态，全部通过）

- 编译：`tools/jdk21/bin/javac -d /tmp/r611_out -cp "lib/*" -sourcepath src`（单文件 + 事件目录全家族）EXIT=0。
- 常量池落位：编译产物 Class 项 `net/minecraftforge/fml/common/event/FMLPostInitializationEvent` /
  `FMLInitializationEvent` 与 jar 引用字符串逐字比对 BYTE_IDENTICAL_OK。
- 无重复定义：src/ 唯一；lib/*.jar、dist/*.jar 均不含（扫描确认零冲突）。
- MethodTableScan 模拟（复刻 SRPMain 四事件方法表 + EntrypointInvoker getMethods 反射扫描）：全参类型 RESOLVED，
  无 NCNFE；实例化留痕 `BehaviorProbe: ...FMLPostInitializationEvent :: <init>()V` 落地，SCAN_OK。
- 副产品：当前 harness 路径（onInitialize 探测）不会调用 PreInit——getModLog 缺口不在本修路径内。

## REQUESTS

1. 主代理：dist 重建（build.sh 名单之外由主控执行）使两桩进 nexus-loader-fat/universal.jar 内核链，
   随后 SRParasites ×4 dual_end 复跑取证（SERVER_ONLY→DUAL_OK 验收）。
2. （下轮候选）heavy_pool 家族 Morph-1.12.2 / PortalGun-1.12.2 / PortalGun-1.10.2（R5-7 SLOT-0093~0096）
   另引 `FMLServerStoppingEvent`、`FMLInterModComms$IMCEvent`、`FMLInterModComms`（仍缺）——同一
   event/ 包补桩可一次性消族，本轮未越 SRParasites 面。
3. R6-15 断言固化时：本批桩签名 = class + 显式 public 无参构造器（ctor 内 BehaviorProbe.record），
   无其他成员（与真实 Forge 标记事件面一致）。
