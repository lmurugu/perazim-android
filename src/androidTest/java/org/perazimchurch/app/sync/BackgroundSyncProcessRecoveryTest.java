package org.perazimchurch.app.sync;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.perazimchurch.app.data.local.entity.SyncQueueEntity;
import org.perazimchurch.app.data.local.session.SessionManager;
import org.perazimchurch.app.data.remote.ApiClient;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Prepares synthetic queued work; CI kills this app process before restoring network. */
@RunWith(AndroidJUnit4.class)
public class BackgroundSyncProcessRecoveryTest {
    private static final String USER_ID = "synthetic_workmanager_user";
    private static final String PROBE_ID = "wm_process_restart_probe";

    @Test
    public void queuedSyntheticMutationIsPersistedForBackgroundDelivery() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ApiClient.setBaseUrl(context, "http://10.0.2.2:18080");
        assertTrue("Mock server URL must be durable before process death",
                context.getSharedPreferences("perazim_server_prefs", Context.MODE_PRIVATE)
                        .edit().commit());

        SessionManager session = SessionManager.getInstance(context);
        session.login(USER_ID, "Synthetic WorkManager Test", null, "campus_central", "MEMBER");
        session.setAuthToken("synthetic-workmanager-test-token");
        assertTrue("Synthetic session identity must be durable before process death",
                context.getSharedPreferences("perazim_session_prefs", Context.MODE_PRIVATE)
                        .edit().commit());
        assertFalse("Synthetic test session must be authenticated", session.isGuest());

        SyncQueueManager queueManager = SyncQueueManager.getInstance(context);
        String mutationId = queueManager.enqueue(
                "CREATE", "PRAYER", PROBE_ID,
                "{\"title\":\"Synthetic background sync probe\",\"content\":\"Synthetic test row\"}",
                PROBE_ID);
        assertNotNull(mutationId);
        boolean ownedQueueRowIsPending = false;
        for (SyncQueueEntity item : queueManager.getPendingOperations(0)) {
            if (mutationId.equals(item.getId())
                    && PROBE_ID.equals(item.getEntityId())
                    && "PENDING".equals(item.getStatus())
                    && USER_ID.equals(SyncQueueManager.ownerOf(item))) {
                ownedQueueRowIsPending = true;
                break;
            }
        }
        assertTrue("Synthetic mutation must be durably queued under its creating account",
                ownedQueueRowIsPending);

        List<WorkInfo> work = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(BackgroundSyncScheduler.UNIQUE_WORK_NAME)
                .get(10, TimeUnit.SECONDS);
        assertFalse("WorkManager must retain the queued one-time sync", work.isEmpty());
        boolean pendingWorkExists = false;
        for (WorkInfo item : work) {
            if (item.getState() == WorkInfo.State.ENQUEUED
                    || item.getState() == WorkInfo.State.RUNNING) {
                pendingWorkExists = true;
                break;
            }
        }
        assertTrue("WorkManager must retain an enqueued or running sync request", pendingWorkExists);
    }
}
