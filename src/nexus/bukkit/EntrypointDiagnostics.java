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
            // R8-14：消息先剥前导空白/换行、再选首条有实义的行——WorldEdit 版本 ISE
            // 消息形如 "\n******\n** This Minecraft version (%s) ...\n******"，
            // 原实现首行截断后显示为空串（"IllegalStateException: " 空消息假象，
            // R02 worldedit×2 家族定位因此绕路）；banner 行（纯符号）跳过；
            // 全为符号行时保底取首个非空行。单行输出契约保持
            // （NEXUS-MOD 行不能内嵌换行）。
            String raw = String.valueOf(cur.getMessage()).stripLeading();
            String msg = raw;
            String fallback = null;
            for (String line : raw.split("\n")) {
                String ln = line.strip();
                if (ln.isEmpty()) {
                    continue;
                }
                if (fallback == null) {
                    fallback = ln;
                }
                if (!ln.replaceAll("[^\\p{Alnum}]", "").isEmpty()) {
                    msg = ln;
                    break;
                }
            }
            if (fallback != null && msg == raw) {
                msg = fallback;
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
