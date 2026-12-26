package org.quiltmc.loader.api;

/**
 * Quilt ModContainer shim（内核 API 面，v3 生态补全）。
 * 最小面：id() / rawId()（quilt.mod.json 的 quilt_loader.id）。
 * 未提供的方法将得到真实 NoSuchMethodError（可诊断，不掩盖）。
 */
public interface ModContainer {

    String id();
}
