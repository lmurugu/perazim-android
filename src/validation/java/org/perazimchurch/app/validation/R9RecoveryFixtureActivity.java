package org.perazimchurch.app.validation;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

/** Shell-only validation entry point; it prepares synthetic work and exits without sending it. */
public final class R9RecoveryFixtureActivity extends Activity {
    private static final String TAG = "R9RecoveryFixture";
    private volatile boolean prepared;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Thread setup = new Thread(() -> {
            try {
                R9RecoveryFixture.prepare(getApplicationContext());
                prepared = true;
            } catch (Exception failure) {
                Log.e(TAG, "R9_FIXTURE_FAIL type=" + failure.getClass().getSimpleName());
            } finally {
                runOnUiThread(this::finish);
            }
        }, "r9-synthetic-fixture");
        setup.start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (prepared) {
            Log.i(TAG, "R9_FIXTURE_PROCESS name=" + Application.getProcessName()
                    + " pid=" + Process.myPid());
        }
    }
}
