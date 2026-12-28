/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;

/** Standalone device regression built by script/test-deployment-workspace-device.ps1. */
public final class DeploymentWorkspaceInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        PrintStream original = System.out;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (PrintStream captured = new PrintStream(output, true, "UTF-8")) {
            if (!"com.osfans.trime.deploymenttest".equals(getTargetContext().getPackageName()))
                throw new AssertionError("Use the standalone deployment test package");
            System.setOut(captured);
            File external = getTargetContext().getExternalFilesDir("workspace-tests");
            if (external == null) throw new AssertionError("External test directory unavailable");
            File[] roots = {getTargetContext().getCacheDir(), external};
            for (File root : roots) {
                captured.println("Storage: " + root.getAbsolutePath());
                DeploymentWorkspaceRegression.main(new String[]{root.getAbsolutePath()});
            }
            result.putString("stream", "PASS deployment workspace device regression\n" + output.toString("UTF-8"));
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("stream", "FAILED deployment workspace device regression: "
                    + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        } finally { System.setOut(original); }
    }
}
