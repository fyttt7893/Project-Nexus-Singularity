# R9-1 Fabric 无 entrypoint 族复验（R8-1 承接，A 簇 11 槽/轮）— 子代理 SA-9.1

- Task ID: R9-1
- Agent: SA-9.1（文件面：scripts/verify_round.py；只读盯梢 /tmp/chaos2.log + results/round_*/）
- 开始: 20270101_160131 / 结束: 20270101_163900 UTC
- STATUS: DONE

## ① A 簇复验（chaos2 R01 host=1.21.1，dist 15:59 重建 = R8-1 修复版）— PASS 8/8
- R01 终局 **F12/L45/X16/T73**（chaos1 同 host：F8/L35/X30）。
- **A 簇 8/8 mixin-only 槽全部翻绿**（round_1/nexus-loader.log 8×"MIXIN-ONLY load OK
  …→ NEXUS_LOADED"）：starlight / ferritecore×2 / lazydfu / sodium×2 / dynamic-fps /
  entityculling，verify 表 LOADED。R8-1 预期兑现。
- 差集（X30→16）：A×8 + LuckPerms×3（E，他任务）+ Mekanism-1.21.1（B）+ carpet-1.16.5
  （F）+ slimefun（H）。appleskin bonus LOADED。
- chaos2 R02 (24w06a) **fetch-failed**（网络面，failures.txt 在案；chaos1 同 host 正常）；
  R03 (1.16.5) fetch 慢（网络限速），未 FIN 即收案——A 簇结论以 R01 为准。

## ② 残余 3 槽静态根因 — 纯库位，无代码缺陷
qfapi（quilted_fabric_api：entrypoints=[]、mixinConfigs=[]、classCount=0 聚合容器）+
fixture-sharedlib-v1/v2（classCount=1 类库位）→ 诊断带 R8-1 标记
"library/container jar"。真语义 = 纯库/容器 jar（Fabric Loader 同语义：无初始化面，
隔离即正确终态）。

## ③ 修复实施 — scripts/verify_round.py（R8-1 REQUESTS 1 兑现）
- RECOGNIZED_ISOLATED 且诊断含 "library/container jar" → status=**LOADED**（类比
  R8-15 expected_skip），verdict 附单 token `[LIBRARY:isolated-by-design]`（RE_SLOT
  契约），新增 "LIBRARY n/N total" 信息行（library=0 不输出）；计数行格式不变。
- 沙箱验证（/tmp/r91_verify，零触仓库归档）：round_1 重放 **F12/L48/X13** + LIBRARY
  3/73 ✓；round_16 旧归档重放**逐字节一致**（向后兼容 PASS）✓；RE_SLOT/Master
  Summary（status in FUNCTIONAL/LOADED）解析兼容 ✓；py_compile OK。R03+ 轮实时生效。

## REQUESTS（转主代理）
1. 混沌台账：A 簇 8 槽核销（R8-1 定案）；qfapi+sharedlib×2 起以 LIBRARY/LOADED 记账
   （+3 槽/轮，R03+ 生效）；家族聚类新签名 "MIXIN-ONLY"（R8-1 建议），"no entrypoint in
   metadata" 仅剩库位。
2. chaos2 R02 fetch-failed（无重试，master_test_runner_v8.sh L210-213 直接 continue）——
   建议归 R9-14/15 工程面：fetch 重试/退避，避免网络限速吃轮次。
