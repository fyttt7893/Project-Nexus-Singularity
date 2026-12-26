package nexus.bukkit;

/** 入口诊断串（完整异常链，不掩盖）。 */
final class EntrypointDiagnostics {

    private EntrypointDiagnostics() {
    }

    static String diagnose(Throwable t) {
        if (t == null) {
            return "unknown";
        }
        // 热修复 #22（Round 5：servercore 的根因在 ServiceLoader 深链第 5+ 层被截断）：
        // 深度上限 6 -> 14，根因帧数 4 -> 6，末层消息上限 160 -> 240。
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 14) {
            if (sb.length() > 0) {
                sb.append(" <- ");
            }
            String msg = String.valueOf(cur.getMessage());
            int nl = msg.indexOf('\n');
            if (nl >= 0) {
                msg = msg.substring(0, nl);
            }
            int cap = depth >= 4 ? 240 : 160; // 越深越可能是根因，保留越多
            if (msg.length() > cap) {
                msg = msg.substring(0, cap);
            }
            sb.append(cur.getClass().getSimpleName()).append(": ").append(msg);
            StackTraceElement[] frames = cur.getStackTrace();
            int frameCap = depth >= 4 ? 6 : 4;
            for (int i = 0; i < Math.min(frameCap, frames.length); i++) {
                sb.append(" | ").append(frames[i]);
            }
            cur = cur.getCause();
            depth++;
        }
        return sb.toString();
    }
}
