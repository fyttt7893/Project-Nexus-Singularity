package org.quiltmc.qsl.base.api.entrypoint;

import org.quiltmc.loader.api.ModContainer;

/**
 * Quilt QSL ModInitializer shim（内核 API 面）。
 * 真实签名：void onInitialize(ModContainer mod)。
 * EntrypointInvoker 在探测到本接口时以真实 ModContainer 实参调用。
 */
public interface ModInitializer {

    void onInitialize(ModContainer mod);
}
