package nexus.mixin.client;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import nexus.core.NexusLogger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;

/**
 * V9.2 F3 GUI：TitleScreen init() TAIL 注入，真实添加 "Nexus Loader" 按钮并写出
 * 强制日志标记（测试脚本据此断言注入真实生效，而非仅进程存活）。
 *
 * <p>实现约束（真实宿主 + 桩宿主双兼容）：
 * <ul>
 *   <li>{@code targets} 字符串形式：PREPARE 期不加载 MC 类，避免混淆宿主解析失败。</li>
 *   <li>零编译期 MC 类引用：按钮/组件/回调全部经反射按名解析。原因：内核域类
 *       （nexus/**）不允许直接引用会下沉到 api-classes 的 net.minecraft 桩类
 *       （split-kernel-api.py 硬冲突审计 exit 4）；同时反射字符串不参与混淆重映射，
 *       在 mojmap 宿主上直接可用。</li>
 *   <li>不 {@code extends Screen}：Mixin 0.8.7 不搜索父类 @Inject 目标，且
 *       父类方法 @Shadow 会污染整个 transformer 会话；改为运行期在宿主
 *       TitleScreen 实例上反射调用 {@code addRenderableOnly(Renderable)}。</li>
 *   <li>{@code init()V} 完整描述符：Screen 存在三个 init 重载。</li>
 *   <li>日志在按钮添加之后写出：标记出现即代表注入路径真正执行。</li>
 * </ul>
 */
@Mixin(targets = "net.minecraft.client.gui.screens.TitleScreen", remap = false)
public abstract class MixinTitleScreen {

    @Inject(method = "init()V", at = @At("TAIL"), remap = false)
    private void nexus$onInit(CallbackInfo ci) {
        try {
            ClassLoader cl = getClass().getClassLoader();
            Class<?> buttonClass = Class.forName(
                    "net.minecraft.client.gui.components.Button", false, cl);
            Class<?> onPressClass = Class.forName(
                    "net.minecraft.client.gui.components.Button$OnPress", false, cl);
            Class<?> narrationClass = Class.forName(
                    "net.minecraft.client.gui.components.Button$CreateNarration", false, cl);
            Class<?> componentClass = Class.forName(
                    "net.minecraft.network.chat.Component", false, cl);
            Class<?> renderableClass = Class.forName(
                    "net.minecraft.client.gui.components.Renderable", false, cl);

            Object caption = componentClass.getMethod("literal", String.class)
                    .invoke(null, "Nexus Loader");
            Object onPress = Proxy.newProxyInstance(cl, new Class<?>[]{onPressClass},
                    (proxy, method, args) -> {
                        NexusLogger.info("Nexus Loader button pressed (TitleScreen)");
                        return null;
                    });
            Object narration;
            try {
                narration = narrationClass.getField("DEFAULT_NARRATION").get(null);
            } catch (NoSuchFieldException noField) {
                narration = null;
            }
            Object button = buttonClass
                    .getConstructor(int.class, int.class, int.class, int.class,
                            componentClass, onPressClass, narrationClass)
                    .newInstance(4, 4, 120, 20, caption, onPress, narration);
            Method add = getClass().getMethod("addRenderableOnly", renderableClass);
            add.invoke(this, button);
            NexusLogger.info("F3 GUI: TitleScreen init() injected successfully. Nexus button added.");
        } catch (Throwable t) {
            NexusLogger.error("F3 GUI injection failed (TitleScreen)", t);
        }
    }
}
