// SA-4.2 (Round 4) minimal interface stub (new file, "新建最小接口" per task; signature copied from real mojmap).
// Real hierarchy (javap of data/mappings obf names against real_client/{1.20.4,1.21.1} client jars):
//   1.21.1  net.minecraft.world.entity.Attackable -> bso:  public interface bso { btn Y_(); }      (btn = LivingEntity)
//   1.20.4  net.minecraft.world.entity.Attackable -> blt:  public interface blt { bml V_(); }      (bml = LivingEntity)
//   mojmap member (both versions):  net.minecraft.world.entity.LivingEntity getLastAttacker()
//   real edge:  abstract class LivingEntity extends Entity implements Attackable
// Only the referenced member is declared (default method, BehaviorProbe body per stub-tree convention).
package net.minecraft.world.entity;

import nexus.runtime.BehaviorProbe;

public interface Attackable {

    default net.minecraft.world.entity.LivingEntity getLastAttacker() {
        BehaviorProbe.record("net.minecraft.world.entity.Attackable.getLastAttacker", "getLastAttacker()");
        return null;
    }
}
