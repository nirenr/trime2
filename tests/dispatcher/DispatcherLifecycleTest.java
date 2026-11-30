import com.osfans.trime.core.RimeDispatcher;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Pure-JVM regression tests: no Android, JNI, sleeps, or replacement executor. */
public final class DispatcherLifecycleTest {
    private static final long LIMIT_SECONDS = 10;
    private static int passed;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void await(CountDownLatch latch) {
        try {
            check(latch.await(LIMIT_SECONDS, TimeUnit.SECONDS), "latch timed out");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        }
    }

    private static <T> T result(Future<T> future) throws Exception {
        return future.get(LIMIT_SECONDS, TimeUnit.SECONDS);
    }

    private static <T> FutureTask<T> fork(Callable<T> callable) {
        FutureTask<T> task = new FutureTask<>(callable);
        Thread thread = new Thread(task, "dispatcher-test-caller");
        thread.setDaemon(true);
        thread.start();
        return task;
    }

    private static RimeDispatcher dispatcher(Runnable startup, Runnable finalize) {
        return new RimeDispatcher(new RimeDispatcher.RimeController() {
            @Override public void nativeStartup() { startup.run(); }
            @Override public void nativeFinalize() { finalize.run(); }
        });
    }

    private static void rejected(Runnable operation) {
        try {
            operation.run();
        } catch (IllegalStateException expected) {
            return;
        }
        throw new AssertionError("closed or foreign dispatcher accepted a request");
    }

    // The private enqueue used by submit gives an exact admission checkpoint before a gate opens.
    // Reflection is test-only: production needs no timing hooks or extra asynchronous public API.
    @SuppressWarnings("unchecked")
    private static <T> Future<T> queued(RimeDispatcher dispatcher, Callable<T> callable) throws Exception {
        Method method = RimeDispatcher.class.getDeclaredMethod("enqueue", Callable.class, Runnable.class);
        method.setAccessible(true);
        try {
            return (Future<T>) method.invoke(dispatcher, callable, null);
        } catch (InvocationTargetException error) {
            throw new AssertionError(error.getCause());
        }
    }

    private static void beforeStartAndAfterClose() {
        AtomicInteger startups = new AtomicInteger();
        AtomicInteger finalizes = new AtomicInteger();
        RimeDispatcher d = dispatcher(startups::incrementAndGet, finalizes::incrementAndGet);
        rejected(() -> d.submit(() -> true));
        rejected(() -> d.dispatch(() -> {}));
        d.stopAsync();
        check(d.stop().isEmpty(), "NEW close returned work");
        d.stopAsync();
        rejected(d::start);
        rejected(() -> d.submit(() -> true));
        check(startups.get() == 0 && finalizes.get() == 0, "NEW close entered native lifecycle");
    }

