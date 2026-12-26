package net.minecraftforge.fluids;

import java.util.HashMap;
import java.util.Map;

/**
 * FluidType（内核 API 面）：流体类型（真实 Forge 1.19.3+ 语义）。
 * 属性桶 + 描述 id（不透明承载；无 MC 类型依赖）。
 */
public class FluidType {

    private final Map<String, Object> properties = new HashMap<>();
    private final String id;

    public FluidType(Properties properties, String id) {
        if (properties != null) {
            this.properties.putAll(properties.map);
        }
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public Object getProperty(String key) {
        return properties.get(key);
    }

    /** 真实 Forge：FluidType.Properties（构建器语义）。 */
    public static final class Properties {

        final Map<String, Object> map = new HashMap<>();

        public Properties density(int density) {
            map.put("density", density);
            return this;
        }

        public Properties viscosity(int viscosity) {
            map.put("viscosity", viscosity);
            return this;
        }

        public Properties temperature(int temperature) {
            map.put("temperature", temperature);
            return this;
        }

        public Properties luminance(int luminance) {
            map.put("luminance", luminance);
            return this;
        }

        public Properties lightLevel(int lightLevel) {
            map.put("lightLevel", lightLevel);
            return this;
        }
    }
}
