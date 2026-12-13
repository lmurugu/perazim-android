package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OnDeviceAiModelStorageTest {
    @Test
    public void userCanRemoveOnlyTheOptionalModelAndPartialFile() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File model = OnDeviceAi.modelFile(context);
        File parent = model.getParentFile();
        assertTrue(parent.isDirectory() || parent.mkdirs());
        File partial = new File(model.getPath() + ".part");
        try (FileOutputStream output = new FileOutputStream(model)) { output.write(new byte[]{1, 2, 3}); }
        try (FileOutputStream output = new FileOutputStream(partial)) { output.write(new byte[]{4, 5}); }

        assertTrue(OnDeviceAi.hasModelFiles(context));
        assertTrue(OnDeviceAi.removeModelFiles(context));
        assertFalse(model.exists());
        assertFalse(partial.exists());
        assertFalse(OnDeviceAi.hasModelFiles(context));
    }
}
