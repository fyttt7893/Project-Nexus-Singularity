// R6-12（R4-4 REQUESTS #3 收尾）：org.bukkit.raid.RaidWave 行为级补齐。
// 池内暂零引用（javap 扫描无 org/bukkit/raid 面）——作为 Raid 族的波次模型按
// 行为级语义落位：波序 set-get 真往返、袭击者真列表、末波标记真布尔。
package org.bukkit.raid;

import nexus.runtime.BehaviorProbe;

/**
 * 袭击波次（袭击的最小推进单元：波序 + 本波袭击者 + 末波标记）。
 */
public interface RaidWave {

    /** R6-12：每波次真状态舱（WeakHashMap 登记，实例回收即释放）。 */
    final class __NexusState {
        private static final java.util.Map<RaidWave, State> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static final class State {
            int waveIndex;
            boolean finalWave;
            Raid raid;
            final java.util.List<org.bukkit.entity.Raider> raiders = new java.util.ArrayList<>();
        }

        static State of(RaidWave wave) {
            return STATES.computeIfAbsent(wave, w -> new State());
        }
    }

    /** 波序（0 基；set-get 真往返，负值钳 0）。 */
    default int getWaveIndex() {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.getWaveIndex", "getWaveIndex()");
        return __NexusState.of(this).waveIndex;
    }

    default void setWaveIndex(int index) {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.setWaveIndex", "setWaveIndex(int)");
        __NexusState.of(this).waveIndex = Math.max(0, index);
    }

    /** 末波标记（默认 false；set-get 真往返）。 */
    default boolean isFinalWave() {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.isFinalWave", "isFinalWave()");
        return __NexusState.of(this).finalWave;
    }

    default void setFinalWave(boolean finalWave) {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.setFinalWave",
                "setFinalWave(boolean)");
        __NexusState.of(this).finalWave = finalWave;
    }

    /** 归属袭击（未关联语义返 null；set-get 真往返）。 */
    default Raid getRaid() {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.getRaid", "getRaid()");
        return __NexusState.of(this).raid;
    }

    default void setRaid(Raid raid) {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.setRaid", "setRaid(Raid)");
        __NexusState.of(this).raid = raid;
    }

    /** 本波袭击者真列表（只读视图；舱侧 addRaider/removeRaider 驱动变更）。 */
    default java.util.List<org.bukkit.entity.Raider> getRaiders() {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.getRaiders", "getRaiders()");
        return java.util.Collections.unmodifiableList(__NexusState.of(this).raiders);
    }

    default void addRaider(org.bukkit.entity.Raider raider) {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.addRaider", "addRaider(Raider)");
        if (raider != null) {
            __NexusState.of(this).raiders.add(raider);
        }
    }

    default void removeRaider(org.bukkit.entity.Raider raider) {
        BehaviorProbe.record("org.bukkit.raid.RaidWave.removeRaider", "removeRaider(Raider)");
        __NexusState.of(this).raiders.remove((Object) raider);
    }
}
