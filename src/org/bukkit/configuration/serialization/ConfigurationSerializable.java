package org.bukkit.configuration.serialization;

import java.util.Map;

/**
 * ConfigurationSerializable（真实 Bukkit：抽象 serialize()）。
 *
 * 语料证据：CoreProtect BlockMetaCodec/EntityDataCodec
 * invokeinterface ConfigurationSerializable.serialize()Ljava/util/Map; ×2 ——
 * 插件自带实现类覆写本方法；此前 default typedDefault 假行为改为真实抽象契约。
 */
public interface ConfigurationSerializable {

    Map<String, Object> serialize();
}
