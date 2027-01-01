# Round 5 Agent 1 — R5-1 bundler 宿主 DedicatedServer 捕获根修

STATUS: DONE
Started: 2027-01-01 (round 5) / Finished: 2027-01-01 13:36

## 任务
- [A] NexusMixinService.lookupResourceAnywhere（classpath jar + META-INF/versions 内层 jar 扫描，缓存）✅
- [A] TitleScreenConfigPlugin.hostResourceVisible 走内层 jar 感知查找 ✅
- [B] NexusHooks.onDedicatedServerCtor 捕获成功日志 `[NEXUS] DedicatedServer captured via <mixin名>` ✅
- [C] JVM 级验证 + 真实服务端冒烟 ✅（并发现+验证第二堵墙：bundler 加载器隔离，见 REQUESTS）

## 根因证据（13:09 acceptance_run.out 实读）
- L76: `Mixin gate: nexus.mixin.server.dedicated.MixinDedicatedServer_V1_21_1 target=apn -> skip`
- L203: `Mixin transform apn: 19288B -> 19288B (changed=false)`
- server-1.21.1.jar 为 bundler 形态：`META-INF/versions/1.21.1/server-1.21.1.jar` 内层 jar 含 apn.class（内层 6150 个 class）
- bundler Main.run 字节码实证：`new URLClassLoader(files, this.getClass().getClassLoader().getParent())` + ServerMain 线程 setContextClassLoader → apn 由 bundler URLClassLoader 装载（parent=Platform），java.class.path（bundler jar 顶层）查 apn.class 不可见 → 门控 skip

## 变更（全部在名下文件内，编译零错误）
1. `src/nexus/mixin/NexusMixinService.java`
   - 新增静态 `lookupResourceAnywhere(name)`：openViaLoaders（APP→宿主/上下文→system 静态化抽取）→ openViaClasspathJars（java.class.path 各 jar 直接条目 + `META-INF/versions/<v>/*.jar` 内层条目；内层 jar 提取临时文件后 JarFile 随机访问，句柄缓存；索引 Map<JarFile,Set<inner>> 一次构建）
   - `getResourceAsStream` 接入：加载器链 → 内层 jar 兜底 → （原有）IRemapper openAliasResource（顺序保留，alias 语义不变）；getClassBytes 经 readClassBytes 自动获得兜底
   - 语义保持：miss 返回 null；只读，绝不重定义宿主类
2. `src/nexus/mixin/TitleScreenConfigPlugin.java`
   - `hostResourceVisible` 改走 `NexusMixinService.lookupResourceAnywhere != null`（try-with-resources 关流；同包无循环加载；miss 仍 false 不毒化 PREPARE）
3. `src/nexus/hooks/NexusHooks.java`（只加日志）
   - onDedicatedServerCtor 首次捕获打 `[NEXUS] DedicatedServer captured via <mixin名> (class=...)`；mixin 名经 dedicatedserver.properties target 反查（apn→1.21.1→MixinDedicatedServer_V1_21_1，key.toUpperCase 保证 24w06a→V24W06A），仅 JDK 零第三方依赖；旧 `[NexusLoader] ServerMixin: ...` 行保留

## 任务 C-1：JVM 级验证（bundler jar 当 classpath，-Dnexus.baseGameVersion=1.21.1）— ALL PASS
（测试源 /home/z/r5a1_test/R5LookupTest.java；输出 /tmp/r5a1_evidence/r5_lookup_test.out）
```
[TEST1] loader-chain apn.class visible=false (expect false)          ← 根因复现
[TEST2] lookupResourceAnywhere apn.class hit=true cafebabe=true      ← 内层 jar 命中
[INFO] Mixin gate: ...MixinDedicatedServer_V1_21_1 target=apn -> APPLY  ← 门控根修生效
[TEST3] shouldApplyMixin(apn, V1_21_1)=true
[TEST4a] shouldApplyMixin(zg, V1_16_5)=false                          ← 反例保持
[TEST4b] lookupResourceAnywhere(ghost) found=false                   ← miss=null 保持
[TEST5] capture log: [NEXUS] DedicatedServer captured via MixinDedicatedServer_V1_21_1 (class=apn)
R5-LOOKUP-TEST: ALL PASS
```

