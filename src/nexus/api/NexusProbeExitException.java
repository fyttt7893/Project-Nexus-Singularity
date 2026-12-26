package nexus.api;

/**
 * ExitGuard 抛出的受控异常：隔离舱内 Mod 试图调用 System.exit / Runtime.exit / Runtime.halt
 * 时，其调用点已被 ASM 重写为本异常。位于 nexus.api 包（父加载器共享包前缀），
 * 保证跨类加载器类型一致。
 */
public final class NexusProbeExitException extends RuntimeException {

    private final int blockedStatus;

    public NexusProbeExitException(int status, String who) {
        super("isolated mod attempted JVM exit(" + status + ") from " + who
                + " — blocked by Nexus ExitGuard (host survives)");
        this.blockedStatus = status;
    }

    public int blockedStatus() {
        return blockedStatus;
    }
}
