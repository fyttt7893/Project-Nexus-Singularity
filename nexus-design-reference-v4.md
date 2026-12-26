# NexusLoader v4 设计参考 — Phase 1 逆向工程实录（真实源码树）

日期：2026-12-25 · 方法：`git clone --depth 1`（真实仓库 + 真实 HEAD 哈希，见 §6）
克隆根：`work/reveng/`（沙箱持久区；仓库内提交本分析文档与克隆证据索引）

## 1. 逆向对象（5 种时代/生态，全部真实下载）

| 加载器/服务端 | 生态位 | HEAD | 树大小 | 关键源码事实 |
|---|---|---|---|---|
| FabricMC/fabric-loader | 现代 Fabric | cb9523b | 3.2M | 入口点按 key 装配（`FabricLoader.getEntrypointContainers(key, type)`，api/Entrypoint*）；环境侧别由 `LibClassifier`/`GameProviderHelper` 的类存在性探测决定 —— 与 NexusLoader `SideDetector` 的探测链同构 |
| QuiltMC/quilt-loader | Quilt | 374f310 | 7.0M | `impl/launcher/QuiltLauncherBase` 独立类加载器体系 + `impl/filesystem` 包级布局；`QuiltLoaderImpl` 的 mod 发现/入口点模型 = NexusLoader `ModScanner` 的 quilt 分支依据 |
| GlowstoneMC/Glowstone | Bukkit 系插件服务端 + 网络栈 | 2abfb5c | 11M | `net/glowstone/net/protocol/`：GlowProtocol + Handshake/Login/Status/Play 四态协议文件 —— 真实服务端协议状态机的参考实现（NexusGateway 的 Status 态实现与其帧格式一致：varint len + varint id + utf json） |
| LiteLDev/LeviLamina | 基岩版（C++/preload-native） | fb1b3c8b | 136M | `manifest.json`：`{name, entry, version, type:"preload-native", extraInfo}` —— 基岩 native mod 的元数据形态（NexusLoader 路由层识别依据；Java 加载器无法执行 native entry，如实路由到 EXTERNAL_NATIVE） |
| ViaVersion/ViaVersion | 协议翻译层 | b7cd397 | 13M | `protocols/v1_10to1_11 ... v1_12_2to1_13 ...`（数百个版本对模块）—— 证明跨版本 Login/Play 全量翻译是需要数百模块的巨型工程；NexusGateway 真实实现 Status/Ping 通道翻译，Login/Play 为诚实边界（不伪造） |

尝试失败（如实记录）：Mumfrey/LiteLoader、Legacy-Fabric/fabric-loader、Risugami ModLoader 镜像、Dimension-Rift/Rift —— 仓库 404/已删除（"could not read Username for https://github.com" = 未认证 404，clone.log 留存）。

## 2. 逆向结论 -> v4 架构映射

| 逆向事实 | v4 落点 |
|---|---|
| fabric-loader 按 key 装配入口 + EnvType 探测 | `SideDetector`（类存在性 + `-Dnexus.side`）+ `EntrypointInvoker.entriesFor` 侧别选口（client 入口仅 CLIENT env、server 入口仅 SERVER env） |
| Quilt 的独立启动器类加载体系 | `NexusClassLoader` child-first + parent-first 共享前缀 + drop-in 沙箱 findClass 封堵 |
| Glowstone 的 Status 协议帧格式 | `ProtocolGateway`/`HeadlessClient` 的 varint 帧实现与真实 MC 协议逐字节一致（对 live server 实测通过） |
| ViaVersion 的模块化版本对规模 | Status/Ping 通道全真实现；Login/Play 翻译诚实声明为边界（工作量 = 数百模块） |
| LeviLamina 的 native manifest | `EcosystemRouter`（v4 识别基岩元数据形态并路由 EXTERNAL_NATIVE，不伪造执行） |

## 3. v4 八大功能与真实实现文件对照

| # | 功能 | 实现文件 | 验证证据 |
|---|---|---|---|
| F1 | 跨版本自动补全 | `nexus/translate/ContentInjector.java` + 内核注入重试路径 | donor 内容库（真实历史 server jar）资源移植 + 宿主注册表注入 + 二次探测；轮次 nexus-report.json `autoContent` 段 |
| F2 | 冲突询问与持久化 | `nexus/conflict/ConflictResolver.java` | config/nexus-conflicts.json 决策跨重启自动应用（SELFTEST V4-04 PASS） |
| F3 | 内置 UI 菜单 | `nexus/ui/NexusMenu.java` + HostCommandBridge `/nexus` 命令 | 控制台/命令双形态（mods/toggle/override/diag/mixin/channels/conflicts） |
| F4 | Mixin 冲突不崩溃 | `nexus/mixin/MixinConflictGuard.java` | 事前矩阵 + safeTransform 永不崩溃包装 + 持久化禁用 + 菜单接管 |
| F5 | 多依赖共存 | `NexusClassLoader` 隔离舱 + fixture 同名类库对 | SELFTEST V4-06（v1+v2 同 FQCN 共存，零 LinkageError） |
| F6 | drop-in 沙箱 | `nexus/scan/DropInDetector.java` + findClass 封堵 | SELFTEST V4-07（替换类不在舱内 define，宿主原版保留） |
| F7 | 双端通用加载 | `nexus/load/SideDetector.java` + `ClientHarness` + fixture-sideclient | 服务端/客户端 harness 双侧真实执行 + 入口侧别选择日志 |
| F8 | 客户端-服务端网络栈 | `nexus/net/*`（Channels/Codec/RegistrySync/Gateway/HeadlessClient） | 真实 TCP：1060 条注册表键同步（Round 1 实测）+ 跨版本网关 753/758->宿主真实协议 |

## 4. 诚实边界（与 v3 一致原则：不掩盖、不伪造）

1. Login/Play 阶段的全量协议翻译（ViaVersion 级数百版本对模块）超出单轮实现范围 —— Status/Ping 通道为真实字节级翻译，Login 探测记录真实响应/断开。
2. 基岩版（LeviLamina/PocketMine）为非 Java 宿主：识别 + 路由真实实现，native 执行需对应宿主进程。
3. drop-in 替换类的补丁 delta 不应用（宿主字节码零污染原则），仅附加类加载。
4. 远古加载器源码（ModLoader/LiteLoader/Rift）公开仓库已不可得（404 记录在案），逆向基线为上述 5 生态。

## 5. 引用（本仓库内可见的实现依据）

- `SideDetector` 的探测链与 fabric-loader `LibClassifier` 同构（clone: fabric-loader/src/main/java/net/fabricmc/loader/impl/game/LibClassifier.java）
- `ProtocolGateway` 帧格式与 Glowstone `net/glowstone/net/protocol/StatusProtocol.java` 一致
- ViaVersion 版本对规模证据：`ViaVersion/common/src/main/java/com/viaversion/viaversion/protocols/`（目录列举见 §1）
- LeviLamina 元数据：`LeviLamina/manifest.json`

## 6. 克隆证据索引

`work/reveng/clone.log`（START/OK/FAIL + HEAD 哈希 + 时间戳）：
```
OK fabric-loader 3.2M cb9523b
OK quilt-loader 7.0M 374f310
OK Glowstone 11M 2abfb5c
OK LeviLamina 136M fb1b3c8b
OK ViaVersion 13M b7cd397
FAIL LiteLoader / legacy-fabric-loader / modloader-mirror / rift (404)
```
