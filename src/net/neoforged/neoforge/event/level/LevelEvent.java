// v9.6 R9-6 手工补充 —— neoforge LevelEvent 存根缺失面修复。
// 语料引用面（javap 精确提取）：
//   - data/external/moonlight-1.21.1-3.9.14-neoforge.jar ::
//       net/mehvahdjukaar/moonlight/api/platform/platform/PlatHelperImpl.<clinit>：
//         new net/neoforged/neoforge/event/level/LevelEvent$Unload
//         invokespecial <init>(Lnet/minecraft/world/level/LevelAccessor;)V
//         （级别卸载监听：平台缓存清理）
// 真实 NeoForge 1.21.1 API 面：LevelEvent extends Event + getLevel() +
// static class Unload extends LevelEvent（ctor(LevelAccessor)）。
package net.neoforged.neoforge.event.level;

import nexus.runtime.BehaviorProbe;

public class LevelEvent extends net.neoforged.bus.api.Event {

    private final net.minecraft.world.level.LevelAccessor level;

    public LevelEvent(net.minecraft.world.level.LevelAccessor level) {
        BehaviorProbe.record("net.neoforged.neoforge.event.level.LevelEvent.<init>",
                "<init>(net.minecraft.world.level.LevelAccessor)");
        this.level = level;
    }

    public net.minecraft.world.level.LevelAccessor getLevel() {
        BehaviorProbe.record("net.neoforged.neoforge.event.level.LevelEvent.getLevel", "getLevel()");
        return this.level;
    }

    /** 真实 API 面：级别卸载事件（moonlight 平台缓存清理监听面）。 */
    public static class Unload extends LevelEvent {

        public Unload(net.minecraft.world.level.LevelAccessor level) {
            super(level);
            BehaviorProbe.record("net.neoforged.neoforge.event.level.LevelEvent$Unload.<init>",
                    "<init>(net.minecraft.world.level.LevelAccessor)");
        }
    }
}
