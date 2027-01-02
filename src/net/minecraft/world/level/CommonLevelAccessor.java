// SA-6.9 (Round 6) NEW STUB (SA-5.8 REQUESTS #2 follow-up; absent from the v9.1 generator output).
// Real mojmap form, verified by javap of data/mappings obf names against real_client/{1.20.4,1.21.1} client jars
// (identical in both):
//     public interface CommonLevelAccessor extends EntityGetter, LevelReader, LevelSimulatedRW   (dcx's parent; dci)
//     public interface LevelAccessor extends CommonLevelAccessor, LevelTimeAccess                  (dcx)
//     public class Level implements LevelAccessor, AutoCloseable                                    (dwv)
//   i.e. in real MC a Level IS-A EntityGetter *transitively* through LevelAccessor -> CommonLevelAccessor -> EntityGetter.
// Why a separate interface (and not `Level implements EntityGetter`): adding EntityGetter directly on Level makes javac
//   report "class Level inherits unrelated defaults for getPlayerByUUID(UUID) from types EntityGetter and LevelAccessor"
//   (the LevelAccessor stub carries its own default of the same signature). Putting EntityGetter on a super-interface of
//   LevelAccessor lets the sub-interface default legally override -> conflict resolved. Same trick SA-4.2 used for
//   LevelAccessor -> LevelReader.
// Deviations from real (kept minimal): LevelSimulatedRW / LevelTimeAccess stubs do not exist in this tree -> not
//   extended here. Interface is deliberately empty (no members of its own in real MC either); every EntityGetter member
//   is an all-default stub from SA-5.8 (behaviour-level: BehaviorProbe + zero/false/null).
// SA-7.16 (Round 7) EDGE WIRING (SA-6.9 REQUESTS #2 follow-up): + extends net.minecraft.world.level.LevelSimulatedRW
//   (new all-default-free interface, see LevelSimulatedRW.java). The extends list now matches real
//   `dci extends dcn,dcz,ddb` 1:1. LevelSimulatedRW has no members, so there is nothing to conflict with; LevelAccessor /
//   Level / ServerLevel become assignable to LevelSimulatedRW (mods checkcasting a Level to it no longer hit
//   NoClassDefFoundError). Members untouched.
// Effect: LevelAccessor / Level / ServerLevel become assignable to EntityGetter, so mods doing invokeinterface on
//   EntityGetter (getEntities / getEntitiesOfClass / players / getNearestPlayer ...) against a Level no longer hit
//   VerifyError (not assignable) / ICCE.
package net.minecraft.world.level;

public interface CommonLevelAccessor extends net.minecraft.world.level.EntityGetter, net.minecraft.world.level.LevelReader, net.minecraft.world.level.LevelSimulatedRW {
}
