/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Tracks actual visible progress windows, independently of observers and saved history. */
final class RimeOperationNoticeState {
    private final Set<Object> windows = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean finished, removeResult;

    synchronized boolean visible(Object window, boolean visible) {
        if (visible) windows.add(window); else windows.remove(window);
        if (finished && visible) removeResult = true;
        return finished && removeResult;
    }

    synchronized void finish(long elapsed) {
        if (finished) return;
        finished = true;
        removeResult = elapsed < 5000 || !windows.isEmpty();
    }

    synchronized boolean removeResult() { return finished && removeResult; }
}
