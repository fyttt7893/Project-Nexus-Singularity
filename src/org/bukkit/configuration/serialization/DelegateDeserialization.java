package org.bukkit.configuration.serialization;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * DelegateDeserialization（真实 Bukkit：运行时注解，TYPE 目标）。
 *
 * 修复 K4：CoreProtect ItemUtils 以 `checkcast DelegateDeserialization` +
 * `invokeinterface value()` 的注解代理读取该注解——此前为普通类+实例方法，
 * invokeinterface 非接口形态 → IncompatibleClassChangeError。
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface DelegateDeserialization {

    Class<? extends ConfigurationSerializable> value();
}
