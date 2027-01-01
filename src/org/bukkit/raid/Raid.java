// R6-12（R4-4 REQUESTS #3 收尾）：org.bukkit.raid.Raid 行为级补齐。
// 真实 Bukkit API 形态（1.15+）：interface Raid + 嵌套 enum RaidStatus
// （ONGOING/VICTORY/LOSS）；成员 getId/getLocation/getStatus/getBadOmenLevel/
// setBadOmenLevel/getRaiders。池内暂零引用（javap 扫描无 org/bukkit/raid 面）——
// 按真实层次与行为级语义落位（set-get 真往返、真列表、真枚举值）。
package org.bukkit.raid;

import nexus.runtime.BehaviorProbe;

/**
 * 村庄袭击（真实 Bukkit API：org.bukkit.raid.Raid）。
 * 行为级：凶兆等级 set-get 真往返（0-5 钳制）、袭击者真列表、状态真枚举。
 */
public interface Raid {

    /** 袭击状态（真实 API：RaidStatus——真枚举，values() 为真数组）。 */
    enum RaidStatus {
        /** 进行中。 */
        ONGOING,
        /** 村庄胜利（袭击被击退）。 */
        VICTORY,
        /** 村庄失利（袭击得手）。 */
        LOSS
    }

    /** R6-12：每袭击真状态舱（WeakHashMap 登记，实例回收即释放）。 */
    final class __NexusState {
        private static final java.util.Map<Raid, State> STATES =
                java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static final class State {
            int badOmenLevel = 1;
            RaidStatus status = RaidStatus.ONGOING;
            final java.util.List<org.bukkit.entity.Raider> raiders = new java.util.ArrayList<>();
        }

        static State of(Raid raid) {
            return STATES.computeIfAbsent(raid, r -> new State());
        }
    }

    /** 袭击稳定标识（真实 API：long id）。 */
    default long getId() {
        BehaviorProbe.record("org.bukkit.raid.Raid.getId", "getId()");
        return System.identityHashCode(this) & 0xFFFFFFFFL;
    }

    /** 袭击发生地（桩环境无方位数据，ABSENT 语义返 null）。 */
    default org.bukkit.Location getLocation() {
        BehaviorProbe.record("org.bukkit.raid.Raid.getLocation", "getLocation()");
        return null;
    }

    /** 袭击状态（默认 ONGOING；状态舱 set-get 真往返经 setStatus）。 */
    default RaidStatus getStatus() {
        BehaviorProbe.record("org.bukkit.raid.Raid.getStatus", "getStatus()");
        return __NexusState.of(this).status;
    }

    /** 状态舱侧状态迁移（行为级往返；真实 API 只读面，本舱侧 setter 供宿主桥驱动）。 */
    default void setStatus(RaidStatus status) {
        BehaviorProbe.record("org.bukkit.raid.Raid.setStatus", "setStatus(RaidStatus)");
        __NexusState.of(this).status = status == null ? RaidStatus.ONGOING : status;
    }

    /** 凶兆等级（默认 1；真实契约范围 0-5）。 */
    default int getBadOmenLevel() {
        BehaviorProbe.record("org.bukkit.raid.Raid.getBadOmenLevel", "getBadOmenLevel()");
        return __NexusState.of(this).badOmenLevel;
    }

    /** 凶兆等级 set-get 真往返（0-5 钳制；负值/越界钳制不抛——宿主侧宽容语义）。 */
    default void setBadOmenLevel(int level) {
        BehaviorProbe.record("org.bukkit.raid.Raid.setBadOmenLevel",
                "setBadOmenLevel(int)");
        __NexusState.of(this).badOmenLevel = Math.max(0, Math.min(5, level));
    }

    /** 本袭击袭击者真列表（只读视图；舱侧 addRaider/removeRaider 驱动变更）。 */
    default java.util.List<org.bukkit.entity.Raider> getRaiders() {
        BehaviorProbe.record("org.bukkit.raid.Raid.getRaiders", "getRaiders()");
        return java.util.Collections.unmodifiableList(__NexusState.of(this).raiders);
    }

    /** 袭击者加入（行为级；真实 API 只读面的舱侧驱动口）。 */
    default void addRaider(org.bukkit.entity.Raider raider) {
        BehaviorProbe.record("org.bukkit.raid.Raid.addRaider", "addRaider(Raider)");
        if (raider != null) {
            __NexusState.of(this).raiders.add(raider);
        }
    }

    /** 袭击者移除（行为级）。 */
    default void removeRaider(org.bukkit.entity.Raider raider) {
        BehaviorProbe.record("org.bukkit.raid.Raid.removeRaider", "removeRaider(Raider)");
        __NexusState.of(this).raiders.remove((Object) raider);
    }
}
