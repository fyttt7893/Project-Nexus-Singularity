package net.minecraftforge.client.model.generators;

import nexus.runtime.BehaviorProbe;

import net.minecraft.resources.ResourceLocation;

/**
 * ModelFile（内核 API 面，真实 Forge 语义面）：模型文件引用。
 *
 * 描述符精确：protected ModelFile(ResourceLocation) / getLocation() ——
 * Create 6.x 的 &lt;clinit&gt; 直接构造本类（Create.java:91，v4 轮真实堆栈）。
 */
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

    /** 真实 Forge：未生成模型（exists()=false）——内核面返回 false。 */
    public boolean exists() {
        BehaviorProbe.record("net.minecraftforge.client.model.generators.ModelFile.exists", "exists()");
        return false;
    }

    /** 真实 Forge 面：已存在模型引用（ExistingFileHelper 语义；v5 手写面补全）。 */
    public static class ExistingModelFile extends ModelFile {

        public ExistingModelFile(net.minecraft.resources.ResourceLocation location) {
            super(location);
        }

        @Override
        public boolean exists() {
            BehaviorProbe.record("net.minecraftforge.client.model.generators.ModelFile.ExistingModelFile.exists", "exists()");
            return true;
        }
    }
}
