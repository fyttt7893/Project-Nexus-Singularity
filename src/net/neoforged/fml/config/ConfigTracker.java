// v9.6 R9-6 手工补充 —— neoforge FML ConfigTracker 存根缺失面修复。
// 语料引用面（javap 精确提取）：
//   - data/external/moonlight-1.21.1-3.9.14-neoforge.jar ::
//       net/mehvahdjukaar/moonlight/platform/ConfigHacks.<clinit>：
//         ldc net/neoforged/fml/config/ConfigTracker + ldc "LOGGER"
//         → replaceStaticField(ConfigTracker.class, "LOGGER", ShushLogger 包装)
//         （静态 LOGGER 替换 hack：静音 FML 配置警告日志）
//   - moonlight ConfigTrackerMixin.ml$ignoreConfigWarning：
//       引用 net/neoforged/fml/config/ModConfig.getModId（ModConfig 存根已生成）
// 真实 FML 1.21.1 API 面：enum ConfigTracker { INSTANCE; ... } + slf4j LOGGER。
// LOGGER static 非 final（moonlight 走 sun.misc.Unsafe.staticFieldBase/putObject
// 写回路径，保持可写面）。
package net.neoforged.fml.config;

import nexus.runtime.BehaviorProbe;

public enum ConfigTracker {
    INSTANCE;

    /** moonlight ConfigHacks 替换写入面（slf4j：ShushLogger checkcast slf4j Logger）。 */
    public static org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("FMLConfigTracker");

    /** 真实 API 面：mod 配置登记（探针记账，不落盘）。 */
    public void trackConfig(net.neoforged.fml.config.ModConfig config) {
        BehaviorProbe.record("net.neoforged.fml.config.ConfigTracker.trackConfig",
                "trackConfig(net.neoforged.fml.config.ModConfig)");
    }
}
