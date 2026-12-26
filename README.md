# Project Nexus Singularity (v4)

全生态跨版本 Minecraft Mod/Plugin 加载器（Forge / NeoForge / Fabric / Quilt / Paper-Spigot / drop-in 混沌加载），含 F1-F8 八大功能与 16×64 全生态混沌测试证据。

- **终报**：`REPORT_v4.md` · **严苛 Review**：`REVIEW_REPORT_v4.md` · **逆向设计参考**：`nexus-design-reference-v4.md`
- **构建**：`JDK=<jdk21> bash scripts/build.sh`（177 编译单元，0 错误；产物 `dist/nexus-loader.jar`）
- **自测**：`java -jar dist/nexus-loader.jar --selftest`（v3 基线 + V4-01..09 全部 PASS）
- **测试**：`bash scripts/master_test_runner_v4.sh`（16 轮 × 64 配额组件 + 7 场景 fixture，真实 JVM + 真实网络）
- **证据**：`results_v4_16rounds/round_1..16/`（日志/报告/清单/RCON/网络三通道/双端 harness）

## 功能面（F1-F8）

| # | 功能 |
|---|---|
| F1 | 跨版本自动补全（donor 内容库 + 资源移植 + 注册表注入管线） |
| F2 | 冲突询问与配置持久化（config/nexus-conflicts.json，重启自动应用） |
| F3 | 内置 UI 菜单（/nexus 命令面 + 控制台交互） |
| F4 | Mixin 冲突不崩溃（事前矩阵 + safeTransform + 手动接管） |
| F5 | 多依赖共存（同 FQCN 双版本隔离舱） |
| F6 | drop-in 沙箱化（vanilla 类槽位重定向，宿主零污染） |
| F7 | 双端通用加载（SideDetector + ClientHarness + 入口侧别选择） |
| F8 | 客户端-服务端网络栈（通道注册/握手/注册表同步/跨版本网关/Headless 探测） |

诚实边界见 `REPORT_v4.md` §6（每条对应真实堆栈，不掩盖）。
