// T3-E 行为化深化：extends ItemMeta（变体继承真实 meta 行为）+ pages 真实 List 存取。
// T3-E 手写行为化深化（终清保护：文件级手写覆盖，StubGenerator 永不重生成覆盖）
package org.bukkit.inventory.meta;

import nexus.runtime.BehaviorProbe;

public class BookMeta extends org.bukkit.inventory.meta.ItemMeta {
    private java.lang.String __nexus_author;
    private org.bukkit.inventory.meta.BookMeta$Generation __nexus_generation;
    private java.lang.String __nexus_title;
    private final java.util.List __nexus_pages = new java.util.ArrayList();

    public java.lang.String getAuthor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.getAuthor", "getAuthor()");
        return __nexus_author;
    }

    public org.bukkit.inventory.meta.BookMeta$Generation getGeneration() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.getGeneration", "getGeneration()");
        return __nexus_generation;
    }

    public int getPageCount() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.getPageCount", "getPageCount()");
        return __nexus_pages.size();
    }

    public java.lang.String getTitle() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.getTitle", "getTitle()");
        return __nexus_title;
    }

    public boolean hasAuthor() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.hasAuthor", "hasAuthor()");
        return __nexus_author != null;
    }

    public boolean hasPages() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.hasPages", "hasPages()");
        return !__nexus_pages.isEmpty();
    }

    public boolean hasTitle() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.hasTitle", "hasTitle()");
        return __nexus_title != null;
    }

    public void setAuthor(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.setAuthor", "setAuthor(java.lang.String)");
        __nexus_author = p0;
    }

    public void setGeneration(org.bukkit.inventory.meta.BookMeta$Generation p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.setGeneration", "setGeneration(org.bukkit.inventory.meta.BookMeta$Generation)");
        __nexus_generation = p0;
    }

    public boolean setTitle(java.lang.String p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.setTitle", "setTitle(java.lang.String)");
        __nexus_title = p0;
        return true;
    }

    public org.bukkit.inventory.meta.BookMeta$Spigot spigot() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.spigot", "spigot()");
        return new org.bukkit.inventory.meta.BookMeta$Spigot(this);
    }

    public void addPage(java.lang.String[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.addPage", "addPage(java.lang.String[])");
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                __nexus_pages.add(p0[i]);
            }
        }
    }

    public java.lang.String getPage(int p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.getPage", "getPage(int)");
        if (p0 < 1 || p0 > __nexus_pages.size()) {
            return null;
        }
        Object v = __nexus_pages.get(p0 - 1);
        return v == null ? null : String.valueOf(v);
    }

    public void setPage(int p0, java.lang.String p1) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.setPage", "setPage(int,java.lang.String)");
        if (p0 >= 1 && p0 <= __nexus_pages.size()) {
            __nexus_pages.set(p0 - 1, p1);
        } else if (p0 == __nexus_pages.size() + 1) {
            __nexus_pages.add(p1);
        }
    }

    public java.util.List getPages() {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.getPages", "getPages()");
        return new java.util.ArrayList(__nexus_pages);
    }

    public void setPages(java.util.List p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.setPages", "setPages(java.util.List)");
        __nexus_pages.clear();
        if (p0 != null) {
            __nexus_pages.addAll(p0);
        }
    }

    public void setPages(java.lang.String[] p0) {
        BehaviorProbe.record("org.bukkit.inventory.meta.BookMeta.setPages", "setPages(java.lang.String[])");
        __nexus_pages.clear();
        if (p0 != null) {
            for (int i = 0; i < p0.length; i++) {
                __nexus_pages.add(p0[i]);
            }
        }
    }
}
