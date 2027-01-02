// SA-7.16 (Round 7) NEW STUB (SA-6.9 REQUESTS #2 follow-up; absent from the v9.1 generator output). Minimal real surface.
// Real mojmap form, verified by javap of data/mappings obf names against real_client/{1.20.4,1.21.1} client jars
// (IDENTICAL in both):
//     public interface ctu/ddb (LevelSimulatedRW) extends ctv/ddc (LevelSimulatedReader), ctx/dde (LevelWriter) {}
//   -> LevelSimulatedRW owns NO members of its own (it is purely the union of a read side and a write side). Its real
//      parents own: LevelSimulatedReader = isStateAtPosition / isFluidAtPosition / getBlockEntity(BlockPos,BlockEntityType) /
//      getHeightmapPos; LevelWriter = setBlock(BlockPos,BlockState,int,int) / setBlock(BlockPos,BlockState,int) /
//      removeBlock / destroyBlock.
// Why it is needed: real CommonLevelAccessor extends EntityGetter, LevelReader, LevelSimulatedRW and LevelAccessor extends
//   CommonLevelAccessor, LevelTimeAccess (both wired by SA-7.16). Mods that checkcast / invokeinterface on
//   LevelSimulatedRW against a Level (e.g. world-gen / decoration code taking a "simulated" rw view) currently hit
//   NoClassDefFoundError because the type does not exist in this tree at all.
// Deviation from real (deliberate, documented): LevelSimulatedReader and LevelWriter have no stubs in this tree and are
//   NOT owned by SA-7.16, so they are not extended here and the interface is left EMPTY (exactly its real own-member
//   surface = none). Their members were NOT flattened into this interface on purpose: (a) keeps the stub honest about
//   what the real type declares, (b) avoids re-homing 8 methods whose real declaring types are different interfaces.
//   Impact: assignability (LevelAccessor/Level/CommonLevelAccessor IS-A LevelSimulatedRW) is real; a mod calling e.g.
//   `invokeinterface LevelSimulatedRW.setBlock(...)` would still need the parents stubbed. Checked: none of those 8
//   signatures is declared anywhere in the LevelReader/BlockGetter/... tree, so wiring `extends LevelSimulatedReader,
//   LevelWriter` later is conflict-free (2 tokens + 2 new all-default files) —— see REQUESTS #2.
package net.minecraft.world.level;

public interface LevelSimulatedRW {
}
