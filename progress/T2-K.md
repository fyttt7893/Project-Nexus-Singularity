# T2-K 资产重拉 + 恢复脚本 进度

**任务**：auto_recovery_check.sh + fetch_deps_and_assets.sh + 后台拉取 + 盘点
**开始**：2024 沙箱回收后重建波次 V9.1

## 状态日志（增量更新）

- [x] 环境检查：`.git` 存在（含 objects/refs/shallow），`src/` 完整（com/cpw/io/me/net/nexus/org 全在）。无需恢复克隆。
- [x] NEXUS_GIT_PAT 环境变量未设置（当前不需要——环境完整不触发克隆路径）。
- [ ] 通读现有 fetch 脚本……进行中

## 脚本编写完成（2026-12-31 12:35Z 前后）

- [x] scripts/auto_recovery_check.sh：bash -n 通过；实测 `--no-fetch` 走「环境完整」路径正常（不跑 git）。
  - PAT 来源：$1 优先 > $NEXUS_GIT_PAT；经 GIT_CONFIG_* 环境变量注入（不会像 `git clone -c` 那样把凭据持久化进 .git/config，也不进 origin URL）；
  - 全部 git 输出经 redact() 脱敏（PAT 明文+base64）；恢复后兜底扫描 .git/config 检出即剥离；
  - .git 尚存 → origin fetch + reset --hard（绝不 git clean——保护未跟踪资产 data/component_pool、heavy_pool 与新脚本）；
  - .git 缺失 → 全量克隆（目标非空时先克隆到临时目录再 cp -a 合并，保留残留资产）；
  - 设计决策：「环境完整」时也默认调用 fetch_deps_and_assets.sh（资产缺失与 git 状态独立；--no-fetch 可跳过）。
- [x] scripts/fetch_deps_and_assets.sh：bash -n 通过；--only 非法值校验/ --help 正常。
  - 5 阶段 host/mods/plugins/modpacks/mappings，--only 可逗号多段，--budget 透传 modpacks（默认 1200MB，磁盘余量 3.5G 所限），--force 重拉清单；
  - 幂等：宿主 jar 按 SHA1 跳过；curl -C - 断点续传；单飞守卫 flock data/fetch.lock；
  - 每段输出 stage_report（文件数+字节数）。
- 备注：沙箱无 javap（/home/z/jdks、/usr/lib/jvm 均无；recon_small_plugins.py 硬编码路径亦不存在）
  → recon_small_plugins.py 跳过（其空扫描会自删下载物，宁缺毋假）；recon_plugins.py 不依赖 javap，正常跑。

## 下一步
- [ ] 后台启动资产拉取并监控

## 资产拉取执行结果（收工快照 2026-12-31 12:40Z）

后台拉取已**全部完成**（nohup pid 16633，总耗时 325s，零失败阶段，log 尾行 "ASSETS READY"）：

| 阶段 | 目的地 | 文件数 | 字节 |
|---|---|---|---|
| host | data/version_manifest_v2.json + 别名 data/version_manifest.json + data/version_details/<ver>.json ×5 + versions/<ver>/server-<ver>.jar ×5 + versions/1.20.4/client-1.20.4.jar | 13 | 249MB |
| mods | data/components/（fetch_round_v8.py CACHE 既有目的地） | 75 | 258MB |
| plugins | data/plugin_recon/（60 jar + candidates.json + small_candidates.json） | 62 | 239MB |
| modpacks | modpacks/<slug>/{包文件, mods/, index.json} + modpacks/manifest.json | 64 | 482MB |
| mappings | data/mappings/（ProGuard server/client ×8 版本 + intermediary ×6 + mcp_config ×3） | 22 | 107MB |
| **合计** | | **239** | **1.4GB** |

- 5 宿主 server jar（1.16.5/1.18.2/1.20.4/1.21.1/24w06a）+ 1.20.4 client jar 全部 SHA1 校验通过（终检 ALL-OK）。
- 模组语料：fetch_round_v8.py 64 槽位池全候选拉取 ok=78 / none=0 / fail=0（含 8 个 heavy_pool 提取 + balm×2 依赖），data/components 75 jar 全部 zip 有效性抽检通过。
- 整合包：3 可下载（fabulously-optimized / create-aeronautics / the-pixelmon-modpack）+ 13 点名包 Modrinth 不可得（CurseForge 独占，与上波相同的既定结果）。
- 盘点文件：progress/assets_inventory.json（含 stage_stats / gaps / preserved_assets）。

## 脚本设计决策（收工记录）

1. **auto_recovery_check.sh**：PAT 经 GIT_CONFIG_* 环境变量注入（规避 `git clone -c` 会把配置持久化进 .git/config 的行为）；git 输出全部 redact 脱敏；恢复后兜底扫描 .git/config 检出 PAT 立即剥离；.git 尚存时 fetch+reset --hard 但**绝不 git clean**（保护未跟踪的 component_pool/heavy_pool/新脚本）；「环境完整」时也默认调 fetch 脚本（资产缺失与 git 状态独立，--no-fetch 可跳过）。
2. **fetch_deps_and_assets.sh**：宿主 jar 落地路径以 master_test_runner_v8.sh 实际引用为准（versions/<ver>/server-<ver>.jar + versions/1.20.4/client-1.20.4.jar + data/version_manifest_v2.json）；任务要求的 data/version_manifest.json 以同内容别名落地。模组语料以 fetch_round_v8.py 内嵌 64 槽位池为权威（模块化 import 只取常量/函数，不执行 main()，不触碰 mods/plugins 运行目录与轮次 evidence 文件）；heavy_pool → data/components 的 installer-zip 提取复用其 ensure_heavy。插件语料复用 recon_plugins.py（其 main() 不依赖 javap）；recon_small_plugins.py 依赖 javap 做字节码扫描——已改为**功能性探测**（-version 可运行才算可用，防半装 JDK 假阳性导致空扫描自删下载物），不可用即 SKIP。modpacks 预算默认 1200MB（磁盘余量 3.5G 约束，上波实际仅用 141.6MB）。幂等：SHA1/非空即跳过；curl -C - 断点续传；flock 单飞守卫。
3. 监控注记：本代理工具链的输出显示层会吞掉 `[h`/`[m` 字面量（ANSI 净化），log 文件本身内容正确（已 byte 级验证 `[host]` 等完整在档）。

## 阻塞 / 遗留

- **javap 半装**（并行代理正在恢复 JDK，binary 在但 lib/server/libjvm.so 缺失）：recon_small_plugins.py 小插件子语料为空（small_candidates.json=[]），主插件语料 60 jar 完好。JDK 完整后可 `bash scripts/fetch_deps_and_assets.sh --only plugins` 补齐（幂等）。
- 13/16 点名整合包 CurseForge 独占——Modrinth 侧无解（与上波一致，非本轮回归）。
- 本任务产出的两个新脚本未（也不会）提交 git（禁令：不执行 git）——若未来沙箱再次回收触发重新克隆，这两个脚本会丢失，需重建波次重新下发；auto_recovery_check.sh 对此有显式 FATAL 提示。

## 结论
T2-K 四项任务全部完成：恢复自检脚本 + 资产编排脚本（均 bash -n 通过并实测）、后台拉取已跑完（239 文件 / 1.4GB / 零失败）、盘点与人类可读摘要落盘。
