# Dispatcher regression tests

Run from the repository root with JDK 11 or newer:

```sh
bash tests/dispatcher/run.sh
```

This compiles only the production dispatcher and this standalone Java test. It requires no
Android SDK, Gradle, native libraries, network, or JUnit. The temporary classes directory is
created under `/tmp` and removed by the script. The shared daemon engine thread does not keep
the JVM alive. Expected startup/finalize/dispatch failure tests print their diagnostic traces.

The tests use bounded CountDownLatch gates rather than sleeps. A small reflection helper
calls the same private enqueue path used by public submit, giving a precise queued-request
checkpoint while startup is held. Public submit is separately exercised from an external
caller, from its owner, under timeout/interruption, and in 50 concurrent close races.

Coverage:

- Original dispatcher defects: submit cannot overlap held startup or execute after finalize.
- Startup, submit, dispatch and finalize, including successor instances, use one engine thread.
- STARTING close, skipped queued startup, admission cutoff and cancelled pending work.
- Owner submit runs inline; dispatch is always queued; owner stop never waits for itself.
- Concurrent synchronous close callers wait without holding the admission lock; an interrupted
  stop returns with its interrupt flag while leaving exactly-once queued cleanup intact.
- Active-instance ownership cannot be stolen; an old finalizer cannot clear its successor.
- Cross-instance synchronous entry on the engine thread rejects instead of deadlocking.
- Queued timeout/interruption cancels late work; interruption is restored to the caller.
- A timed-out in-flight call is not forcibly interrupted, and finalize/successor startup wait
  behind it. This is a completion fence, not a claim that Java can abort an active JNI call.
- Startup, asynchronous dispatch and finalization failures release lifecycle ownership.
- A fatal Error from an already-running, timed-out submit is not hidden by FutureTask
  cancellation: it closes admission, cancels pending work and reaches the worker's uncaught
  handler. The test captures that expected Error on that worker only (not globally).
- Duplicate start (while active) and close are idempotent; closed instances cannot restart.

Production integration uses nonblocking `stopAsync()` from service destruction. Synchronous
`stop()` is for non-UI callers; interruption ends its wait but does not revoke queued cleanup.
`isOwnerThread()` refers to the currently executing instance, not merely the thread name.
An instance closed before `start()` never enters its controller; a queued start cancelled
before execution skips startup but still calls its controller finalizer exactly once.

These JVM tests establish dispatcher ordering only. They do not execute Android lifecycle,
JNI, Lua, LevelDB, or UI callbacks, and are not a device crash/stress-test result.
