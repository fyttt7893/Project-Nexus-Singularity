package net.neoforged.neoforge.fluids;

import java.util.HashMap;
import java.util.Map;

/** NeoForge FluidType（内核 API 面；属性桶 + 描述 id，真实语义面）。 */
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
    }
}
