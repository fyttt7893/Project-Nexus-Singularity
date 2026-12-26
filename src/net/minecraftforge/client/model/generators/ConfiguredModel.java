package net.minecraftforge.client.model.generators;

import java.util.ArrayList;
import java.util.List;

/**
 * ConfiguredModel（内核 API 面，真实 Forge 语义面）：变体模型配置
 * （Builder 链式真实实现；BlockStateProvider 变体 API 的构件）。
 */
public final class ConfiguredModel {

    final ModelFile modelFile;
    final int rotationX;
    final int rotationY;
    final int uvLock;
    final int weight;

    private ConfiguredModel(Builder builder) {
        this.modelFile = builder.modelFile;
        this.rotationX = builder.rotationX;
        this.rotationY = builder.rotationY;
        this.uvLock = builder.uvLock;
        this.weight = builder.weight;
    }

    public ModelFile getModel() {
        return modelFile;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private ModelFile modelFile;
        private int rotationX;
        private int rotationY;
        private int uvLock;
        private int weight = 1;

        private Builder() {
        }

        public Builder modelFile(ModelFile modelFile) {
            this.modelFile = modelFile;
            return this;
        }

        public Builder rotationX(int rotationX) {
            this.rotationX = rotationX;
            return this;
        }

        public Builder rotationY(int rotationY) {
            this.rotationY = rotationY;
            return this;
        }

        public Builder uvLock(boolean uvLock) {
            this.uvLock = uvLock ? 1 : 0;
            return this;
        }

        public Builder weight(int weight) {
            this.weight = weight;
            return this;
        }

        public ConfiguredModel build() {
            return new ConfiguredModel(this);
        }

        public static List<ConfiguredModel> allYRotations(ModelFile modelFile, int xRot,
                boolean uvLock) {
            List<ConfiguredModel> out = new ArrayList<>();
            for (int y = 0; y < 360; y += 90) {
                out.add(ConfiguredModel.builder().modelFile(modelFile)
                        .rotationX(xRot).rotationY(y).uvLock(uvLock).build());
            }
            return out;
        }

        public static List<ConfiguredModel> allRotations(ModelFile modelFile, boolean uvLock) {
            return allYRotations(modelFile, 0, uvLock);
        }
    }
}
