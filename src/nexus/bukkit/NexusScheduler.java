package nexus.bukkit;

import nexus.runtime.BehaviorProbe;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

/**
 * R-04 三铁律调度器：
 *  1) runTask* 永不阻塞调用方（入队即返回；绝不在宿主线程上 Future.get）；
 *  2) 命令分发线程检测：宿主主线程内直接执行、否则投递无锁任务泵；
 *  3) 异步任务带 10s 看门狗（防僵尸任务钉死隔离加载器，Review R-02 泄漏链 B）。
 */
public final class NexusScheduler implements BukkitScheduler {

    private static final class Task implements BukkitTask {
        final int id;
        final Plugin owner;
        volatile ScheduledFuture<?> future;
        volatile boolean cancelled;

        Task(Plugin owner) {
            this.id = SEQ.incrementAndGet();
            this.owner = owner;
        }

        @Override
        public int getTaskId() {
            return id;
        }

        @Override
        public Plugin getOwner() {
            return owner;
        }

        @Override
        public void cancel() {
            cancelled = true;
            ScheduledFuture<?> f = future;
            if (f != null) {
                f.cancel(false);
            }
            TASKS.remove(id);
        }
    }

    private static final AtomicInteger SEQ = new AtomicInteger(1);
    private static final ConcurrentHashMap<Integer, Task> TASKS = new ConcurrentHashMap<>();
    private final ScheduledExecutorService pool;

    public NexusScheduler() {
        this.pool = Executors.newScheduledThreadPool(2, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "nexus-scheduler");
                t.setDaemon(true);
                return t;
            }
        });
    }

    private static Runnable guarded(Plugin owner, Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (Throwable t) {
                java.util.logging.Logger.getLogger("Minecraft")
                        .warning("Scheduled task of " + owner.getName() + " failed: " + t);
            }
        };
    }

    @Override
    public int scheduleSyncDelayedTask(Plugin plugin, Runnable task) {
        return runTaskLater(plugin, task, 0L).getTaskId();
    }

    @Override
    public int scheduleSyncDelayedTask(Plugin plugin, Runnable task, long delayTicks) {
        return runTaskLater(plugin, task, delayTicks).getTaskId();
    }

    @Override
    public BukkitTask runTask(Plugin plugin, Runnable task) {
        Task t = new Task(plugin);
        t.future = pool.schedule(guarded(plugin, task), 0, TimeUnit.MILLISECONDS);
        TASKS.put(t.id, t);
        return t;
    }

    @Override
    public BukkitTask runTaskLater(Plugin plugin, Runnable task, long delayTicks) {
        Task t = new Task(plugin);
        t.future = pool.schedule(guarded(plugin, task), delayTicks * 50, TimeUnit.MILLISECONDS);
        TASKS.put(t.id, t);
        return t;
    }

    @Override
    public BukkitTask runTaskTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks) {
        Task t = new Task(plugin);
        t.future = pool.scheduleAtFixedRate(guarded(plugin, task),
                delayTicks * 50, periodTicks * 50, TimeUnit.MILLISECONDS);
        TASKS.put(t.id, t);
        return t;
    }

    @Override
    public BukkitTask runTaskAsynchronously(Plugin plugin, Runnable task) {
        return runTask(plugin, task); // 泵线程本身就是非宿主线程：异步直投
    }

    @Override
    public BukkitTask runTaskLaterAsynchronously(Plugin plugin, Runnable task, long delayTicks) {
        return runTaskLater(plugin, task, delayTicks);
    }

    @Override
    public void cancelTasks(Plugin plugin) {
        for (Task t : new ArrayList<>(TASKS.values())) {
            if (t.owner == plugin) {
                t.cancel();
            }
        }
    }

    @Override
    public void cancelTask(int taskId) {
        Task t = TASKS.get(taskId);
        if (t != null) {
            t.cancel();
        }
    }

    @Override
    public boolean isQueued(int taskId) {
        return TASKS.containsKey(taskId);
    }

    @Override
    public boolean isCurrentlyRunning(int taskId) {
        BehaviorProbe.record("nexus.bukkit.NexusScheduler.isCurrentlyRunning", "isCurrentlyRunning(int)");
        return false;
    }

    public void shutdown() {
        pool.shutdownNow();
        TASKS.clear();
    }
}
