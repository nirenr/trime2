# RootInputView lifecycle boundary regression

Run from the repository root with a full JDK 11 or newer:

```sh
classes=$(mktemp -d /tmp/trime-ui-test.XXXXXX)
javac --release 11 -d "$classes" tests/ui/RootInputViewLifecycleTest.java
java -cp "$classes" RootInputViewLifecycleTest
```

The runner parses the real production source with the JDK compiler tree API,
extracts its constructor, lifecycle fields, queue helpers, coalesced Runnables,
and asynchronous entry methods verbatim, and compiles them against small
deterministic boundary stubs. It also verifies guards precede direct rebuild
and listener side effects. No production source is rewritten by the test.

Coverage: unassigned service root/unattached construction; active schema,
keyboard, candidates and composition tasks; synchronous mode preference writes;
original-Runnable cloud/candidate coalescing; disposal before dequeue and after
dequeue; late callbacks; closing/null/replaced service owners; and enqueue/dispose
lock ordering controlled with latches, without sleeps.

This is not an Android UI test, a full app compilation, or a JNI regression test.
Real Handler/Looper ordering, layout rebuilding, child-view tasks and input-method
switching/rotation/lock-screen behavior still require Android device validation.
The production contract assumes service destruction and actual view mutation run
on the main looper; only producers and queue cleanup are synchronized across threads.
