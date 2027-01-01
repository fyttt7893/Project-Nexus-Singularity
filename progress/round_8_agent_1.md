# R8-1 Fabric 无 entrypoint 族复活（A 簇 11 槽/轮）— 子代理 SA-8.1

- Task ID: R8-1
- Agent: SA-8.1（独占 src/nexus/scan/ModScanner.java + src/nexus/load/EntrypointInvoker.java，未动其他源文件）
- 开始: 20270101_152828 / 结束: 20270101_154412 UTC
- STATUS: DONE

## 目标（results/round8_dispatch_plan.md R8-1 行 + §1 A 簇）

A 簇 11 槽（starlight / ferritecore×2 / lazydfu / entityculling / dynamic-fps / sodium×2 /
qfapi / fixture-sharedlib×2）签名 `no entrypoint in metadata (recognized, isolated)` →
RECOGNIZED_ISOLATED → verify_round.py L93-98 计入 FAILED 家族（仅 dropInSandboxed 名单例外）。

## 代码修改

### src/nexus/scan/ModScanner.java（entrypoints 解析面完善）

1. `applyFabricEntrypoints` / `applyFabricMixins` 单一实现抽出：main/client/server 三键 +
   mixins 声明（字符串 + {"config":…} 对象双形态）解析收敛，readFabric 主链语义不变；
2. **Bukkit 优先双生态分支补全**：此前只读 "main" 键——现三键 + mixins 全量并入
   （Guard.collect 冲突矩阵/内核路由对双生态 jar 可见完整面）。
3. mixins 对象形 "environment" 键（client/server 侧别门）因 ModArtifact 无侧别账字段暂
   不记录（全量入 mixinConfigs，行为同旧）——见 REQUESTS 2。

### src/nexus/load/EntrypointInvoker.java（mixin-only 装载语义）

1. **probe() 空 entry 分档**：entries 空 + mixinConfigs 非空 → 不再直判
   RECOGNIZED_ISOLATED，走新 `invokeMixinOnlyLoad`（看门狗内执行）；entries 空 + 无
   mixins → 保持 RECOGNIZED_ISOLATED（诊断附 "library/container jar" 分类依据）。
2. **invokeMixinOnlyLoad（验证深度分档，诚实边界）**：
   - 配置资源逐个真实读取 + JSON 解析验证 + MixinSupport.registerThirdPartyConfig 统一
     注册（R4-9 唯一注册面，MIXIN-SKIP 门禁语义一致）+ plugin 类 onLoad 真实预载；
   - 全部通过且 mixin 会话在线（isActive）→ **NEXUS_LOADED**（mixin 配置装载即该模组
     全部装载语义；冲突门禁跳过计 gated 非失败）→ 槽位 FAILED→LOADED；
   - 会话不在线（宿主委托/管线离线）→ RECOGNIZED_ISOLATED（不虚记装载）；
   - 任一配置缺失/不可解析/plugin 预载抛错 → ISOLATED_PROBED（真实证据保留）。
3. entriesFor **去重保序**（LinkedHashSet）：server 键在主列表+侧别账双计会致
   SERVER_DEDICATED 下二次 invoke（krypton 实测形态），与 Fabric Loader 语义对齐。
4. prepareFabricRegistry 提取 + **FabricLoaderImpl.gameDir/configDir 回填**：真实
   fabric loader 启动必置两字段（ferritecore ConfigFileHandler 直接
   Files.exists(getConfigDir())，null 即 NPE），内核注入面此前恒 null。现按
   nexus.home（>cwd 回退）幂等回填 + best-effort 建目录。
5. preloadMixinPlugins：onLoad **沿类层级查找**（ferritecore 实测：Config 子类仅声明
   构造器，onLoad 在抽象基类 FerriteMixinConfig，旧版首层查不到静默漏载）+ 返回
   MixinPluginPreload 结果面（invoke 路径忽略返回值，行为/日志不变）。

