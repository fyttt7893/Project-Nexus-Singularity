// SA-5.7（Round 5）：行为级实现——替换 v9.1 AUTO-GENERATED 桩（runNow/runDelayed/runAtFixedRate 返回 null）。
// 背景（SA-4.1 REQUEST #2）：CoreProtect 等 Folia 派发路径经 Server.getAsyncScheduler() 取本类，
// 以返回的 ScheduledTask 句柄判定任务态——返回 null 即 NPE/静默丢任务。
//
// 二进制兼容约束（javap 实证，见 progress/round_5_agent_7.md）：
//   CoreProtect net/coreprotect/thread/Scheduler 以描述符
//   runNow:(Lorg/bukkit/plugin/Plugin;Ljava/util/function/Consumer;)Lio/papermc/paper/threadedregions/scheduler/ScheduledTask;
//   调用本类——返回类型必须保持 ScheduledTask（Paper API 真实签名），不可改为 CompletableFuture（否则 NoSuchMethodError）。
//   CompletableFuture 任务态判定面由返回句柄的 completion() 承载（一次性任务执行完毕正常完成、取消→CancellationException）。
//
// 真实执行面（非空方法体）：
//   宿主在线（BukkitKernel 已 boot）→ 经 Bukkit.getServer().getScheduler()
//     （PendingAwareScheduler → NexusScheduler 泵，线程名 nexus-scheduler）复用既有调度线程池；
//   无宿主绑定（纯 JVM/自检）→ 树内 daemon 兜底池 nexus-async-scheduler，保证任务仍真实执行。
package io.papermc.paper.threadedregions.scheduler;

import nexus.runtime.BehaviorProbe;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

public class AsyncScheduler {

    private static final String API = "io.papermc.paper.threadedregions.scheduler.AsyncScheduler";

    /** 按插件登记活动任务句柄：cancelTasks(plugin) 需跨实例生效（Server.getAsyncScheduler()
     *  每次调用返回新实例，Paper 语义为按插件取消全部异步任务）。 */
    private static final ConcurrentHashMap<Plugin, Set<NexusAsyncScheduledTask>> TASKS =
            new ConcurrentHashMap<>();

    /** 无宿主 Server 绑定（纯 JVM/自检）时的兜底异步池；宿主在线时一律复用 NexusScheduler 泵。
     *  daemon 线程、不持插件引用（任务完成/取消即注销），不钉死隔离类加载器。 */
    private static volatile ScheduledExecutorService FALLBACK_POOL;

    private static final AtomicInteger SEQ = new AtomicInteger(1);

    public void cancelTasks(org.bukkit.plugin.Plugin p0) {
        BehaviorProbe.record(API + ".cancelTasks", "cancelTasks(org.bukkit.plugin.Plugin)");
        if (p0 == null) {
            return;
        }
        Set<NexusAsyncScheduledTask> tasks = TASKS.remove(p0);
        if (tasks == null) {
            return;
        }
        for (NexusAsyncScheduledTask task : tasks) {
            task.cancel();
        }
    }

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask runAtFixedRate(
            org.bukkit.plugin.Plugin p0,
            java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> p1,
            long p2, long p3, java.util.concurrent.TimeUnit p4) {
        BehaviorProbe.record(API + ".runAtFixedRate",
                "runAtFixedRate(org.bukkit.plugin.Plugin,java.util.function.Consumer,long,long,java.util.concurrent.TimeUnit)");
        return schedule(p0, p1, p2, p3, p4, true);
    }

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask runDelayed(
            org.bukkit.plugin.Plugin p0,
            java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> p1,
            long p2, java.util.concurrent.TimeUnit p3) {
        BehaviorProbe.record(API + ".runDelayed",
                "runDelayed(org.bukkit.plugin.Plugin,java.util.function.Consumer,long,java.util.concurrent.TimeUnit)");
        return schedule(p0, p1, p2, 0L, p3, false);
    }

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask runNow(
            org.bukkit.plugin.Plugin p0,
            java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> p1) {
        BehaviorProbe.record(API + ".runNow", "runNow(org.bukkit.plugin.Plugin,java.util.function.Consumer)");
        return schedule(p0, p1, 0L, 0L, TimeUnit.MILLISECONDS, false);
    }

    // ================= SA-5.7：调度核心 =================

    private static ScheduledTask schedule(Plugin plugin, java.util.function.Consumer<ScheduledTask> task,
            long delay, long period, TimeUnit unit, boolean repeating) {
        if (plugin == null) {
            throw new NullPointerException("plugin");
        }
        if (task == null) {
            throw new NullPointerException("task");
        }
        if (unit == null) {
            throw new NullPointerException("unit");
        }
        long delayMs = toMillis(delay, unit);
        long periodMs = repeating ? toMillis(period, unit) : 0L;
        if (repeating && periodMs <= 0L) {
            throw new IllegalArgumentException("period must be > 0");
        }

        NexusAsyncScheduledTask handle = new NexusAsyncScheduledTask(plugin, repeating);
        TASKS.computeIfAbsent(plugin, k -> ConcurrentHashMap.newKeySet()).add(handle);

        BukkitScheduler scheduler = bukkitSchedulerOrNull();
        if (scheduler != null) {
            try {
                dispatch(scheduler, handle, task, delayMs, periodMs, repeating);
                return handle;
            } catch (Throwable t) {
                BehaviorProbe.record(API + ".dispatch",
                        "bukkit scheduler dispatch failed: " + t.getClass().getSimpleName()
                        + " - falling back to internal async pool");
            }
        }
        dispatch(null, handle, task, delayMs, periodMs, repeating);
        return handle;
    }

