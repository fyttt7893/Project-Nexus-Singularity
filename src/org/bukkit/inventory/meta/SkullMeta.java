// T3-E 行为化深化：extends ItemMeta；owner 三态真实存取，hasOwner 真实判定。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class SkullMeta extends org.bukkit.inventory.meta.ItemMeta {
    private java.lang.String __nexus_owner;
    private org.bukkit.profile.PlayerProfile __nexus_ownerProfile;
    private org.bukkit.OfflinePlayer __nexus_owningPlayer;

    public void displayName(net.kyori.adventure.text.Component p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.displayName", "displayName(net.kyori.adventure.text.Component)");
        super.displayName(p0);
    }

    public java.lang.String getOwner() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.getOwner", "getOwner()");
        return __nexus_owner;
    }

    public org.bukkit.profile.PlayerProfile getOwnerProfile() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.getOwnerProfile", "getOwnerProfile()");
        return __nexus_ownerProfile;
    }

    public org.bukkit.OfflinePlayer getOwningPlayer() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.getOwningPlayer", "getOwningPlayer()");
        return __nexus_owningPlayer;
    }

    public boolean hasOwner() {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.hasOwner", "hasOwner()");
        return __nexus_owner != null || __nexus_ownerProfile != null || __nexus_owningPlayer != null;
    }

    public void setDisplayName(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.setDisplayName", "setDisplayName(java.lang.String)");
        super.setDisplayName(p0);
    }

    public boolean setOwner(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.setOwner", "setOwner(java.lang.String)");
        __nexus_owner = p0;
        return p0 != null;
    }

    public void setOwnerProfile(org.bukkit.profile.PlayerProfile p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.setOwnerProfile", "setOwnerProfile(org.bukkit.profile.PlayerProfile)");
        __nexus_ownerProfile = p0;
    }

    public boolean setOwningPlayer(org.bukkit.OfflinePlayer p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.SkullMeta.setOwningPlayer", "setOwningPlayer(org.bukkit.OfflinePlayer)");
        __nexus_owningPlayer = p0;
        return p0 != null;
    }
}
