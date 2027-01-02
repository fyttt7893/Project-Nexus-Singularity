// SA-7.16 (Round 7) NEW STUB (SA-6.9 REQUESTS #2 follow-up; absent from the v9.1 generator output). Minimal real surface.
// Real mojmap form, verified by javap of data/mappings obf names against real_client/{1.20.4,1.21.1} client jars
// (IDENTICAL in both):
//     public interface ctw/ddd (LevelTimeAccess) extends cts/dcz (LevelReader) {
//         long dayTime();                      // abstract  (aj / ak)
//         default float getMoonBrightness();   // ap / aq
//         default float getTimeOfDay(float);   // f(float)
//         default int getMoonPhase();          // aq / ar
//     }
//   Real LevelAccessor overrides dayTime() as `default long dayTime() { return this.levelData().dayTime(); }` (the tree's
//   LevelAccessor stub is all-default and does not declare it; Level carries the SRG alias m_46468_(), ServerLevel carries
//   getMoonBrightness()). Exactly these 4 members are stubbed here, all `default` and behaviour-level (BehaviourProbe +
//   zero), so (a) implementors (Level / ServerLevel via LevelAccessor) need nothing new, (b) a mod doing invokeinterface
//   on LevelTimeAccess against a Level resolves and returns a deterministic zero instead of failing verification.
// Why it is needed: real LevelAccessor extends CommonLevelAccessor, LevelTimeAccess (wired by SA-7.16) —— mods that
//   checkcast a Level to LevelTimeAccess (time-of-day driven rendering / mob logic) currently hit NoClassDefFoundError.
package net.minecraft.world.level;

import nexus.runtime.BehaviorProbe;

public interface LevelTimeAccess extends net.minecraft.world.level.LevelReader {

    default long dayTime() {
        BehaviorProbe.record("net.minecraft.world.level.LevelTimeAccess.dayTime", "dayTime()");
        return 0L;
    }

    default float getMoonBrightness() {
        BehaviorProbe.record("net.minecraft.world.level.LevelTimeAccess.getMoonBrightness", "getMoonBrightness()");
        return 0.0F;
    }

    default float getTimeOfDay(float p0) {
        BehaviorProbe.record("net.minecraft.world.level.LevelTimeAccess.getTimeOfDay", "getTimeOfDay(float)");
        return 0.0F;
    }

    default int getMoonPhase() {
        BehaviorProbe.record("net.minecraft.world.level.LevelTimeAccess.getMoonPhase", "getMoonPhase()");
        return 0;
    }
}
