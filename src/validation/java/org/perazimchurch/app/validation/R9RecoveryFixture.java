package org.perazimchurch.app.validation;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.SystemClock;

import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import org.perazimchurch.app.data.local.entity.SyncQueueEntity;
import org.perazimchurch.app.data.local.session.SessionManager;
import org.perazimchurch.app.data.remote.ApiClient;
import org.perazimchurch.app.sync.BackgroundSyncScheduler;
import org.perazimchurch.app.sync.SyncQueueManager;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Creates one fully synthetic queue item for the isolated API 34 process-recovery fixture. */
public final class R9RecoveryFixture {
    private static final String USER_ID = "synthetic_workmanager_user";
    private static final String PROBE_ID = "wm_process_restart_probe";

    private R9RecoveryFixture() {}

    public static void prepare(Context context) throws Exception {
        Context app = context.getApplicationContext();
        ApiClient.setBaseUrl(app, "http://127.0.0.1:18080");
        require(app.getSharedPreferences("perazim_server_prefs", Context.MODE_PRIVATE)
                        .edit().commit(),
                "mock server URL was not persisted");

        SessionManager session = SessionManager.getInstance(app);
        session.login(USER_ID, "Synthetic WorkManager Test", null, "campus_central", "MEMBER");
        session.setAuthToken("synthetic-workmanager-test-token");
        require(app.getSharedPreferences("perazim_session_prefs", Context.MODE_PRIVATE)
                        .edit().commit(),
                "synthetic session was not persisted");
        require(!session.isGuest(), "synthetic session must be authenticated");

        SyncQueueManager queueManager = SyncQueueManager.getInstance(app);
        String mutationId = queueManager.enqueue(
                "CREATE", "PRAYER", PROBE_ID,
                "{\"title\":\"Synthetic background sync probe\",\"content\":\"Synthetic test row\"}",
                PROBE_ID);
        require(mutationId != null && !mutationId.trim().isEmpty(), "synthetic mutation was not queued");

        boolean ownedPendingRow = false;
        for (SyncQueueEntity item : queueManager.getPendingOperations(0)) {
            if (mutationId.equals(item.getId())
                    && PROBE_ID.equals(item.getEntityId())
                    && "PENDING".equals(item.getStatus())
                    && USER_ID.equals(SyncQueueManager.ownerOf(item))) {
                ownedPendingRow = true;
                break;
            }
        }
        require(ownedPendingRow, "pending synthetic row was not owned by its creating account");

        List<WorkInfo> work = WorkManager.getInstance(app)
                .getWorkInfosForUniqueWork(BackgroundSyncScheduler.UNIQUE_WORK_NAME)
                .get(10, TimeUnit.SECONDS);
        boolean pendingWork = false;
        for (WorkInfo item : work) {
            if (item.getState() == WorkInfo.State.ENQUEUED
                    || item.getState() == WorkInfo.State.RUNNING) {
                pendingWork = true;
                break;
            }
        }
        require(pendingWork, "WorkManager did not retain a pending one-time sync");

        long deadline = SystemClock.elapsedRealtime() + TimeUnit.SECONDS.toMillis(30);
        while (!hasScheduledWorkManagerJob(app) && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(250L);
        }
        require(hasScheduledWorkManagerJob(app), "JobScheduler did not register the WorkManager sync job");
    }

    private static boolean hasScheduledWorkManagerJob(Context context) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return false;
        for (JobInfo job : scheduler.getAllPendingJobs()) {
            ComponentName service = job.getService();
            if (service != null
                    && context.getPackageName().equals(service.getPackageName())
                    && "androidx.work.impl.background.systemjob.SystemJobService".equals(service.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
