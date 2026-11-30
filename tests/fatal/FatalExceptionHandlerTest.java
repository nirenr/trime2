package com.androlua;

import java.io.PrintWriter;
import java.lang.Thread.UncaughtExceptionHandler;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Plain javac tests: every termination action is a fake; no process is killed or exited. */
public final class FatalExceptionHandlerTest {
    private static int checks;

    public static void main(String[] args) {
        State normal = new State();
        normal.run(normal.reporter(() -> {}), normal.delegate(() -> {}));
        normal.expect("report", "delegate", "kill", "exit:10");

        State loggingFailure = new State();
        loggingFailure.run(loggingFailure.reporter(() -> { throw new IllegalStateException("disk"); }),
                           loggingFailure.delegate(() -> {}));
        loggingFailure.expect("report", "delegate", "kill", "exit:10");

        State loggingError = new State();
        loggingError.run(loggingError.reporter(() -> { throw new OutOfMemoryError("report"); }),
                         loggingError.delegate(() -> {}));
        loggingError.expect("report", "delegate", "kill", "exit:10");

        State delegateFailure = new State();
        delegateFailure.run(delegateFailure.reporter(() -> {}),
                            delegateFailure.delegate(() -> { throw new IllegalStateException("handler"); }));
        delegateFailure.expect("report", "delegate", "kill", "exit:10");

        State bothFail = new State();
        bothFail.run(bothFail.reporter(() -> { throw new AssertionError("report"); }),
                     bothFail.delegate(() -> { throw new AssertionError("handler"); }));
        bothFail.expect("report", "delegate", "kill", "exit:10");

        State missing = new State();
        missing.run(missing.reporter(() -> {}), null);
        missing.expect("report", "kill", "exit:10");

        State self = new State();
        self.run(self.reporter(() -> {}), self.owner);
        self.expect("report", "kill", "exit:10");

        State failedKill = new State();
        failedKill.killFails = true;
        failedKill.run(failedKill.reporter(() -> {}), failedKill.delegate(() -> {}));
        failedKill.expect("report", "delegate", "kill", "exit:10");

        State nullError = new State();
        nullError.error = null;
        nullError.run(nullError.reporter(() -> {}), nullError.delegate(() -> {}));
        nullError.expect("report", "delegate", "kill", "exit:10");

        State cappedReport = new State();
        cappedReport.run(cappedReport.reporter(() -> {
            new FatalExceptionHandler.BoundedWriter(4).write("too long");
        }), cappedReport.delegate(() -> {}));
        cappedReport.expect("report", "delegate", "kill", "exit:10");

        boundedWriterRoutes();
        standardStackTrace();
        oversizedStackTrace();
        System.out.println("FatalExceptionHandlerTest PASS (" + checks + " checks; fake kill/exit only)");
    }

    private static void boundedWriterRoutes() {
        FatalExceptionHandler.BoundedWriter text = new FatalExceptionHandler.BoundedWriter(5);
        text.write("abc");
        expectLimit(() -> text.write("DEF", 0, 3));
        check("abcDE".equals(text.toString()), "String writes retain a bounded prefix");

        FatalExceptionHandler.BoundedWriter chars = new FatalExceptionHandler.BoundedWriter(4);
        chars.write("abc".toCharArray(), 0, 3);
        expectLimit(() -> chars.write("de".toCharArray(), 0, 2));
        check("abcd".equals(chars.toString()), "char[] writes retain a bounded prefix");

        FatalExceptionHandler.BoundedWriter single = new FatalExceptionHandler.BoundedWriter(1);
        single.write(120);
        expectLimit(() -> single.write(121));
        check("x".equals(single.toString()), "single-character writes obey the cap");

        FatalExceptionHandler.BoundedWriter appended = new FatalExceptionHandler.BoundedWriter(2);
        expectLimit(() -> appended.append("abcd"));
        check("ab".equals(appended.toString()), "append cannot bypass the cap");

        FatalExceptionHandler.BoundedWriter empty = new FatalExceptionHandler.BoundedWriter(0);
        empty.write("");
        expectLimit(() -> empty.write("x"));
        check(empty.toString().isEmpty(), "zero cap never grows");
    }

    private static void standardStackTrace() {
        Throwable original = new IllegalStateException("outer");
        Throwable cause = new IllegalArgumentException("inner");
        original.initCause(cause);
        cause.initCause(original);
        original.addSuppressed(new UnsupportedOperationException("suppressed"));
        FatalExceptionHandler.BoundedWriter writer = new FatalExceptionHandler.BoundedWriter(65536);
        original.printStackTrace(new PrintWriter(writer));
        String report = writer.toString();
        check(report.contains("Caused by: java.lang.IllegalArgumentException: inner"), "cause retained");
        check(report.contains("Suppressed: java.lang.UnsupportedOperationException: suppressed"),
              "suppressed retained");
        check(report.contains("CIRCULAR REFERENCE"), "cyclic cause terminates using standard formatting");
        check(report.indexOf("Caused by: java.lang.IllegalArgumentException: inner")
              == report.lastIndexOf("Caused by: java.lang.IllegalArgumentException: inner"),
              "cause is not redundantly traversed");
    }

    private static void oversizedStackTrace() {
        char[] message = new char[200000];
        Arrays.fill(message, (char) 120);
        Throwable original = new IllegalStateException(new String(message));
        FatalExceptionHandler.BoundedWriter writer = new FatalExceptionHandler.BoundedWriter(65536);
        expectLimit(() -> original.printStackTrace(new PrintWriter(writer)));
        check(writer.toString().length() == 65536, "huge stack trace stops at the report cap");
        check(writer.toString().startsWith("java.lang.IllegalStateException:"), "exception prefix retained");
    }

    private static void expectLimit(Runnable write) {
        try {
            write.run();
            throw new AssertionError("expected report limit");
        } catch (FatalExceptionHandler.ReportLimitReached expected) {
            checks++;
        }
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks++;
    }

    private static final class State implements FatalExceptionHandler.Terminator {
        final List<String> events = new ArrayList<>();
        final Thread thread = new Thread("fake-crashed-thread");
        Throwable error = new IllegalStateException("original");
        boolean killFails;
        final UncaughtExceptionHandler owner = (t, e) -> events.add("self");

        FatalExceptionHandler.Reporter reporter(Runnable action) {
            return e -> {
                check(e == error, "reporter receives original error");
                events.add("report");
                action.run();
            };
        }

        UncaughtExceptionHandler delegate(Runnable action) {
            return (t, e) -> {
                check(t == thread, "delegate receives original thread");
                check(e == error, "delegate receives original error");
                events.add("delegate");
                action.run();
            };
        }

        void run(FatalExceptionHandler.Reporter reporter, UncaughtExceptionHandler delegate) {
            try {
                FatalExceptionHandler.handle(thread, error, owner, delegate, reporter, this);
                throw new AssertionError("fatal path returned before fake exit");
            } catch (FakeExit expected) {
                check(expected.status == 10, "nonzero fatal exit status");
            }
        }

        void expect(String... expected) {
            check(events.equals(Arrays.asList(expected)), "order: " + events);
        }

        @Override
        public void killProcess() {
            events.add("kill");
            if (killFails) throw new IllegalStateException("fake kill failed");
        }

        @Override
        public void exit(int status) {
            events.add("exit:" + status);
            throw new FakeExit(status);
        }
    }

    private static final class FakeExit extends Error {
        private static final long serialVersionUID = 1L;
        final int status;

        FakeExit(int status) {
            this.status = status;
        }
    }
}
