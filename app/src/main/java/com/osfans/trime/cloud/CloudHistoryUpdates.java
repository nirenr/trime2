/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import java.util.concurrent.CopyOnWriteArrayList;

/** In-process change signal. Listeners post UI work and never re-enter Rime. */
public final class CloudHistoryUpdates {
    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private CloudHistoryUpdates() {}
    public static void add(Runnable listener) { listeners.addIfAbsent(listener); }
    public static void remove(Runnable listener) { listeners.remove(listener); }
    public static void changed() { for (Runnable listener : listeners) listener.run(); }
}