    /** 宿主调度面（BukkitKernel 在线时 = PendingAwareScheduler → NexusScheduler 泵）；未绑定返回 null。 */
    private static BukkitScheduler bukkitSchedulerOrNull() {
        try {
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            return server == null ? null : server.getScheduler();
        } catch (Throwable t) {
            return null;
        }
    }

    private static void dispatch(BukkitScheduler scheduler, NexusAsyncScheduledTask handle,
            java.util.function.Consumer<ScheduledTask> task, long delayMs, long periodMs, boolean repeating) {
        if (repeating) {
            submit(scheduler, handle, new RepeatingBody(scheduler, handle, task, periodMs), delayMs);
        } else {
            submit(scheduler, handle, oneShotBody(handle, task), delayMs);
        }
    }

    /** 经宿主调度面（NexusScheduler 泵）或兜底池投递下一轮执行。 */
    private static void submit(BukkitScheduler scheduler, NexusAsyncScheduledTask handle,
            Runnable body, long delayMs) {
        if (scheduler != null) {
            handle.bukkitTask = delayMs <= 0L
                    ? scheduler.runTaskAsynchronously(handle.owner, body)
                    : scheduler.runTaskLaterAsynchronously(handle.owner, body, toTicks(delayMs));
        } else {
            handle.fallbackFuture = fallbackPool().schedule(body, delayMs, TimeUnit.MILLISECONDS);
        }
    }

    /** 一次性任务体：执行→FINISHED→completion 正常完成→注销。 */
    private static Runnable oneShotBody(NexusAsyncScheduledTask handle,
            java.util.function.Consumer<ScheduledTask> task) {
        return () -> {
            if (handle.cancelled) {
                return;
            }
            handle.running = true;
            try {
                task.accept(handle);
            } catch (Throwable t) {
                warn(handle, t);
            } finally {
                handle.running = false;
                handle.finished = true;
                handle.completion.complete(null);
                unregister(handle);
            }
        };
    }

    /** 周期任务体：fixed-rate 语义（按起始时刻对齐，落后即刻补跑），每轮经同一调度面续排。 */
    private static final class RepeatingBody implements Runnable {
        private final BukkitScheduler scheduler;
        private final NexusAsyncScheduledTask handle;
        private final java.util.function.Consumer<ScheduledTask> task;
        private final long periodMs;
        private long nextRunAtMs;

        RepeatingBody(BukkitScheduler scheduler, NexusAsyncScheduledTask handle,
                java.util.function.Consumer<ScheduledTask> task, long periodMs) {
            this.scheduler = scheduler;
            this.handle = handle;
            this.task = task;
            this.periodMs = periodMs;
        }

        @Override
        public void run() {
            if (handle.cancelled) {
                return;
            }
            long startedAt = System.currentTimeMillis();
            if (nextRunAtMs == 0L) {
                nextRunAtMs = startedAt;
            }
            handle.running = true;
            try {
                task.accept(handle);
            } catch (Throwable t) {
                warn(handle, t);
            } finally {
                handle.running = false;
            }
            if (handle.cancelled) {
                return;
            }
            nextRunAtMs += periodMs;
            long delayMs = Math.max(0L, nextRunAtMs - System.currentTimeMillis());
            try {
                submit(scheduler, handle, this, delayMs);
            } catch (Throwable t) {
                warn(handle, t); // 续排失败：停止周期（句柄仍可查询/取消），日志可见
            }
        }
    }

    // ================= SA-5.7：工具 =================

    private static void unregister(NexusAsyncScheduledTask handle) {
        TASKS.computeIfPresent(handle.owner, (k, set) -> {
            set.remove(handle);
            return set.isEmpty() ? null : set;
        });
    }

    private static void warn(NexusAsyncScheduledTask handle, Throwable t) {
        java.util.logging.Logger.getLogger("Minecraft").warning(
                "Async task #" + handle.nexusId + " of " + handle.owner.getName() + " failed: " + t);
    }

    /** ms→ticks 向上取整（1 tick = 50ms；绝不早于请求时刻执行，溢出饱和）。 */
    private static long toTicks(long millis) {
        if (millis <= 0L) {
            return 0L;
        }
        long capped = millis > Long.MAX_VALUE - 49L ? Long.MAX_VALUE : millis + 49L;
        return Math.min(capped / 50L, Long.MAX_VALUE / 50L);
    }

