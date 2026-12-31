// T3-E 行为化深化：extends ItemMeta$Spigot（协变返回支撑 BookMeta.spigot()）+ 页面真实落 List。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class BookMeta$Spigot extends org.bukkit.inventory.meta.ItemMeta$Spigot {
    private final org.bukkit.inventory.meta.BookMeta __nexus_book;

    public BookMeta$Spigot() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta$Spigot.<init>", "<init>()");
        __nexus_book = null;
    }

    BookMeta$Spigot(org.bukkit.inventory.meta.BookMeta book) {
        super(book);
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta$Spigot.<init>", "<init>(org.bukkit.inventory.meta.BookMeta)");
        __nexus_book = book;
    }

    public void addPage(net.md_5.bungee.api.chat.BaseComponent[][] p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta$Spigot.addPage", "addPage(net.md_5.bungee.api.chat.BaseComponent[][])");
        if (__nexus_book != null) {
            __nexus_book.addPage(new java.lang.String[]{p0 == null ? null : java.util.Arrays.deepToString(p0)});
        }
    }
}
