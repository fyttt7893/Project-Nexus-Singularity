package net.neoforged.fml.config;

/** NeoForge ModConfig（内核 API 面；Type + spec + 文件名持有）。 */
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

    public String getFileName() {
        return fileName;
    }
}