## 验证（全部通过）

1. **编译验证**：jdk21 javac 两文件对 build/classes + 全量 lib CP 编译 OK（输出
   /tmp/r81_classes，未触 build/ dist/）。
2. **静态验证（29 jar 逐个断言）**：component_pool 全部 fabric 模组 + components 侧
   A 簇（sodium×2/dynamic-fps/entityculling/ferritecore-6.0.3/qfapi）+ sharedlib
   fixtures——scanDeep 的 entrypoints/client/server/mixinConfigs 逐字段 == python
   ground truth；分类正确：MIXIN_ONLY_LOAD_PATH（服务端视角）11 jar = A 簇 8 个
   fabric 面（starlight/ferritecore×2/lazydfu/sodium×2/dynamic-fps/entityculling）+
   appleskin/hydrogen/yacl；RECOGNIZED_ISOLATED_LIBRARY 4 jar（placeholder-api/qfapi/
   sharedlib×2）；ENTRYPOINT_PATH 14 jar。VERDICT: PASS 29/29。
3. **probe 裸 JVM 烟测 8/8 PASS**：mixin-only jar 全部路由新分支（诊断含 MIXIN-ONLY，
   裸 JVM 无 boot → 诚实 RECOGNIZED_ISOLATED 中间态）；ferritecore 8 个插件
   Config.onLoad 真实预载成功并写出真实配置文件（configDir 回填后）；sodium 插件
   onLoad 真实预载成功；qfapi/sharedlib 保持原库分支；lithium 走旧 invoke 路径不变
   （NEXUS_LOADED）。运行于 -Dnexus.home=/home/z/r81_verify/home，仓库零污染（误落
   repo 根的 sodium-mixins.properties 已清除，config/ 其余为混沌主线产物未动）。

## 预期收益（在线 mixin 轮，vanilla 宿主）

A 簇 8/11 槽（starlight/ferritecore×2/lazydfu/sodium×2/dynamic-fps/entityculling）
FAILED→LOADED；qfapi（quilt 库聚合 jar-in-jar）+ sharedlib×2（类库场景位）按语义保持
RECOGNIZED_ISOLATED（REQUESTS 1 承接记账）。bonus：appleskin/hydrogen/yacl（同分支）。

## REQUESTS（转主代理）

1. **A 簇残余 3 槽记账面**（qfapi + fixture-sharedlib×2）：真语义 = 纯库/容器 jar
   （无 entrypoints 亦无 mixins），现诊断已带 "library/container jar" 分类。建议
   verify_round.py 增 LIBRARY/SANDBOXED 通过态（类比 dropInSandboxed 名单）或主控
   台账单列，预期再 +3 槽/轮（需动 scripts/verify_round.py，非本任务文件面）。
2. **mixins "environment" 侧别门**：fabric.mod.json mixins 对象形可带
   environment:"client"/"server"（真实 Fabric Loader 语义），ModArtifact 无侧别账
   字段（本轮禁改）。建议下轮加 mixinConfigsClient/Server 账 + 探测期侧别过滤。
3. **preLaunch 入口键**（sodium/hydrogen 声明）：非 main/client/server 面，Fabric
   Loader 在 launch 前调用。现不入 entrypoints（避免服务端无谓 NCDFE）——如需支持
   建议单独任务（含宿主生命周期接线）。
4. **quilt mixins 键**：readQuilt 未解析 quilt_loader.mixin（qfapi 语料无此键，无
   即时影响）——建议与 REQUESTS 2 合并处理。
5. **NEXUS_LOADED 语义提示**：mixin-only 装载 = 配置注册 + 解析验证 + plugin 预载
   （诊断格式 "MIXIN-ONLY load OK: N config(s) … registered/gated/plugins-preloaded"）
   ——家族聚类 grep 请以 "MIXIN-ONLY" 为新签名，"no entrypoint in metadata" 仅剩库位。
