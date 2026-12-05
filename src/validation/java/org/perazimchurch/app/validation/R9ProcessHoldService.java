package org.perazimchurch.app.validation;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.Process;

/** Test-only service that keeps the app process alive until the CI harness kills it. */
public final class R9ProcessHoldService extends Service {
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        getSharedPreferences("r9_process_hold", MODE_PRIVATE)
                .edit()
                .putInt("pid", Process.myPid())
                .putBoolean("started", true)
                .commit();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
