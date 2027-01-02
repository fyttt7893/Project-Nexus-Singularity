package smoke;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * SA-6.4 fixture：复刻 EssentialsX handleCrash 形态——onEnable 首发异常被插件自己吞掉
 * （只写进自己的 logger），随后 setEnabled(false) 触发 onDisable 抛次生 NPE。
 * 第二条日志故意带 NSME 形态文本（"Class X does not have member field 'T n'"），
 * 用于断言回捞的日志行被净化、不会污染 NsmeBridgeRegistry.parse。
 */
public class MaskingPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        try {
            throw new IllegalStateException("primary-cause-marker");
        } catch (Throwable t) {
            // Essentials.handleCrash 同构：只 log + setEnabled(false)，不重抛
            getLogger().severe("swallowed-primary: " + t);
            getLogger().severe("shape probe: java.lang.NoSuchFieldError: Class net.minecraft.Foo"
                    + " does not have member field 'java.lang.String MAGIC'");
            setEnabled(false);
        }
    }

    @Override
    public void onDisable() {
        // Essentials.onDisable:561 同构：provider 字段未赋值 → NPE
        throw new NullPointerException("secondary-in-onDisable-marker");
    }
}
