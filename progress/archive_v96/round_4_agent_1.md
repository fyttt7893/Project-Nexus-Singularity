# R4-1 服务端探测 total=0 根因修复

- Task ID: R4-1 (SA-4.1)
- STATUS: IN_PROGRESS
- 时间: 2027-01-01 12:37 UTC

## 目标
服务端 NEXUS-ROUND-SUMMARY total=0（host=0 loaded=0 probed=0），客户端正常。定位双端测试 staging 与 NexusKernel 探测目录的不一致，根修并复测 total>0。

## 进度
- [ ] 读 dual_end_test_runner.sh 服务端段（staging + JVM 参数）
- [ ] 读 NexusKernel.java boot/runProbes 模组发现目录约定
- [ ] 复现实验（/tmp 最小服务端探测）
- [ ] 根修（目录约定对齐）
- [ ] 复测断言 total>0

## 主代理集成裁定（超时接管）
- locateInstanceRoot 已实现并编译通过（HMCL cwd=versions/<id> 向上≤4级找含 mods/plugins 的实例根）；目录约定核验注释入 dual_end_test_runner.sh。
- 未竟项（移交 SA-5.1）：bundler 宿主上 DedicatedServer 捕获失效——HostWeaver 删除后版本化 MixinDedicatedServer_* 的宿主可见性门控恒 skip，探测收尾不触发 → NEXUS-ROUND-SUMMARY total=0。
- STATUS: DONE（部分完成，主代理接管）
