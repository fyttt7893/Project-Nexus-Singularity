// R6-8 新增（SA-6.7）：PreparableReloadListener 内接口。引用面证据：Botania
// ConfigDataManagerImpl.m_5540_ 签名引用 net.minecraft.server.packs.resources.
// PreparableReloadListener$PreparationBarrier。真实形态（五宿主 obf：acc$a / afv$a /
// aqc$a / asi$a / aty$a）= public interface；mcp_config_1.20.1 joined.tsrg akr$a:
// m_6769_ complete，描述符 (Ljava/lang/Object;)Ljava/util/concurrent/CompletableFuture;。
package net.minecraft.server.packs.resources;

public interface PreparableReloadListener$PreparationBarrier {

    java.util.concurrent.CompletableFuture m_6769_(java.lang.Object p0);
}
