package nexus.mixin.client;

import nexus.hooks.NexusHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;

/**
 * V9.2 F3 GUI：TitleScreen init() TAIL 注入（mojmap 目标版，桩宿主/未混淆客户端）。
 *
 * <p>R2-1 任务 A（路由核验修复）：注入处理器此前内联反射创建按钮（且使用
 * {@code java.lang.reflect.Proxy}——V9.3 起在已签名宿主 Button 包上会触发
 * SecurityException，TitleScreenHook 已改为 ASM 生成实现类）。现与 V* 混淆版
 * （MixinTitleScreen_V1_16_5..V24W06A）行为等价：统一路由
 * {@link TitleScreenHook#onInit(Object)}——双路径（混淆映射完整走 obf 名，
 * 缺失/不可见回退 mojmap 规范名）按钮注入，两条成功路径都打
 * {@code [NEXUS-GUI-PROOF]} 特征日志。</p>
 *
 * <p>V9.7 红线 4（IRemapper 运行时重映射主路径）：本 mixin 保持 mojmap 目标名，
 * 由 {@code nexus.mixin.MixinSupport} 在混淆宿主上以 {@code mixin.env.remapRefMap=true}
 * + refmap JSON（{@code nexus-title-mojmap.refmap.json}）激活 Mixin 的
 * {@code RemappingReferenceMapper}——PREPARE 期 {@code DeclaredTarget.of(String)}
 * → {@code MixinConfig.remapClassName} → {@code RemapperChain} →
 * {@link nexus.translate.NexusIRemapper#map}（TitleScreen→fof）与
 * {@code mapMethodName}（init→aT_），目标与方法名双重重映射后再织入。
 * 日志证据行：{@code [NEXUS] Mixin applied to fof}。</p>
 *
 * <p>实现约束（真实宿主 + 桩宿主双兼容）：</p>
 * <ul>
 *   <li>{@code targets} 字符串形式：PREPARE 期不加载 MC 类，避免混淆宿主解析失败
 *       （本 mixin 由 title-mojmap 分片注册；混淆宿主上目标名经 IRemapper 链解析）。</li>
 *   <li>零编译期 MC 类引用：TitleScreenHook 为 nexus.gui 内核域类，按钮/组件/
 *       回调全部经其反射字符串按名解析（split-kernel-api 审计安全）。</li>
 *   <li>不 {@code extends Screen}：Mixin 0.8.7 不搜索父类 @Inject 目标，且
 *       父类方法 @Shadow 会污染整个 transformer 会话；按钮经 TitleScreenHook
 *       反射调用宿主 {@code addRenderableOnly(Renderable)}。</li>
 *   <li>{@code init()V} 完整描述符：Screen 存在三个 init 重载。</li>
 *   <li>证据时序：[NEXUS-GUI-PROOF] 在按钮添加成功后由 TitleScreenHook 打印，
 *       标记出现即代表注入路径真正执行。</li>
 * </ul>
 */
@Mixin(targets = "net.minecraft.client.gui.screens.TitleScreen", remap = true)
public abstract class MixinTitleScreen {

    @Inject(method = "init()V", at = @At("TAIL"), remap = true)
    private void nexus$onInit(CallbackInfo ci) {
        // R2-1 任务 A：与 V* 混淆版等价路由（mojmap/obf 宿主行为一致，
        // [NEXUS-GUI-PROOF] 特征日志统一由 TitleScreenHook 双路径输出）
        NexusHooks.onTitleScreenInit(this);
    }
}
