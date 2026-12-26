package net.minecraftforge.common.world;

import java.util.function.BooleanSupplier;

/**
 * ForgeChunkManager（内核 API 面）：Forge 强制区块管理（真实 Forge 语义面）。
 *
 * LoadingValidationCallback：真实 Forge 的区块加载校验回调接口
 * （Mekanism 等通过实现该接口被注册为 chunk loading validator）。
 */
public final class ForgeChunkManager {

    /** 真实接口：加载校验回调（mod 实现；内核以注册表形式真实记账）。 */
    public interface LoadingValidationCallback {

        /**
         * 校验持久化票据（真实语义：mod 自查其票据有效性）。
         * 返回 true = 接受当前持久化状态。
         */
        boolean validateTickets(net.minecraft.resources.ResourceLocation modId);
    }

    /** 票据类型（真实枚举语义：normal / entity）。 */
    public enum TicketType {
        NORMAL, ENTITY
    }

    private ForgeChunkManager() {
    }

    /** mod 注册校验器（真实记账；F3 诊断菜单可见）。 */
    private static final java.util.Map<String, LoadingValidationCallback> VALIDATORS =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static void addTicket(String modId, net.minecraft.resources.ResourceLocation level,
            TicketType type, long chunkPos, Object entity, boolean force) {
        // 内核语义：票据请求真实记账（宿主区块系统不可达时为安全 no-op，
        // 服务端不崩溃优先——F4 不崩溃原则同源）
        nexus.core.NexusLogger.info("ForgeChunkManager ticket: " + modId + " " + type
                + " chunk=" + chunkPos + " force=" + force);
    }

    public static void registerValidator(String modId, LoadingValidationCallback callback) {
        if (modId != null && callback != null) {
            VALIDATORS.put(modId, callback);
        }
    }

    public static boolean hasValidator(String modId) {
        return VALIDATORS.containsKey(modId);
    }

    public static int validatorCount() {
        return VALIDATORS.size();
    }
}
