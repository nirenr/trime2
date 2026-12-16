package com.osfans.trime.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Rime 的启停、同步调用和异步任务共用一个工作队列。
 * 保留原有 API，避免 submit() 绕过引擎生命周期。
 * Adapted from fcitx5-android/FcitxDispatcher.kt.
 */
public final class RimeDispatcher {
    private static final long JOB_WAITING_LIMIT = 2000L; // ms

    public interface RimeController {
        void nativeStartup();
        void nativeFinalize();
    }

    public static final class WrappedRunnable implements Runnable {
        private final Runnable runnable;
        private final String name;
        private volatile boolean started = false;

        public WrappedRunnable(Runnable runnable, String name) {
            this.runnable = runnable;
            this.name = name;
        }

        public WrappedRunnable(Runnable runnable) {
            this(runnable, null);
        }

        public boolean isStarted() {
            return started;
        }

        @Override
        public void run() {
            started = true;
            runnable.run();
        }

        @Override
        public String toString() {
            return "WrappedRunnable[" + (name != null ? name : String.valueOf(hashCode())) + "]";
        }

        public static final WrappedRunnable EMPTY = new WrappedRunnable(() -> {}, "Empty");

        // Simple Getter for the underlying Runnable (useful for 'stop()' return value)
        public Runnable getUnderlyingRunnable() {
            return runnable;
        }
    }

    private final RimeController controller;
    private final ExecutorService executor;
    private final LinkedBlockingQueue<WrappedRunnable> queue = new LinkedBlockingQueue<>();
    private final Object lifecycleLock = new Object();
    private final CountDownLatch terminated = new CountDownLatch(1);
    private volatile Thread worker;
    private boolean started;
    private volatile boolean stopping;

    public RimeDispatcher(RimeController controller) {
        this.controller = controller;
        executor = Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "rime-main"));
    }

    public void start() {
        synchronized (lifecycleLock) {
            if (started || stopping) return;
            started = true;
            executor.execute(this::runLoop);
        }
    }

    private void runLoop() {
        worker = Thread.currentThread();
        try {
            controller.nativeStartup();
            while (!stopping) {
                WrappedRunnable task = queue.take();
                if (task == WrappedRunnable.EMPTY) break;
                task.run();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            // 即使启动或异步任务抛出异常，也由同一个工作线程负责销毁引擎。
            synchronized (lifecycleLock) {
                stopping = true;
                cancelPending();
            }
            try {
                controller.nativeFinalize();
            } finally {
                executor.shutdown();
                terminated.countDown();
            }
        }
    }

    boolean isWorkerThread() {
        return Thread.currentThread() == worker;
    }

    private boolean enqueue(WrappedRunnable task) {
        synchronized (lifecycleLock) {
            if (!started || stopping) return false;
            queue.offer(task);
            return true;
        }
    }

    public <T> T submit(Callable<T> block) {
        return submit(block, () -> false);
    }

    <T> T submit(Callable<T> block, java.util.function.BooleanSupplier handoverInProgress) {
        // 工作线程内的嵌套调用不能提交给自己再等待。
        if (isWorkerThread()) {
            if (stopping) return null;
            try {
                return block.call();
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }
        FutureTask<T> task = new FutureTask<>(block);
        WrappedRunnable wrapped = new WrappedRunnable(task);
        if (!enqueue(wrapped)) return null;
        try {
            return task.get(JOB_WAITING_LIMIT, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // A validated workspace may still be opening a large model. Replay queued
            // input on the new session (or the restored session if activation fails).
            if (handoverInProgress.getAsBoolean()) return awaitCompletion(task);
            // 只取消仍在队列里的任务；已进入 JNI 的任务不能强行中断。
            if (queue.remove(wrapped)) {
                task.cancel(false);
                return null;
            }
            return awaitCompletion(task);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (queue.remove(wrapped)) {
                task.cancel(false);
                return null;
            }
            return awaitCompletion(task);
        } catch (CancellationException e) {
            return null;
        } catch (ExecutionException e) {
            e.getCause().printStackTrace();
            return null;
        }
    }

    // 已经开始的操作必须等到真实结果，避免返回失败后又迟到上屏。
    private static <T> T awaitCompletion(Future<T> task) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return task.get();
                } catch (InterruptedException e) {
                    interrupted = true;
                } catch (CancellationException e) {
                    return null;
                } catch (ExecutionException e) {
                    e.getCause().printStackTrace();
                    return null;
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    boolean tryDispatch(Runnable block) {
        return enqueue(new WrappedRunnable(block));
    }

    public void dispatch(Runnable block) {
        if (!tryDispatch(block))
            throw new IllegalStateException("Dispatcher is not in running state!");
    }

    // 仅在持有 lifecycleLock 时调用；撤销 FutureTask 以唤醒正在等待的调用者。
    private List<Runnable> cancelPending() {
        List<WrappedRunnable> pending = new ArrayList<>();
        queue.drainTo(pending);
        List<Runnable> result = new ArrayList<>(pending.size());
        for (WrappedRunnable wrapped : pending) {
            if (wrapped == WrappedRunnable.EMPTY) continue;
            Runnable task = wrapped.getUnderlyingRunnable();
            if (task instanceof Future<?>) ((Future<?>) task).cancel(false);
            result.add(task);
        }
        return result;
    }

    public List<Runnable> stop() {
        List<Runnable> pending = new ArrayList<>();
        synchronized (lifecycleLock) {
            if (!stopping) {
                stopping = true;
                pending = cancelPending();
                if (started) {
                    queue.offer(WrappedRunnable.EMPTY);
                } else {
                    executor.shutdown();
                    terminated.countDown();
                }
            }
        }
        // 不持锁等待，也不等待工作线程自己；当前 Native 操作结束后才允许销毁。
        if (!isWorkerThread()) {
            boolean interrupted = false;
            try {
                while (true) {
                    try {
                        terminated.await();
                        break;
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            } finally {
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
        return pending;
    }
}
