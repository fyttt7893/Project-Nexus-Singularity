package net.neoforged.neoforge.client.model.generators;

import net.minecraft.resources.ResourceLocation;

/** NeoForge ModelFile（内核 API 面；描述符精确与 forge 侧一致）。 */
public class ModelFile {

    protected final ResourceLocation location;

    protected ModelFile(ResourceLocation location) {
        this.location = location;
    }

    public ResourceLocation getLocation() {
        return location;
    }

    @Override
    public String toString() {
        return String.valueOf(location);
    }

    public boolean exists() {
        return false;
    }

    /** 真实 NeoForge 面：已存在模型引用。 */
    public static class ExistingModelFile extends ModelFile {

        public ExistingModelFile(net.minecraft.resources.ResourceLocation location) {
            super(location);
        }

        @Override
        public boolean exists() {
            return true;
        }
    }
}
