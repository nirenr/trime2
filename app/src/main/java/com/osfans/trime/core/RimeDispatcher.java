package com.osfans.trime.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One process-wide execution domain for the native engine, with one-shot instance ownership.
 * The lock protects admission and queue order only; engine code and waits never hold it.
 */
public final class RimeDispatcher {
    private static final long JOB_WAITING_LIMIT = 2000L;
    private static final Object ENGINE_LOCK = new Object();
    private static final ThreadLocal<RimeDispatcher> CURRENT = new ThreadLocal<>();
    private static volatile Thread engineThread;
    private static final ThreadPoolExecutor ENGINE = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), runnable -> {
                Thread thread = new Thread(runnable, "rime-main");
                thread.setDaemon(true);
                engineThread = thread;
                return thread;
            });

    // A successor may reserve the engine only after its predecessor queued finalization.
    // Guarded by ENGINE_LOCK, as are all instance lifecycle fields below.
    private static RimeDispatcher scheduledOwner;
    private enum State { NEW, STARTING, RUNNING, STOPPING, STOPPED }

    private final RimeController controller;
    private final Set<Job<?>> pending = new LinkedHashSet<>();
    private final CountDownLatch stopped = new CountDownLatch(1);
    private State state = State.NEW;

    public interface RimeController {
        void nativeStartup();
        void nativeFinalize();
    }

    /** Kept for callers that use the original diagnostic wrapper. */
    public static final class WrappedRunnable implements Runnable {
        private final Runnable runnable;
        private final String name;
        private volatile boolean started;

        public WrappedRunnable(Runnable runnable, String name) {
            this.runnable = Objects.requireNonNull(runnable);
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

        public Runnable getUnderlyingRunnable() {
            return runnable;
        }
    }

    public RimeDispatcher(RimeController controller) {
        this.controller = Objects.requireNonNull(controller);
    }

    /** Start once. Requests admitted after this call queue behind startup. */
    public void start() {
        synchronized (ENGINE_LOCK) {
            if (state == State.STARTING || state == State.RUNNING) return;
            if (state != State.NEW) throw new IllegalStateException("Dispatcher is closed");
            if (scheduledOwner != null && scheduledOwner.state != State.STOPPING) {
                throw new IllegalStateException("Another dispatcher owns the native engine");
            }
            state = State.STARTING;
            scheduledOwner = this;
            ENGINE.execute(this::runStartup);
        }
    }

    /** True only while this instance is executing on the shared engine thread. */
    public boolean isOwnerThread() {
        return CURRENT.get() == this;
    }

    /**
     * Run in the engine domain. Reentrant owner calls run inline rather than waiting on themselves.
     * A timeout cancels queued work, not a native call that has already begun; that call still
     * finishes before finalization. Interrupted callers retain their interrupt status.
     */
    public <T> T submit(Callable<T> block) {
        Objects.requireNonNull(block);
        if (Thread.currentThread() == engineThread) {
            synchronized (ENGINE_LOCK) {
                requireAccepting();
                if (!isOwnerThread()) {
                    throw new IllegalStateException("Cannot wait for another dispatcher on the engine thread");
                }
            }
            try {
                return block.call();
            } catch (Exception error) {
                error.printStackTrace();
                return null;
            }
        }
        Job<T> job = enqueue(block, null);
        try {
            return job.get(JOB_WAITING_LIMIT, TimeUnit.MILLISECONDS);
        } catch (TimeoutException error) {
            cancel(job);
            return null;
        } catch (InterruptedException error) {
            cancel(job);
            Thread.currentThread().interrupt();
            return null;
        } catch (CancellationException error) {
            return null;
        } catch (ExecutionException error) {
            if (error.getCause() instanceof Error) throw (Error) error.getCause();
            error.getCause().printStackTrace();
            return null;
        }
    }

    /** Always queues, including when called from native callbacks on the owner thread. */
    public void dispatch(Runnable block) {
        Objects.requireNonNull(block);
        enqueue(() -> { block.run(); return null; }, block);
    }

    /**
     * Close admission immediately, cancel unstarted work, and queue finalization without waiting.
     * Safe during startup and from native callbacks; the shared executor is never shut down here.
     */
    public void stopAsync() {
        synchronized (ENGINE_LOCK) {
            requestStop();
        }
    }

    /**
     * Asynchronous-close semantics plus a wait for finalization, for non-UI callers only.
     * Never waits on the engine thread (even when closing another instance), or under ENGINE_LOCK.
     * Returns the dispatched Runnables cancelled by this call; submitted Callables are cancelled too.
     */
    public List<Runnable> stop() {
        List<Runnable> remaining;
        synchronized (ENGINE_LOCK) {
            remaining = requestStop();
        }
        if (Thread.currentThread() != engineThread) {
            try {
                stopped.await();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
        return remaining;
    }

    // Must be called with ENGINE_LOCK held. The terminal transition cannot be reopened.
    private List<Runnable> requestStop() {
        List<Runnable> remaining = new ArrayList<>();
        if (state == State.NEW) {
            state = State.STOPPED;
            stopped.countDown();
        } else if (state == State.STARTING || state == State.RUNNING) {
            state = State.STOPPING;
            for (Job<?> job : pending) {
                job.cancel(false);
                ENGINE.remove(job);
                if (job.runnable != null) remaining.add(job.runnable);
            }
            pending.clear();
            // Admission and this enqueue are atomic with respect to a successor start().
            ENGINE.execute(this::runFinalize);
        }
        return remaining;
    }

    private void requireAccepting() {
        if (state != State.STARTING && state != State.RUNNING) {
            throw new IllegalStateException("Dispatcher is not accepting requests");
        }
    }

    private <T> Job<T> enqueue(Callable<T> block, Runnable runnable) {
        synchronized (ENGINE_LOCK) {
            requireAccepting();
            Job<T> job = new Job<>(block, runnable);
            pending.add(job);
            ENGINE.execute(job);
            return job;
        }
    }

    private void cancel(Job<?> job) {
        synchronized (ENGINE_LOCK) {
            // Do not interrupt the process-wide engine or its unrelated future owner.
            job.cancel(false);
            pending.remove(job);
            ENGINE.remove(job);
        }
    }

    private void runStartup() {
        CURRENT.set(this);
        try {
            // Even a start cancelled before it runs is paired with exactly one finalize.
            synchronized (ENGINE_LOCK) {
                if (state != State.STARTING) return;
            }
            controller.nativeStartup();
            synchronized (ENGINE_LOCK) {
                if (state == State.STARTING) state = State.RUNNING;
            }
        } catch (Throwable error) {
            fail(error);
        } finally {
            CURRENT.remove();
        }
    }

    private void runFinalize() {
        CURRENT.set(this);
        try {
            controller.nativeFinalize();
        } catch (Throwable error) {
            error.printStackTrace();
            if (error instanceof Error) throw (Error) error;
        } finally {
            synchronized (ENGINE_LOCK) {
                state = State.STOPPED;
                if (scheduledOwner == this) scheduledOwner = null;
                stopped.countDown();
            }
            CURRENT.remove();
        }
    }

    private void fail(Throwable error) {
        stopAsync();
        error.printStackTrace();
        if (error instanceof Error) throw (Error) error;
    }

    private final class Job<T> extends FutureTask<T> {
        private final Runnable runnable;
        private Throwable failure; // Written/read on the engine thread, even after future cancellation.

        Job(Callable<T> callable, Runnable runnable) {
            super(callable);
            this.runnable = runnable;
        }

        @Override
        protected void setException(Throwable error) {
            // FutureTask otherwise discards a late Error when a running request timed out.
            failure = error;
            super.setException(error);
        }

        @Override
        public void run() {
            synchronized (ENGINE_LOCK) {
                pending.remove(this);
                if (isCancelled() || (state != State.STARTING && state != State.RUNNING)) {
                    cancel(false);
                    return;
                }
            }
            CURRENT.set(RimeDispatcher.this);
            try {
                super.run();
                if (failure != null && (runnable != null || failure instanceof Error)) {
                    fail(failure);
                }
            } finally {
                CURRENT.remove();
            }
        }
    }
}
