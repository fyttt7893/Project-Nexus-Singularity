// SA-4.4（Round 4）：形态照抄真实字节码 —— `public class vazkii.botania.api.block.FloatingFlower$IslandType`
// （非 enum 的注册表型常量类：static registry Map、10 个 public static final 常量、public ctor(String) 入表、
//   static ofType(String) 查表、toString() 返回 typeName）。
package vazkii.botania.api.block;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class FloatingFlower$IslandType {

    private static final Map<String, FloatingFlower$IslandType> registry = Collections.synchronizedMap(new HashMap<>());

    public static final FloatingFlower$IslandType GRASS = new FloatingFlower$IslandType("GRASS");
    public static final FloatingFlower$IslandType PODZOL = new FloatingFlower$IslandType("PODZOL");
    public static final FloatingFlower$IslandType MYCEL = new FloatingFlower$IslandType("MYCEL");
    public static final FloatingFlower$IslandType SNOW = new FloatingFlower$IslandType("SNOW");
    public static final FloatingFlower$IslandType DRY = new FloatingFlower$IslandType("DRY");
    public static final FloatingFlower$IslandType GOLDEN = new FloatingFlower$IslandType("GOLDEN");
    public static final FloatingFlower$IslandType VIVID = new FloatingFlower$IslandType("VIVID");
    public static final FloatingFlower$IslandType SCORCHED = new FloatingFlower$IslandType("SCORCHED");
    public static final FloatingFlower$IslandType INFUSED = new FloatingFlower$IslandType("INFUSED");
    public static final FloatingFlower$IslandType MUTATED = new FloatingFlower$IslandType("MUTATED");

    private final String typeName;

    public FloatingFlower$IslandType(String typeName) {
        this.typeName = typeName;
        registry.put(typeName, this);
    }

    public static FloatingFlower$IslandType ofType(String typeName) {
        return registry.get(typeName);
    }

    @Override
    public String toString() {
        return typeName;
    }
}