## 任务 C-2：真实服务端冒烟（/tmp/r5a1_smoke，dist jar 外科更新 3 class 复打 → /tmp/r5a1_agent/nexus-loader.jar）
- 环境：server.jar（bundler 原样）+ eula.txt + server.properties + mods/fixture-dropin.jar；`java -Xmx2200M -Dnexus.side=server -javaagent:... -jar server.jar nogui`（150s 超时）
- 运行 A（仅重打 agent，无其他改动）—— 门控根修生效但暴露第二堵墙（/tmp/r5a1_evidence/r5a1_smoke3_run.out）：
```
Mixin gate: nexus.mixin.server.dedicated.MixinDedicatedServer_V1_21_1 target=apn -> APPLY
Mixin transform apn: 19288B -> 20041B (changed=true)                    ← 13:09 为 changed=false
Exception in thread "ServerMain" java.lang.NoClassDefFoundError: nexus/hooks/NexusHooks
    at apn.handler$zzb000$nexus$captureServer(...)  at apn.<init>(...)
```
  根因（bundler Main 字节码实证）：ServerMain 跑在 `new URLClassLoader(files, Main.class.getClassLoader().getParent())` 上，parent=PlatformClassLoader → 注入代码解析不到 AppClassLoader 上的 nexus 类。**不做加载器修复时，本根修会把 bundler 宿主从「无捕获」变成「构造器崩溃」——集成必须配套（见 REQUESTS 1）。**
- 运行 B（+实验 pre-agent 把最小 JDK-only hooks jar 追加到 bootstrap search）—— 端到端捕获成功（/tmp/r5a1_evidence/r5a1_smoke4_run.out）：
```
[13:31:24] Mixin gate: ...MixinDedicatedServer_V1_21_1 target=apn -> APPLY
[13:31:33] Mixin transform apn: 19288B -> 20041B (changed=true)
[13:31:33] [NEXUS] DedicatedServer captured via MixinDedicatedServer_V1_21_1 (class=apn)
[13:31:33] [NexusLoader] ServerMixin: DedicatedServer instance captured (class=apn)
[13:31:33] F7-PRESENCE dedicated server entry class loaded via MixinDedicatedServer_V1_21_1.<init>
[13:31:34] Done (0.990s)! For help, type "help"                        ← 服务端完整启动
```
  实验最小 hooks jar 内容（/tmp/r5a1_boot/hooks-boot.jar）：NexusHooks + SideDetector($Env,$Side) + NexusLogger + ModArtifact($Builder) + nexus/obf/dedicatedserver.properties（全部仅 JDK 依赖）。HostBridge 读取路径 Class.forName(…, systemClassLoader) 父委派先命中 bootstrap 副本 → 与注入侧同一副本，无静态态分裂。
- 证据文件：/tmp/r5a1_evidence/{r5_lookup_test.out, r5a1_smoke2_run.out, r5a1_smoke3_run.out, r5a1_smoke4_run.out, nexus-report.json}

## 坑位记录（复跑 acceptance 注意）
- 任务书给的启动形态 `-jar versions/1.21.1/server-1.21.1.jar` 与 bundler 自身解包目标 `<cwd>/versions/1.21.1/server-1.21.1.jar` 同路径相撞（首次冒烟因此在 tw.<clinit> NPE——launcher jar 被内层 jar 覆写）。必须像 acceptance_v8.sh 一样把 launcher 放 `server.jar`（cwd 直下）。
- /tmp 磁盘 94% 满：冒烟需 ~110MB（解包 versions+libraries+world），注意与并行 agent 抢空间。

## REQUESTS
1. **（本轮集成关键路径，阻塞混沌测试）** bundler 宿主捕获的最后一块：在 NexusAgent.premain（或 NexusKernel.boot 拿到 Instrumentation 处）`inst.appendToBootstrapClassLoaderSearch(new JarFile(<最小hooks jar>))`——最小 jar 按 /tmp/r5a1_boot/hooks-boot.jar 的类单（NexusHooks + SideDetector($Env,$Side) + NexusLogger + ModArtifact($Builder) + nexus/obf/dedicatedserver.properties，全部 JDK-only），**绝不能整包 agent jar 上 bootstrap**（nexus.mixin/translate 类引用第三方 asm/mixin，bootstrap 副本解析会 NCDFE）。实验已端到端验证（上方运行 B）。不做此项，1.21.1 bundler acceptance 会从「still null」变成 ServerMain 崩溃（运行 A）。
2. 主代理集成后复跑 acceptance_v8（预期 grep：`target=apn -> APPLY`、`Mixin transform apn.*changed=true`、`[NEXUS] DedicatedServer captured via MixinDedicatedServer_V1_21_1`）。
3. 建议把本修复的客户端同型收益一并回归：真实 1.18+ client.jar 亦为 bundler 形态，TitleScreen obf 门控此前同样被内层 jar 不可见挡住（obfTitle=none → title 分片不注册）；修复后应注册 nexus-title-obf 分片（不在本轮验收范围，仅提示）。
4. progress 归档：本文件证据段引用的 /tmp 路径若被清理，以本文件内嵌日志行为准。
