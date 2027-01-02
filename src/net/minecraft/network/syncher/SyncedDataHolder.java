// SA-5.8 (Round 5) NEW STUB (SA-4.2 REQUESTS #4 follow-up; absent from the v9.1 generator output, 1.21.1-only — not in
// 1.20.4). Real mojmap form, verified by javap of data/mappings/1.21.1_client_mappings.txt obf name (ajz) against
// real_client/1.21.1/client-1.21.1.jar:
//   public interface SyncedDataHolder {
//     void onSyncedDataUpdated(EntityDataAccessor<?>);
//     void onSyncedDataUpdated(List<SynchedEntityData.DataValue<?>>);  }   (both abstract in the real jar)
// Real `abstract class Entity implements ..., SyncedDataHolder` (1.21.1). Both members are declared `default` here
// (behaviour-level: BehaviorProbe only) so Entity can take the edge without re-declaring. Generic wildcards of the real
// jar are erased (StubGenerator convention; the EntityDataAccessor stub is a raw class).
// Pending edge (NOT owned here, see progress/round_5_agent_8.md REQUESTS): Entity implements SyncedDataHolder.
package net.minecraft.network.syncher;

import nexus.runtime.BehaviorProbe;

public interface SyncedDataHolder {

    public default void onSyncedDataUpdated(net.minecraft.network.syncher.EntityDataAccessor p0) {
        BehaviorProbe.record("net.minecraft.network.syncher.SyncedDataHolder.onSyncedDataUpdated", "onSyncedDataUpdated(net.minecraft.network.syncher.EntityDataAccessor)");
    }

    public default void onSyncedDataUpdated(java.util.List p0) {
        BehaviorProbe.record("net.minecraft.network.syncher.SyncedDataHolder.onSyncedDataUpdated", "onSyncedDataUpdated(java.util.List)");
    }
}
