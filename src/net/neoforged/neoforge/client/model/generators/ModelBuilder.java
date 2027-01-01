// R8-6（SA-8.6）继承链定形：真实 NeoForge —— ModelBuilder<T> extends ModelFile。
// 旧学习态「ModelBuilder extends BlockModelBuilder」方向相反 = create-1.21.1
// VerifyError 根因：CreateRegistrate.lambda$paletteStoneBlock$7 @31
// BlockModelProvider.cubeAll→ModelBuilder 结果传入 @34
// RegistrateBlockstateProvider.simpleBlock(Block, ModelFile) 实参位不可赋值
//（"Bad type on operand stack"，R01 在案）。
// 成员面：parent/texture/renderType（真实 NeoForge 声明于本类；桩面行为探针）。
// R8-5（SA-8.5）补：texture(String,ResourceLocation) 重载——全语料引用面实测
//（create-1.21.1/Registrate/simulated 段 owner=BlockModelBuilder/ItemModelBuilder
// .texture(String,RL) 沿继承链向上解析至此；真实 NeoForge 同签名）。
package net.neoforged.neoforge.client.model.generators;

import nexus.runtime.BehaviorProbe;

public class ModelBuilder extends net.neoforged.neoforge.client.model.generators.ModelFile {

    public ModelBuilder(net.minecraft.resources.ResourceLocation location) {
        super(location);
    }

    public ModelBuilder() {
        super(null);
        BehaviorProbe.record("net.neoforged.neoforge.client.model.generators.ModelBuilder.<init>", "<init>()");
    }

    public net.neoforged.neoforge.client.model.generators.ModelBuilder parent(
            net.neoforged.neoforge.client.model.generators.ModelFile p0) {
        BehaviorProbe.record("net.neoforged.neoforge.client.model.generators.ModelBuilder.parent",
                "parent(net.neoforged.neoforge.client.model.generators.ModelFile)");
        return this;
    }

    public net.neoforged.neoforge.client.model.generators.ModelBuilder texture(
            java.lang.String p0, java.lang.String p1) {
        BehaviorProbe.record("net.neoforged.neoforge.client.model.generators.ModelBuilder.texture",
                "texture(java.lang.String,java.lang.String)");
        return this;
    }

    public net.neoforged.neoforge.client.model.generators.ModelBuilder texture(
            java.lang.String p0, net.minecraft.resources.ResourceLocation p1) {
        BehaviorProbe.record("net.neoforged.neoforge.client.model.generators.ModelBuilder.texture",
                "texture(java.lang.String,net.minecraft.resources.ResourceLocation)");
        return this;
    }

    public net.neoforged.neoforge.client.model.generators.ModelBuilder renderType(
            java.lang.String p0) {
        BehaviorProbe.record("net.neoforged.neoforge.client.model.generators.ModelBuilder.renderType",
                "renderType(java.lang.String)");
        return this;
    }
}
