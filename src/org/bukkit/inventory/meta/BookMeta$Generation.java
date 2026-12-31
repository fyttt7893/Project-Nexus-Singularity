// T3-E 行为化深化：真实代际常量锚（ORIGINAL/… getfield 链接可用）+ toString 真实返回。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class BookMeta$Generation {
    public static final org.bukkit.inventory.meta.BookMeta$Generation ORIGINAL = new org.bukkit.inventory.meta.BookMeta$Generation("ORIGINAL");
    public static final org.bukkit.inventory.meta.BookMeta$Generation COPY_OF_ORIGINAL = new org.bukkit.inventory.meta.BookMeta$Generation("COPY_OF_ORIGINAL");
    public static final org.bukkit.inventory.meta.BookMeta$Generation COPY_OF_COPY = new org.bukkit.inventory.meta.BookMeta$Generation("COPY_OF_COPY");
    public static final org.bukkit.inventory.meta.BookMeta$Generation TATTERED = new org.bukkit.inventory.meta.BookMeta$Generation("TATTERED");

    private final java.lang.String __nexus_name;

    private BookMeta$Generation(java.lang.String name) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta$Generation.<init>", "<init>(java.lang.String)");
        __nexus_name = name;
    }

    public java.lang.String toString() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta$Generation.toString", "toString()");
        return __nexus_name == null ? "GENERATION" : __nexus_name;
    }
}
