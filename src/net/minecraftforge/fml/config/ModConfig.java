package net.minecraftforge.fml.config;

/**
 * ModConfig（内核 API 面）：配置持有（Type + spec + 文件名）。
 * 真实语义映射：registerConfig 时由内核记账（F3 冲突/诊断菜单可见），
 * 文件名与真实 Forge 布局一致（config/&lt;modid&gt;-&lt;type&gt;.json 族）。
 */
public class ModConfig {

    public enum Type {
        COMMON, CLIENT, SERVER, STARTUP
    }

    private final Type type;
    private final IConfigSpec spec;
    private final String fileName;

    public ModConfig(Type type, IConfigSpec spec, String fileName) {
        this.type = type;
        this.spec = spec;
        this.fileName = fileName;
    }

    public Type getType() {
        return type;
    }

    public IConfigSpec getSpec() {
        return spec;
    }

    public IConfigSpec getConfigData() {
        return spec;
    }

    public String getFileName() {
        return fileName;
    }

    public String getFullPath() {
        return net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get()
                .resolve(fileName).toString();
    }
}
