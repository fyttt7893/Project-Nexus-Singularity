import nexus.bukkit.BukkitKernel;

public class Probe {
    public static void main(String[] args) throws Exception {
        BukkitKernel.boot();
        System.out.println("bukkitVersion=" + org.bukkit.Bukkit.getBukkitVersion());
        System.out.println("name=" + org.bukkit.Bukkit.getName());
        try {
            Class<?> vu = Class.forName("com.earth2me.essentials.utils.VersionUtil");
            Object v = vu.getMethod("getServerBukkitVersion").invoke(null);
            System.out.println("OK parsed=" + v);
        } catch (Throwable t) {
            Throwable c = t;
            int d = 0;
            while (c != null && d++ < 8) {
                System.out.println("CHAIN[" + d + "] " + c);
                for (StackTraceElement f : c.getStackTrace()) {
                    System.out.println("      at " + f);
                }
                c = c.getCause();
            }
        }
    }
}
