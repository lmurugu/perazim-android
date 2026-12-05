package org.perazimchurch.app.presentation.ui.games.vine;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.work.testing.WorkManagerTestInitHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.perazimchurch.app.data.local.PerazimDatabase;
import org.perazimchurch.app.data.local.session.SessionManager;
import org.perazimchurch.app.data.remote.ApiClient;
import org.perazimchurch.app.presentation.ui.games.common.GameContext;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Field;

import static org.junit.Assert.assertNotNull;

/** Regression: starting Vine Words Level 1 must not crash when it builds the Hint and Shuffle row. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class VineWordsLevelOneTest {

    private Field databaseInstance;
    private Field sessionInstance;
    private Field tokenRefresher;
    private Object previousDatabase;
    private Object previousSession;
    private Object previousRefresher;
    private PerazimDatabase inMemory;

    /**
     * The dialog reads the signed-in user through the app database, which needs SQLCipher's native library.
     * This swaps in an in-memory database and a fresh session manager, and {@link #restoreSharedState()}
     * puts back whatever the other tests in this JVM had.
     */
    @Before
    public void installInMemoryDatabase() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx);
        databaseInstance = field(PerazimDatabase.class, "INSTANCE");
        sessionInstance = field(SessionManager.class, "INSTANCE");
        tokenRefresher = field(ApiClient.class, "tokenRefresher");
        previousDatabase = databaseInstance.get(null);
        previousSession = sessionInstance.get(null);
        previousRefresher = tokenRefresher.get(null);
        inMemory = Room.inMemoryDatabaseBuilder(ctx, PerazimDatabase.class)
                .allowMainThreadQueries()
                .build();
        databaseInstance.set(null, inMemory);
        sessionInstance.set(null, null);
    }

    @After
    public void restoreSharedState() throws Exception {
        tokenRefresher.set(null, previousRefresher);
        sessionInstance.set(null, previousSession);
        databaseInstance.set(null, previousDatabase);
        inMemory.close();
    }

    @Test
    public void levelOneOpensWithHintAndShuffleButtons() {
        Activity activity = Robolectric.buildActivity(Activity.class).create().start().resume().get();
        SharedPreferences prefs = ApplicationProvider.getApplicationContext()
                .getSharedPreferences("vine_words_level_one_test", 0);
        GameContext ctx = new GameContext(activity, () -> { }, prefs, "", () -> true, () -> { });

        VineWordsDialog.show(ctx);
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull("Vine Words picker did not open", dialog);

        Button play = findButton(dialog.getWindow().getDecorView(), "Play level 1");
        assertNotNull("Play level 1 button is missing", play);
        play.performClick();

        View playScreen = dialog.getWindow().getDecorView();
        assertNotNull("Hint button is missing on Level 1", findButton(playScreen, "Hint"));
        assertNotNull("Shuffle button is missing on Level 1", findButton(playScreen, "Shuffle"));
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field found = type.getDeclaredField(name);
        found.setAccessible(true);
        return found;
    }

    private static Button findButton(View root, String label) {
        if (root instanceof Button && label.equals(((Button) root).getText().toString())) {
            return (Button) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                Button found = findButton(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }
}