    private static void startupAndAllRequestsShareOneThread() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Thread> owner = new AtomicReference<>();
        AtomicInteger startups = new AtomicInteger();
        AtomicInteger finalizes = new AtomicInteger();
        RimeDispatcher d = dispatcher(() -> {
            startups.incrementAndGet();
            owner.set(Thread.currentThread());
            events.add("startup-enter");
            entered.countDown();
            await(release);
            events.add("startup-exit");
        }, () -> {
            check(Thread.currentThread() == owner.get(), "finalize changed threads");
            finalizes.incrementAndGet();
            events.add("finalize");
        });
        try {
            d.start();
            await(entered);
            d.start();
            Future<Thread> submitted = queued(d, () -> {
                events.add("submit");
                return Thread.currentThread();
            });
            d.dispatch(() -> {
                check(Thread.currentThread() == owner.get(), "dispatch changed threads");
                events.add("dispatch");
            });
            check(!submitted.isDone(), "submit overlapped held startup (original BUG-02)");
            check(events.equals(Arrays.asList("startup-enter")), "work ran before startup completed");
            release.countDown();
            check(result(submitted) == owner.get(), "submit and startup use different threads");
            check(d.submit(Thread::currentThread) == owner.get(), "public submit uses another executor");
            d.stop();
            d.stopAsync();
            d.stop();
            check(events.equals(Arrays.asList("startup-enter", "startup-exit", "submit", "dispatch", "finalize")),
                    "unexpected FIFO lifecycle order: " + events);
            check(startups.get() == 1 && finalizes.get() == 1, "start/stop was not idempotent");
            AtomicBoolean afterClose = new AtomicBoolean();
            rejected(() -> d.submit(() -> { afterClose.set(true); return true; }));
            rejected(() -> d.dispatch(() -> afterClose.set(true)));
            rejected(d::start);
            check(!afterClose.get(), "submit executed after finalize (original dispatcher defect)");
            System.out.println("  startup/submit/dispatch/finalize thread=" + owner.get().getName());
        } finally {
            release.countDown();
            d.stop();
        }
    }

    private static void ownerReentryAndAsynchronousDispatch() {
        AtomicReference<RimeDispatcher> reference = new AtomicReference<>();
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        RimeDispatcher d = dispatcher(() -> {
            RimeDispatcher self = reference.get();
            check(self.isOwnerThread(), "startup has no owner context");
            check(Integer.valueOf(7).equals(self.submit(() -> 7)), "startup reentrant submit deadlocked");
            self.dispatch(() -> events.add("startup-child"));
            check(events.isEmpty(), "owner dispatch executed inline during startup");
            events.add("startup-exit");
        }, () -> check(reference.get().isOwnerThread(), "finalize has no owner context"));
        reference.set(d);
        try {
            check(!d.isOwnerThread(), "main thread claimed engine ownership");
            d.start();
            d.dispatch(() -> {
                events.add("outer-enter");
                d.dispatch(() -> events.add("inner-dispatch"));
                check(Boolean.TRUE.equals(d.submit(() -> { events.add("inline-submit"); return true; })),
                        "owner submit did not finish inline");
                events.add("outer-exit");
            });
            CountDownLatch drained = new CountDownLatch(1);
            // Enqueue this marker from the owner after its nested dispatch, not from the caller.
            d.dispatch(() -> d.dispatch(drained::countDown));
            await(drained);
            check(events.indexOf("startup-exit") < events.indexOf("startup-child"), "startup dispatch reentered");
            check(events.indexOf("outer-enter") < events.indexOf("inline-submit")
                    && events.indexOf("inline-submit") < events.indexOf("outer-exit")
                    && events.indexOf("outer-exit") < events.indexOf("inner-dispatch"),
                    "owner reentry/dispatch order: " + events);
        } finally {
            d.stop();
        }
    }

    private static void ownerStopCancelsPendingWithoutWaiting() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch returned = new CountDownLatch(1);
        AtomicInteger finalizes = new AtomicInteger();
        AtomicBoolean ran = new AtomicBoolean();
        AtomicReference<List<Runnable>> remaining = new AtomicReference<>();
        RimeDispatcher d = dispatcher(() -> {}, finalizes::incrementAndGet);
        Runnable first = () -> ran.set(true);
        Runnable second = () -> ran.set(true);
        try {
            d.start();
            d.dispatch(() -> {
                entered.countDown();
                await(release);
                remaining.set(d.stop());
                check(finalizes.get() == 0, "owner stop finalized inside the active operation");
                returned.countDown();
            });
            await(entered);
            d.dispatch(first);
            d.dispatch(second);
            Future<Boolean> submitted = queued(d, () -> { ran.set(true); return true; });
            release.countDown();
            await(returned);
            d.stop();
            check(remaining.get().equals(Arrays.asList(first, second)), "stop lost cancelled runnable identities");
            check(submitted.isCancelled(), "stop did not cancel pending callable");
            check(!ran.get() && finalizes.get() == 1, "pending work ran, or finalize repeated");
        } finally {
            release.countDown();
            d.stop();
        }
    }

    private static void stopDuringStartupAndSuccessorOwnership() throws Exception {
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1);
        CountDownLatch releaseSecond = new CountDownLatch(1);
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean cancelledRan = new AtomicBoolean();
        AtomicReference<Thread> firstThread = new AtomicReference<>();
        RimeDispatcher first = dispatcher(() -> {
            firstThread.set(Thread.currentThread());
            firstEntered.countDown();
            await(releaseFirst);
            events.add("first-startup-exit");
        }, () -> events.add("first-finalize"));
        RimeDispatcher second = dispatcher(() -> {
            check(Thread.currentThread() == firstThread.get(), "instances use different engine threads");
            events.add("second-startup");
            secondEntered.countDown();
            await(releaseSecond);
        }, () -> events.add("second-finalize"));
        RimeDispatcher third = dispatcher(() -> {}, () -> {});
        try {
            first.start();
            await(firstEntered);
            rejected(second::start);
            Future<Boolean> pending = queued(first, () -> { cancelledRan.set(true); return true; });
            first.dispatch(() -> cancelledRan.set(true));
            // It must finish with startup held, rather than waiting on engine/main callbacks.
            result(fork(() -> { first.stopAsync(); return true; }));
            check(pending.isCancelled(), "STARTING close did not cancel pending work");
            rejected(() -> first.submit(() -> true));
            rejected(() -> first.dispatch(() -> {}));
            second.start();
            rejected(third::start);
            check(secondEntered.getCount() == 1, "successor startup overlapped predecessor startup");
            releaseFirst.countDown();
            await(secondEntered);
            first.stop();
            // An old finalizer must not clear the already-reserved successor owner.
            rejected(third::start);
            check(!cancelledRan.get(), "closed generation executed queued work");
            check(events.equals(Arrays.asList("first-startup-exit", "first-finalize", "second-startup")),
                    "successor did not follow prior finalize: " + events);
        } finally {
            releaseFirst.countDown();
            releaseSecond.countDown();
            first.stop();
            second.stop();
            third.stop();
        }
    }

    private static void queuedStartupCanBeStoppedBeforeItRuns() {
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger starts = new AtomicInteger();
        AtomicInteger finishes = new AtomicInteger();
        RimeDispatcher first = dispatcher(() -> {}, () -> {});
        RimeDispatcher skipped = dispatcher(starts::incrementAndGet, finishes::incrementAndGet);
        RimeDispatcher last = dispatcher(() -> {}, () -> {});
        try {
            first.start();
            first.dispatch(() -> { busy.countDown(); await(release); });
            await(busy);
            first.stopAsync();
            skipped.start();
            skipped.stopAsync();
            last.start();
            release.countDown();
            check(Boolean.TRUE.equals(last.submit(() -> true)), "later startup did not run");
            skipped.stop();
            check(starts.get() == 0 && finishes.get() == 1, "cancelled startup cleanup was not exactly once");
        } finally {
            release.countDown();
            first.stop();
            skipped.stop();
            last.stop();
        }
    }

    private static void crossInstanceOwnerSubmitIsRejected() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch rejected = new CountDownLatch(1);
        RimeDispatcher first = dispatcher(() -> {}, () -> {});
        RimeDispatcher next = dispatcher(() -> {}, () -> {});
        try {
            first.start();
            first.dispatch(() -> {
                entered.countDown();
                await(release);
                rejected(() -> next.submit(() -> true));
                rejected.countDown();
            });
            await(entered);
            first.stopAsync();
            next.start();
            release.countDown();
            await(rejected);
            check(Boolean.TRUE.equals(next.submit(() -> true)), "foreign submit damaged successor");
        } finally {
            release.countDown();
            first.stop();
            next.stop();
        }
    }

    private static void concurrentCloseDoesNotHoldAdmissionLockWhileWaiting() throws Exception {
        CountDownLatch finalizing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger finishes = new AtomicInteger();
        RimeDispatcher d = dispatcher(() -> {}, () -> {
            finishes.incrementAndGet();
            finalizing.countDown();
            await(release);
        });
        try {
            d.start();
            check(Boolean.TRUE.equals(d.submit(() -> true)), "startup did not finish");
            Future<List<Runnable>> first = fork(d::stop);
            await(finalizing);
            Future<List<Runnable>> second = fork(d::stop);
            // Both synchronous waiters must release the lifecycle lock. A callback on a
            // different thread can still close admission while nativeFinalize is held.
            result(fork(() -> { d.stopAsync(); return true; }));
            check(!first.isDone(), "synchronous stop returned before nativeFinalize completed");
            release.countDown();
            check(result(first).isEmpty() && result(second).isEmpty(), "duplicate close returned phantom jobs");
            check(finishes.get() == 1, "concurrent stop called nativeFinalize more than once");
        } finally {
            release.countDown();
            d.stop();
        }
    }

    private static void interruptedStopDoesNotCancelCleanup() throws Exception {
        CountDownLatch finalizing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger finishes = new AtomicInteger();
        RimeDispatcher d = dispatcher(() -> {}, () -> {
            finalizing.countDown();
            await(release);
            finishes.incrementAndGet();
        });
        try {
            d.start();
            check(Boolean.TRUE.equals(d.submit(() -> true)), "startup did not finish");
            check(result(fork(() -> {
                Thread.currentThread().interrupt();
                d.stop();
                return Thread.currentThread().isInterrupted();
            })), "stop swallowed caller interrupt");
            await(finalizing);
            release.countDown();
            d.stop();
            check(finishes.get() == 1, "interrupted stop revoked or repeated finalization");
        } finally {
            release.countDown();
            d.stop();
        }
    }

    private static void timeoutCancelsQueuedWork() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean late = new AtomicBoolean();
        RimeDispatcher d = dispatcher(() -> {}, () -> {});
        try {
            d.start();
            d.dispatch(() -> { entered.countDown(); await(release); });
            await(entered);
            check(d.submit(() -> { late.set(true); return true; }) == null, "held request did not time out");
            release.countDown();
            check(Boolean.TRUE.equals(d.submit(() -> true)), "queue did not drain after timeout");
            check(!late.get(), "timed-out queued work executed late");
        } finally {
            release.countDown();
            d.stop();
        }
    }

    private static void timeoutDoesNotInterruptRunningNativeOrOvertakeFinalize() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finalized = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicBoolean successorStarted = new AtomicBoolean();
        RimeDispatcher d = dispatcher(() -> {}, finalized::countDown);
        RimeDispatcher next = dispatcher(() -> successorStarted.set(true), () -> {});
        try {
            d.start();
            Future<Boolean> caller = fork(() -> d.submit(() -> {
                entered.countDown();
                await(release);
                interrupted.set(Thread.currentThread().isInterrupted());
                return true;
            }));
            await(entered);
            check(result(caller) == null, "running submit did not respect caller timeout");
            d.stopAsync();
            next.start();
            check(finalized.getCount() == 1 && !successorStarted.get(), "finalize overtook in-flight native call");
            release.countDown();
            d.stop();
            check(Boolean.TRUE.equals(next.submit(() -> true)), "successor did not start after in-flight work");
            check(!interrupted.get(), "timeout interrupted the process-wide engine thread");
        } finally {
            release.countDown();
            d.stop();
            next.stop();
        }
    }

    private static void interruptedCallerCancelsAndRetainsInterrupt() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean late = new AtomicBoolean();
        RimeDispatcher d = dispatcher(() -> {}, () -> {});
        try {
            d.start();
            d.dispatch(() -> { entered.countDown(); await(release); });
            await(entered);
            check(result(fork(() -> {
                Thread.currentThread().interrupt();
                check(d.submit(() -> { late.set(true); return true; }) == null, "interrupted caller got a value");
                return Thread.currentThread().isInterrupted();
            })), "submit swallowed caller interrupt");
            release.countDown();
            check(Boolean.TRUE.equals(d.submit(() -> true)), "engine queue stuck after interruption");
            check(!late.get(), "interrupted caller left live queued work");
        } finally {
            release.countDown();
            d.stop();
        }
    }

    private static void startupFailureCleansUp() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finalized = new CountDownLatch(1);
        AtomicInteger finishes = new AtomicInteger();
        AtomicBoolean ran = new AtomicBoolean();
        RimeDispatcher d = dispatcher(() -> {
            entered.countDown();
            await(release);
            throw new IllegalArgumentException("expected startup failure");
        }, () -> { finishes.incrementAndGet(); finalized.countDown(); });
        try {
            d.start();
            await(entered);
            Future<Boolean> pending = queued(d, () -> { ran.set(true); return true; });
            d.dispatch(() -> ran.set(true));
            release.countDown();
            await(finalized);
            d.stop();
            check(pending.isCancelled() && !ran.get() && finishes.get() == 1, "startup failure leaked work/lifecycle");
            rejected(() -> d.submit(() -> true));
            rejected(d::start);
        } finally {
            release.countDown();
            d.stop();
        }
        assertFreshInstanceCanRun();
    }

    private static void cancelledRunningSubmitCannotHideFatalFailure() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finalized = new CountDownLatch(1);
        CountDownLatch uncaught = new CountDownLatch(1);
        AtomicReference<Throwable> observed = new AtomicReference<>();
        AtomicBoolean late = new AtomicBoolean();
        AssertionError expected = new AssertionError("expected late fatal task failure");
        RimeDispatcher d = dispatcher(() -> {}, finalized::countDown);
        try {
            d.start();
            Thread owner = d.submit(Thread::currentThread);
            check(owner != null, "missing engine owner");
            // Capture only this worker's expected fatal failure. Do not replace the process's
            // default handler, which production must retain for real uncaught Errors.
            owner.setUncaughtExceptionHandler((thread, error) -> { observed.set(error); uncaught.countDown(); });
            Future<Boolean> caller = fork(() -> d.submit(() -> {
                entered.countDown();
                await(release);
                throw expected;
            }));
            await(entered);
            check(result(caller) == null, "held fatal request did not time out");
            Future<Boolean> pending = queued(d, () -> { late.set(true); return true; });
            release.countDown();
            await(finalized);
            await(uncaught);
            d.stop();
            check(observed.get() == expected, "cancelled FutureTask hid a fatal engine Error");
            check(pending.isCancelled() && !late.get(), "work survived a late fatal task failure");
            rejected(() -> d.submit(() -> true));
        } finally {
            release.countDown();
            d.stop();
        }
        assertFreshInstanceCanRun();
    }

    private static void finalizeFailureReleasesOwner() {
        AtomicInteger finishes = new AtomicInteger();
        RimeDispatcher d = dispatcher(() -> {}, () -> {
            finishes.incrementAndGet();
            throw new IllegalArgumentException("expected finalize failure");
        });
        d.start();
        check(Boolean.TRUE.equals(d.submit(() -> true)), "startup did not finish");
        d.stop();
        d.stop();
        check(finishes.get() == 1, "failing finalizer repeated");
        assertFreshInstanceCanRun();
    }

    private static void dispatchFailureCleansUp() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch finalized = new CountDownLatch(1);
        RimeDispatcher d = dispatcher(() -> {}, finalized::countDown);
        d.start();
        d.dispatch(() -> { entered.countDown(); throw new IllegalArgumentException("expected dispatch failure"); });
        await(entered);
        await(finalized);
        d.stop();
        rejected(() -> d.dispatch(() -> {}));
        assertFreshInstanceCanRun();
    }

    private static void assertFreshInstanceCanRun() {
        RimeDispatcher next = dispatcher(() -> {}, () -> {});
        try {
            next.start();
            check(Boolean.TRUE.equals(next.submit(() -> true)), "failed instance retained native ownership");
        } finally {
            next.stop();
        }
    }

    private static void submitStopRaceCannotEscapeClosedGeneration() throws Exception {
        for (int i = 0; i < 50; i++) {
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch race = new CountDownLatch(1);
            AtomicBoolean escaped = new AtomicBoolean();
            AtomicInteger finalizes = new AtomicInteger();
            RimeDispatcher d = dispatcher(() -> {}, finalizes::incrementAndGet);
            try {
                d.start();
                d.dispatch(() -> { entered.countDown(); await(release); });
                await(entered);
                Future<Boolean> submitted = fork(() -> {
                    await(race);
                    try {
                        return d.submit(() -> { escaped.set(true); return true; });
                    } catch (IllegalStateException closed) {
                        return null;
                    }
                });
                Future<Boolean> stopped = fork(() -> { await(race); d.stopAsync(); return true; });
                race.countDown();
                result(stopped);
                check(result(submitted) == null, "racing submit escaped the busy engine queue");
                release.countDown();
                d.stop();
                check(!escaped.get() && finalizes.get() == 1, "close/submit race leaked old work");
            } finally {
                race.countDown();
                release.countDown();
                d.stop();
            }
        }
    }

    private static void run(String name, CheckedRunnable test) throws Exception {
        test.run();
        passed++;
        System.out.println("PASS " + name);
    }

    private interface CheckedRunnable { void run() throws Exception; }

    public static void main(String[] args) throws Exception {
        run("before-start and closed admission", DispatcherLifecycleTest::beforeStartAndAfterClose);
        run("startup/submit fence and post-finalize rejection", DispatcherLifecycleTest::startupAndAllRequestsShareOneThread);
        run("owner reentry and strictly asynchronous dispatch", DispatcherLifecycleTest::ownerReentryAndAsynchronousDispatch);
        run("owner stop, pending cancellation, idempotence", DispatcherLifecycleTest::ownerStopCancelsPendingWithoutWaiting);
        run("STARTING stop and successor ownership", DispatcherLifecycleTest::stopDuringStartupAndSuccessorOwnership);
        run("queued startup cancellation", DispatcherLifecycleTest::queuedStartupCanBeStoppedBeforeItRuns);
        run("cross-instance owner-thread submit rejection", DispatcherLifecycleTest::crossInstanceOwnerSubmitIsRejected);
        run("concurrent stop waiters release admission lock", DispatcherLifecycleTest::concurrentCloseDoesNotHoldAdmissionLockWhileWaiting);
        run("interrupted stop preserves queued cleanup", DispatcherLifecycleTest::interruptedStopDoesNotCancelCleanup);
        run("queued timeout cancellation", DispatcherLifecycleTest::timeoutCancelsQueuedWork);
        run("running timeout and finalize fence", DispatcherLifecycleTest::timeoutDoesNotInterruptRunningNativeOrOvertakeFinalize);
        run("caller interrupt preservation", DispatcherLifecycleTest::interruptedCallerCancelsAndRetainsInterrupt);
        run("startup failure cleanup", DispatcherLifecycleTest::startupFailureCleansUp);
        run("cancelled running submit retains fatal failure", DispatcherLifecycleTest::cancelledRunningSubmitCannotHideFatalFailure);
        run("finalize failure ownership release", DispatcherLifecycleTest::finalizeFailureReleasesOwner);
        run("dispatch failure cleanup", DispatcherLifecycleTest::dispatchFailureCleansUp);
        run("50 submit/stop races", DispatcherLifecycleTest::submitStopRaceCannotEscapeClosedGeneration);
        System.out.println("PASS all " + passed + " dispatcher regression tests");
    }
}