    private static long toMillis(long value, TimeUnit unit) {
        if (value <= 0L) {
            return 0L;
        }
        long ms = unit.toMillis(value);
        return ms > 0L ? ms : Long.MAX_VALUE; // 溢出保护：饱和按极长延迟处理
    }

    private static ScheduledExecutorService fallbackPool() {
        ScheduledExecutorService pool = FALLBACK_POOL;
        if (pool == null) {
            synchronized (AsyncScheduler.class) {
                pool = FALLBACK_POOL;
                if (pool == null) {
                    pool = Executors.newScheduledThreadPool(2, r -> {
                        Thread t = new Thread(r, "nexus-async-scheduler");
                        t.setDaemon(true);
                        return t;
                    });
                    FALLBACK_POOL = pool;
                }
            }
        }
        return pool;
    }

    // ================= SA-5.7：真实任务句柄（状态机 + CompletableFuture 视图） =================

    /**
     * 真实异步任务句柄：状态机 IDLE→RUNNING→FINISHED / CANCELLED*，取消返回值按 Paper
     * {@code CancelledState} 契约（一次性：运行中取消=RUNNING（不可打断，跑完为止）、未起跑=CANCELLED_BY_CALLER、
     * 已执行完=ALREADY_EXECUTED；周期任务= NEXT_RUNS_CANCELLED / NEXT_RUNS_CANCELLED_ALREADY）。
     *
     * <p>{@link #completion()} 提供 CompletableFuture 任务态判定面（SA-5.7 补充，不改 Paper 二进制签名）：
     * 一次性任务执行完毕→正常完成（null）；取消→{@link java.util.concurrent.CancellationException}；
     * 周期任务保持未完成直至取消。</p>
     */
    public static final class NexusAsyncScheduledTask extends ScheduledTask {

        private final Plugin owner;
        private final boolean repeating;
        private final int nexusId = SEQ.incrementAndGet();
        private final CompletableFuture<Void> completion = new CompletableFuture<>();
        private volatile BukkitTask bukkitTask;
        private volatile ScheduledFuture<?> fallbackFuture;
        private volatile boolean cancelled;
        private volatile boolean running;
        private volatile boolean finished;

        NexusAsyncScheduledTask(Plugin owner, boolean repeating) {
            this.owner = owner;
            this.repeating = repeating;
        }

        /** CompletableFuture 视图：一次性执行完毕正常完成；取消→CancellationException；周期任务直至取消。 */
        public CompletableFuture<Void> completion() {
            return completion;
        }

        @Override
        public io.papermc.paper.threadedregions.scheduler.ScheduledTask$CancelledState cancel() {
            BehaviorProbe.record("io.papermc.paper.threadedregions.scheduler.ScheduledTask.cancel", "cancel()");
            if (finished) {
                return ScheduledTask$CancelledState.ALREADY_EXECUTED;
            }
            boolean wasRunning = running;
            if (cancelled) {
                return repeating
                        ? ScheduledTask$CancelledState.NEXT_RUNS_CANCELLED_ALREADY
                        : ScheduledTask$CancelledState.CANCELLED_ALREADY;
            }
            cancelled = true;
            BukkitTask bt = bukkitTask;
            if (bt != null) {
                bt.cancel();
            }
            ScheduledFuture<?> ff = fallbackFuture;
            if (ff != null) {
                ff.cancel(false);
            }
            completion.cancel(false); // CompletableFuture 取消语义：CancellationException
            unregister(this);
            if (repeating) {
                return ScheduledTask$CancelledState.NEXT_RUNS_CANCELLED;
            }
            return wasRunning
                    ? ScheduledTask$CancelledState.RUNNING // 运行中的一次性任务不可打断：按 Paper 契约返回 RUNNING
                    : ScheduledTask$CancelledState.CANCELLED_BY_CALLER;
        }

        @Override
        public io.papermc.paper.threadedregions.scheduler.ScheduledTask$ExecutionState getExecutionState() {
            BehaviorProbe.record("io.papermc.paper.threadedregions.scheduler.ScheduledTask.getExecutionState",
                    "getExecutionState()");
            if (finished) {
                return ScheduledTask$ExecutionState.FINISHED;
            }
            if (cancelled) {
                return running
                        ? ScheduledTask$ExecutionState.CANCELLED_RUNNING
                        : ScheduledTask$ExecutionState.CANCELLED;
            }
            return running ? ScheduledTask$ExecutionState.RUNNING : ScheduledTask$ExecutionState.IDLE;
        }

        @Override
        public Plugin getOwningPlugin() {
            BehaviorProbe.record("io.papermc.paper.threadedregions.scheduler.ScheduledTask.getOwningPlugin",
                    "getOwningPlugin()");
            return owner;
        }

        @Override
        public boolean isCancelled() {
            BehaviorProbe.record("io.papermc.paper.threadedregions.scheduler.ScheduledTask.isCancelled",
                    "isCancelled()");
            return cancelled;
        }

        @Override
        public boolean isRepeatingTask() {
            BehaviorProbe.record("io.papermc.paper.threadedregions.scheduler.ScheduledTask.isRepeatingTask",
                    "isRepeatingTask()");
            return repeating;
        }
    }
}
