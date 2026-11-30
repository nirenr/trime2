package com.androlua;

import java.io.StringWriter;
import java.lang.Thread.UncaughtExceptionHandler;

/** Small, Android-free support for best-effort reports followed by fatal handling. */
final class FatalExceptionHandler {
    interface Reporter {
        void report(Throwable error);
    }

    interface Terminator {
        void killProcess();
        void exit(int status);
    }

    private FatalExceptionHandler() {}

    static void handle(Thread thread, Throwable error, UncaughtExceptionHandler owner,
                       UncaughtExceptionHandler delegate, Reporter reporter, Terminator terminator) {
        try {
            reporter.report(error);
        } catch (Throwable ignored) {
            // Reporting is optional, including when it fails with an Error.
        } finally {
            try {
                if (delegate != null && delegate != owner) {
                    delegate.uncaughtException(thread, error);
                }
            } catch (Throwable ignored) {
                // A broken delegate must not turn a fatal exception into a return.
            } finally {
                try {
                    terminator.killProcess();
                } finally {
                    terminator.exit(10);
                }
            }
        }
    }

    /** Stops stack-trace formatting once the report body reaches its character limit. */
    static final class BoundedWriter extends StringWriter {
        private final int limit;

        BoundedWriter(int limit) {
            super(Math.min(limit, 4096));
            this.limit = limit;
        }

        @Override
        public void write(int value) {
            if (getBuffer().length() >= limit) {
                throw new ReportLimitReached();
            }
            super.write(value);
        }

        @Override
        public void write(String value) {
            write(value, 0, value.length());
        }

        @Override
        public void write(String value, int offset, int length) {
            int remaining = limit - getBuffer().length();
            super.write(value, offset, Math.min(length, remaining));
            if (length > remaining) {
                throw new ReportLimitReached();
            }
        }

        @Override
        public void write(char[] value, int offset, int length) {
            int remaining = limit - getBuffer().length();
            super.write(value, offset, Math.min(length, remaining));
            if (length > remaining) {
                throw new ReportLimitReached();
            }
        }
    }

    static final class ReportLimitReached extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private ReportLimitReached() {
            super(null, null, false, false);
        }
    }
}
