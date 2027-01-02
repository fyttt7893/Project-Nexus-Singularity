# R1-14 modpack_test_runner.sh 极限整合包测试基础设施

- Agent: SA-1.14 (Task R1-14)
- STATUS: DONE
- 名下文件: scripts/modpack_test_runner.sh（重写为 v9，保留旧接口）

## 环境检查结果
- 7z / 7za / 7zr / p7zip: 均不存在（command -v 全部失败）
- python3 py7zr: 初始不存在 → 本轮已 `pip install py7zr 1.1.5`（见 REQUESTS）
- 上传分卷: upload/mods.7z.001~.007 共 352,785,865 字节（337MB）；7z 签名校验通过
- 分卷内容: 2 个嵌套整合包 zip —— Beta 1.7.4 PRE3.1.zip（46 个内层 mods jar）+
  BetaHorizonsPack-alpha-0.0.11.zip（24 个内层 mods jar）
- 上传单模组: SRParasites×1 / Morph×2 / PortalGun×2 / slimefun×2(其一为 sha256 重复) / MITE / BTW

## 交付能力（scripts/modpack_test_runner.sh v9）
1. 解包器自动探测: 7z > 7za > 7zr > p7zip > py7zr > none（none 时打印三方案降级说明并继续单模组清单）
2. --dry-run: 仅清单准备+槽位规划+占位排队（echo 占位命令），全程 0 个 JVM 启动
3. 分卷流程: 分卷连续性校验 → cat 合并 → py7zr/7z 解包 → /tmp/nexus_modpack/<stamp>/extracted/（绝不入仓库）
   → 嵌套整合包自动展开（内层 mods/*.jar 入清单）→ mods 清单 manifest.csv（文件名/大小/SHA-256 前8位/source）
4. --mods-dir <path>: 已解包 mods 目录模式（跳过 7z），排除 nexus-loader/fixture/崩溃报告等非模组工件
5. 槽位规划: -j <N>（默认4）wave/seat 排布，slots.csv + 计划表打印；sha8 去重（DUP 标记）
6. FAILED 归纳: 槽位输出 grep VerifyError|APPLICATION_ERROR|Exception → uniq -c top-N（--top，默认10）+ 退出码统计
7. 幂等/清理: 每次新时间戳目录（同秒冲突追加 PID）+ flock 单实例锁 + --clean/--keep N
8. 旧接口兼容: 位置参数 hostVersion 保留；v8 fetch+boot 真实流程完整保留于 --legacy-fetch（含 JDK 路径自动探测）
9. 真实模式入口: --verify-cmd '<cmd> <args...>' <jar>（本轮未提供 → 占位排队并警告，不启动 JVM）

## 干跑验证（已全部通过）
- bash -n: SYNTAX OK
- 降级路径（MODPACK_RUNNER_NO_PY7ZR=1, EXTRACT_MODE=none）: 打印降级说明；8 单模组槽位计划表正常
- --mods-dir 模式: 递归清点 + 非模组工件排除（nexus-loader.jar 被正确剔除）
- 位置参数 host: `... 1.12.2 --dry-run` → host=1.12.2 生效
- --clean --keep 2: 清理 8 个历史目录（含 DUMMY 测试目录），保留最近 2 个
- 最终全量 dry-run（-j 4，输出 /tmp/nexus_modpack/20270101_104859/，run.out 203 行）:

```
=== NEXUS MODPACK TEST RUNNER v9 (host=1.20.1 mode=dry-run slots-j=4) ===
[INFO] 解包器探测: EXTRACT_MODE=py7zr
[INFO] 发现分卷: mods.7z.001 .. mods.7z.007（共 7 卷, 337MB）
[INFO] cat 合并 7 个分卷 → /tmp/nexus_modpack/20270101_104859/merged/mods_merged.7z
[INFO] 合并完成（1s, 352785865 字节）
[INFO] py7zr 解包合并档 → .../extracted
[INFO] py7zr 解包完成（1s）
[INFO] 已删除合并档以释放空间（--keep-merged 可保留）
[INFO] 嵌套整合包展开: Beta 1.7.4 PRE3.1.zip → 46 个内层 mods jar
[INFO] 嵌套整合包展开: BetaHorizonsPack-alpha-0.0.11.zip → 24 个内层 mods jar
[INFO] 嵌套展开完成: 2 个整合包, 70 个内层 mods jar 入清单
[INFO] 单模组清点: /home/z/my-project/upload（顶层）
[INFO] 清单: 78 个模组条目, 1 个 sha8 重复项 → .../manifest.csv
=== 槽位计划表 | 将测试的槽位清单 | slots=78 waves=20 (-j 4) ===
SLOT-0001  W1   S1  [54d33c9d]      21029 (21KB)  Advanced Machines Port MP Bukkit v0.2.1.jar  <src:modpack.7z>
...（modpack.7z 共 70 项）...
SLOT-0071  W18  S3  [e8acbb53]    5297807 (5.1MB)  BTWMod4-B0000003.zip  <src:standalone>
SLOT-0072  W18  S4  [fb7ad265]    9562880 (9.2MB)  MITE 1.6.4 R196.zip  <src:standalone>
SLOT-0073  W19  S1  [f57484c0]    1061182 (1.1MB)  Morph-1.12.2-7.2.1.jar  <src:standalone>
SLOT-0074  W19  S2  [f5a150ae]    1277555 (1.3MB)  Morph-1.16.5-10.2.1.jar  <src:standalone>
SLOT-0075  W19  S3  [bd521c0f]    1705237 (1.7MB)  PortalGun-1.10.2-6.0.1-fix-1.jar  <src:standalone>
SLOT-0076  W19  S4  [167888d0]    1717073 (1.7MB)  PortalGun-1.12.2-7.1.0.jar  <src:standalone>
SLOT-0077  W20  S1  [f803ab38]   27022807 (26MB)   SRParasites-1.12.2v1.9.21.jar  <src:standalone>
SLOT-0078  W20  S2  [62821aa5]    7590953 (7.3MB)  slimefun-united-4.10-alpha 050decd.jar  <src:standalone>
  [DUP 跳过] slimefun-united-4.10-alpha+050decd.jar → 与 slimefun-united-4.10-alpha 050decd.jar 内容相同（sha8 一致）
[INFO] wave 1/20 … 20/20: 占位排队（dry-run, 无 JVM）
[MODPACK-SLOT] /tmp/.../extracted/__nested__/Beta 1.7.4 PRE3.1/Multiplayer/mods/... queued   （×78 行）
[MODPACK-SLOT] /home/z/my-project/upload/SRParasites-1.12.2v1.9.21.jar queued
[MODPACK-SLOT] /home/z/my-project/upload/slimefun-united-4.10-alpha 050decd.jar queued
=== FAILED 归纳 (top 10) | 槽位失败 0/78 ===
=== RUN SUMMARY ===
mode=dry-run host=1.20.1 extractor=py7zr jobs=4
volumes=7(extracted) mods-dir=none
manifest_entries=78 duplicates=1 slots=78 waves=20
stamp_dir=/tmp/nexus_modpack/20270101_104859
dry_run_jvm_started=0（本轮基础设施建设；真实测试由主代理统一调度）
```
- 六个必需模组全部入列: SRParasites / Morph(×2) / PortalGun(×2) / slimefun / MITE / BTW ✓
- 全程 real≈4.5s，78/78 槽位 rc=0，exit 0

## REQUESTS
1. 【环境】本轮已在沙箱 venv 执行 `python3 -m pip install py7zr`（1.1.5，副作用：pillow 升至 13.0.0 与 gradio 有 pip 提示冲突，未见运行时影响）。若沙箱重置需重装，否则 runner 自动走降级路径（--mods-dir 兜底）。
2. 【真实测试调度】主代理提供验证入口后运行：`bash scripts/modpack_test_runner.sh -j <N> --verify-cmd '<验证命令> <固定参数>'`（jar 路径作为最后一个参数追加）。结果: /tmp/nexus_modpack/LATEST → slots/*.out + summary/failed_summary.txt。
3. 【嵌套结构】用户 7z 实为 2 个 beta 时代整合包（Beta 1.7.4 Bukkit 生态 46 mods + BetaHorizons 24 mods，Bukkit/AnvilCompat 命名居多，含 override/jar 内嵌类结构）；建议真实测试时注意宿主版本选择（1.7.x 时代 class 格式，Java 21 需走 Nexus 转译路径）。
4. 【磁盘】/tmp 每次全量解包约占 0.8GB，当前保留 2 个 stamp 目录；建议主代理批量真实测试时配 `--clean --keep 1`。
