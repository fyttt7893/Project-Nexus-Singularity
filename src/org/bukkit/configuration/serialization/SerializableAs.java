package org.bukkit.configuration.serialization;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * SerializableAs（真实 Bukkit：运行时注解，TYPE 目标，value=序列化别名）。
 *
 * 新建补缺 K7：multiverse NullSpawnLocation 带运行时注解
 * {@code @SerializableAs(value="MVNullLocation (It's a bug if you see this in your config file)")}
 * （javap RuntimeVisibleAnnotations 实证）；MultiverseCore 对其 registerClass 后
 * 依赖 getAlias/getClassByAlias 的别名闭环。
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface SerializableAs {

    String value();
}
