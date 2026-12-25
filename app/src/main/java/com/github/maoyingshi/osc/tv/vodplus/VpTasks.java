package com.github.maoyingshi.osc.tv.vodplus;

import android.net.ConnectivityManager;
import android.net.Network;

import com.fongmi.vodplus.module.ModuleTasks;
import com.github.maoyingshi.osc.tv.App;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * SDK 12 ModuleTasks：所有模块共用惰性调度池，每启用周期单独跟踪任务与
 * 网络订阅，停用/卸载/换版即失效。移植自 vodplus-host-integration
 * porting/ModuleTaskScope + ModuleNetworks，按本宿主类型适配。
 */
final class VpTasks implements ModuleTasks {

    private static final class Pool {
        static final ScheduledThreadPoolExecutor INSTANCE = new ScheduledThreadPoolExecutor(3, action -> {
            Thread thread = new Thread(action, "VodPlus-Task");
            thread.setContextClassLoader(VpTasks.class.getClassLoader());
            return thread;
        });
        static {
            INSTANCE.setRemoveOnCancelPolicy(true);
            INSTANCE.setKeepAliveTime(30, TimeUnit.SECONDS);
            INSTANCE.allowCoreThreadTimeOut(true);
        }
    }

    private final BooleanSupplier current;
    private final ClassLoader loader;
    private final Consumer<Throwable> report;
    private final Set<Job> jobs = new HashSet<>();
    private final Semaphore permits = new Semaphore(2);
    private volatile boolean active = true;

    VpTasks(BooleanSupplier current, ClassLoader loader, Consumer<Throwable> report) {
        this.current = current;
        this.loader = loader;
        this.report = report;
    }

    @Override public boolean isActive() { return active && current.getAsBoolean(); }

    @Override public Handle schedule(Runnable action, long delay, TimeUnit unit) {
        return submit(action, unit.toNanos(delay), 0);
    }

    @Override public Handle scheduleAtFixedRate(Runnable action, long delay, long period, TimeUnit unit) {
        if (period <= 0) throw new IllegalArgumentException("周期必须大于零");
        return submit(action, unit.toNanos(delay), unit.toNanos(period));
    }

    private synchronized Job submit(Runnable action, long delay, long period) {
        if (!isActive()) throw new RejectedExecutionException("模块已停用");
        if (jobs.size() >= 128) throw new RejectedExecutionException("模块任务过多");
        Job job = new Job(Objects.requireNonNull(action), period);
        jobs.add(job);
        job.next = System.nanoTime() + Math.max(0, delay);
        job.plan(delay);
        return job;
    }

    @Override public synchronized Handle onNetworkChanged(Consumer<Boolean> listener) {
        if (!isActive()) throw new RejectedExecutionException("模块已停用");
        Objects.requireNonNull(listener);
        if (jobs.size() >= 127) throw new RejectedExecutionException("模块订阅过多");
        Job subscription = new Job(() -> {}, 0);
        subscription.network = Networks.listen(available -> {
            try {
                execute(() -> { if (!subscription.cancelled) listener.accept(available); });
            } catch (RejectedExecutionException ignored) {}
        });
        jobs.add(subscription);
        return subscription;
    }

    @Override public synchronized void cancelAll() {
        for (Job job : new ArrayList<>(jobs)) job.cancel();
    }

    synchronized void close() { active = false; cancelAll(); }

    private final class Job implements Handle, Runnable {
        final Runnable action;
        final long period;
        volatile boolean cancelled;
        long next;
        Handle network;
        ScheduledFuture<?> future;
        Thread executing;

        Job(Runnable action, long period) { this.action = action; this.period = period; }

        void plan(long delay) { future = Pool.INSTANCE.schedule(this, delay, TimeUnit.NANOSECONDS); }

        @Override public void run() {
            synchronized (VpTasks.this) {
                if (cancelled || !isActive()) { jobs.remove(this); return; }
                if (!permits.tryAcquire()) { plan(TimeUnit.MILLISECONDS.toNanos(100)); return; }
                executing = Thread.currentThread();
            }
            ClassLoader previous = executing.getContextClassLoader();
            try {
                if (loader != null) executing.setContextClassLoader(loader);
                if (isActive() && !cancelled) action.run();
            } catch (RuntimeException | LinkageError | AssertionError error) {
                report.accept(error);
            } finally {
                executing.setContextClassLoader(previous);
                permits.release();
                synchronized (VpTasks.this) {
                    executing = null;
                    if (period > 0 && isActive() && !cancelled) {
                        long now = System.nanoTime();
                        next += period;
                        if (next <= now) next += ((now - next) / period + 1) * period;
                        plan(next - now);
                    } else jobs.remove(this);
                }
            }
        }

        @Override public void cancel() {
            synchronized (VpTasks.this) {
                if (cancelled) return;
                cancelled = true;
                jobs.remove(this);
                if (future != null) future.cancel(executing != Thread.currentThread());
                if (network != null) network.cancel();
            }
        }
    }

    /** 只有存在订阅时才注册一个默认网络回调，最后一个订阅释放即注销。 */
    static final class Networks {
        private static final Set<Consumer<Boolean>> listeners = new LinkedHashSet<>();
        private static ConnectivityManager.NetworkCallback callback;
        private static Network last;

        static Handle listen(Consumer<Boolean> listener) {
            ConnectivityManager manager = App.get().getSystemService(ConnectivityManager.class);
            boolean initial;
            synchronized (listeners) {
                if (callback == null) {
                    ConnectivityManager.NetworkCallback next = new ConnectivityManager.NetworkCallback() {
                        @Override public void onAvailable(Network network) { publish(this, manager); }
                        @Override public void onLost(Network network) { publish(this, manager); }
                    };
                    last = manager.getActiveNetwork();
                    manager.registerDefaultNetworkCallback(next);
                    callback = next;
                }
                listeners.add(listener);
                initial = last != null;
            }
            listener.accept(initial);
            return () -> {
                synchronized (listeners) {
                    if (!listeners.remove(listener) || !listeners.isEmpty()) return;
                    ConnectivityManager.NetworkCallback previous = callback;
                    callback = null;
                    last = null;
                    try { manager.unregisterNetworkCallback(previous); }
                    catch (IllegalArgumentException ignored) {}
                }
            };
        }

        private static void publish(ConnectivityManager.NetworkCallback sender, ConnectivityManager manager) {
            List<Consumer<Boolean>> copy;
            Network active = manager.getActiveNetwork();
            synchronized (listeners) {
                if (callback != sender || Objects.equals(last, active)) return;
                last = active;
                copy = new ArrayList<>(listeners);
            }
            for (Consumer<Boolean> listener : copy) listener.accept(active != null);
        }
    }
}
