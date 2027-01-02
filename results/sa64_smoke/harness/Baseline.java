import nexus.bukkit.BukkitKernel;

/** SA-6.4 基线对照：旧 dist（未含本轮修复）下的 Bukkit 版本串与 EssentialsX 解析结果。 */
public class Baseline {
    public static void main(String[] args) throws Exception {
        BukkitKernel.boot();
        System.out.println("bukkitVersion=" + org.bukkit.Bukkit.getBukkitVersion());
        try {
            Class<?> vu = Class.forName("com.earth2me.essentials.utils.VersionUtil");
            System.out.println("OK parsed=" + vu.getMethod("getServerBukkitVersion").invoke(null));
        } catch (Throwable t) {
            Throwable c = t;
            while (c.getCause() != null) {
                c = c.getCause();
            }
            System.out.println("BASELINE-FAIL " + t + " <- " + c);
        }
    }
}
