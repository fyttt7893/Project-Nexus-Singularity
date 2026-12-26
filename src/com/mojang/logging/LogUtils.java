package com.mojang.logging;

/**
 * com.mojang.logging.LogUtils shim（内核 API 面，热修复 #15 修正版）。
 *
 * 真实签名差异（官方源码核实）：
 *   vanilla（≤1.20.4 时代）  getLogger() -> org.apache.logging.log4j.Logger
 *   NeoForge 1.20.4+ 迁移后   getLogger() -> org.slf4j.Logger
 * 两者同为 () 无参——Java 不允许仅返回类型不同的重载。本池中真实调用方
 * （servercore，NeoForge 生态编译产物）期望 slf4j 形态，按其提供；
 * 期望 log4j 形态的调用将得到真实 NoSuchMethodError（可诊断）。
 */
public final class LogUtils {

    private LogUtils() {
    }

    public static org.slf4j.Logger getLogger() {
        return org.slf4j.LoggerFactory.getLogger("Minecraft");
    }

    public static org.slf4j.Logger getLogger(String name) {
        return org.slf4j.LoggerFactory.getLogger(name);
    }

    public static org.slf4j.Logger getLogger(Class<?> clazz) {
        return org.slf4j.LoggerFactory.getLogger(clazz);
    }
}
