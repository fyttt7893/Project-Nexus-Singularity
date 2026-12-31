package org.bukkit.configuration;

import nexus.runtime.BehaviorProbe;

/**
 * InvalidConfigurationException（真实 Bukkit：extends Exception）。
 *
 * 修复 K3：Slimefun LocalizationService 的异常表 catch 该类（Verifier 要求
 * catch 类型为 Throwable 子类，否则装载即 VerifyError）。此前纯类形态 =
 * VerifyError 家族根因之一。printStackTrace()V 由 Throwable 继承提供（语料
 * 调用面 InvalidConfigurationException.printStackTrace:()V 兼容）。
 */
public class InvalidConfigurationException extends Exception {

    public InvalidConfigurationException() {
        super();
        BehaviorProbe.record("org.bukkit.configuration.InvalidConfigurationException.<init>",
                "<init>()");
    }

    public InvalidConfigurationException(String msg) {
        super(msg);
        BehaviorProbe.record("org.bukkit.configuration.InvalidConfigurationException.<init>",
                "<init>(" + msg + ")");
    }

    public InvalidConfigurationException(Throwable cause) {
        super(cause);
        BehaviorProbe.record("org.bukkit.configuration.InvalidConfigurationException.<init>",
                "<init>(Throwable)");
    }

    public InvalidConfigurationException(String msg, Throwable cause) {
        super(msg, cause);
        BehaviorProbe.record("org.bukkit.configuration.InvalidConfigurationException.<init>",
                "<init>(" + msg + ", Throwable)");
    }
}
