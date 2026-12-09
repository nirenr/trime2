/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import android.content.Context;

/** Compatibility entry point; synchronization and deployment share the same stage renderer. */
public final class UserDataSyncNotifications {
    private final RimeOperationNotifications operation;

    public UserDataSyncNotifications(Context context, String group) {
        operation = RimeOperationNotifications.synchronization(context, group);
    }

    public void started() { operation.started(); }

    public void finished(UserDataSync.Result result) {
        operation.finished(result.success, result.message + (result.directory.isEmpty()
                ? "" : "\n本机同步目录：" + result.directory));
    }
}
