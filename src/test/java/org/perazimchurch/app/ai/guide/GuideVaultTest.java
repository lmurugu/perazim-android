package org.perazimchurch.app.ai.guide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.Test;

public class GuideVaultTest {

    @Test
    public void replacingVaultDataKeepsTheLastCompleteValue() throws Exception {
        File dir = GuideTestSupport.tempDir();
        GuideVault vault = new GuideVault(dir, GuideTestSupport.testCipher());
        vault.write("transcript.bin", "first complete transcript");
        vault.write("transcript.bin", "second complete transcript");
        assertEquals("second complete transcript", vault.read("transcript.bin"));
        assertTrue(new File(dir, "transcript.bin").isFile());
    }
}
