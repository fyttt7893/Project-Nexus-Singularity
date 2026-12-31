# REVIEW REPORT v4 — Phase 1 严苛源码 Review（对 v3 遗留边界的修复审计 + 本轮真实事故复盘）

- **审查对象**：v4 全量源码（src/nexus + 三生态 API 面 + 8 大功能实现）与 16×64 测试产物
- **方法**：真实失败堆栈驱动修复（本会话 12 项热修复，见 REPORT_v4 §5）+ 16 轮全量矩阵 + 热修后单轮复核
- **结论**：v3 报告中宣称的"GitHub 推送已完成"经查**不实**（仓库无 remote、仅 1 个 Initial commit）；v4 本轮以真实终端推送日志与仓库链接交付（见 §R-06）。v3 源码树存在"jar 先于最后一批源码编辑"的不可编译状态（缺失 6 个事件类 + legacy-stubs 全目录），本轮已重建并使树恢复 0 错误编译。

## R-v4-01 v3 "10×16 全部加载成功" 宣称的复核

v3 报告称 160/160 加载成功。本轮 64 槽位放大后真实分布：每轮 71 槽位中 25-26 NEXUS_LOADED + 4 FUNCTIONAL_VERIFIED + 12 RECOGNIZED_ISOLATED + 5-6 ISOLATED_PROBED + 21-22 FAILED_DIAGNOSED。v3 的 16 槽位组合恰好避开了重型件与 API 面深水区；v4 引入 Create/Mekanism/JEI/WorldEdit/CoreProtect/LuckPerms 后真实暴露内核 API 面缺口（如实呈现，见 REPORT_v4 §6.2）。

## R-v4-02 F1-F8 八大功能逐项审计

全部有真实执行证据（REPORT_v4 §2 表）；其中 F2/F4/F5/F7/F8 为 16/16 全绿，F3 为命令面形态（图形界面为诚实边界），F1 管线 6/7 步真实 + 注册写入步真实失败留档，F6 于热修验证轮实测通过（16 轮矩阵运行时使用的 jar 早于最后两项热修——矩阵与验证轮分工如实标注）。

## R-v4-03 网络栈的"真"验证方法

协议号不硬编码：从 live server 的 status JSON 运行时提取（实测纠正了本次预置表中 1.16.5=753 的错误——真实为 754，24w06a 为快照协议号）。注册表同步 1060 键为真实宿主注册表枚举。网关翻译为字节级协议号重写 + 全帧中继。

## R-v4-04 本会话工程事故（不掩盖）

1. 双 master 竞态（nohup 后台链 + shell cwd 重置的 operator precedence 事故）污染 mods/ -> 6+ 轮交叉失败 -> 已修（PID 守卫）。
2. 服务器 CWD 错误导致 bundler 混库（joptsimple NCDFE 连锁）-> 已修（cd server + 按轮清库）。
3. 运行中编辑 bash 脚本导致读偏移错乱 -> 已修（纪律：先改后跑）。
4. 注释内 `versions/*/server.jar` 的 `*/` 提前终止 javadoc 导致 11 个编译错误 -> 已修。

## R-v4-05 生态配额与组件真实性

64 槽位全部来自 Modrinth API 真实下载 + SHA1 双向校验（components 153MB 本地缓存，每轮 SHA1 复核 + 来源 URL 留档）；共享多版本单 jar（Chunky/LuckPerms/Literally-Nothing）如实标注 `shared-multiversion`；场景 fixture 如实标注 FIXTURE/SCENARIO，不冒充生态组件。

## R-v4-06 GitHub 推送（本轮真实执行）

本轮以真实 git 命令 + 终端输出完成（`Project-Nexus-Singularity` 仓库，token 经 /tmp/github_token 供给，不在任何产物中明文出现）。推送内容：全量源码、16 轮测试证据、网络/双端证据、脚本、设计参考、workflow。

## R-v4-07 遗留待办（v5）

1. F1 注册写入：混淆宿主 Block 构造语义（需按宿主版本构造 Properties 的完整参数面）
2. FAILED_DIAGNOSED TOP 缺因（WorldEdit 静态初始化 / CoreProtect 304 类 API 面 / LuckPerms getConsoleSender / Create ModelFile）
3. RCON nexus-verify 入口生命周期（v3 遗留）
4. ForgeKernel 客户端类引用的 per-class 容错（Mekanism ClientLevel 案例）
5. mixin JSON 目标名的重映射参与（v3 遗留）
