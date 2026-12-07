package org.perazimchurch.app.ai.local;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Probe, not a regression test: PreModel.decide output for multi-reference questions (valid, invalid, duplicate, range, reversed,
 * aliases). Nothing is asserted here; the outputs go to build/probe.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreModelMultiRefProbeTest {

    @Test
    public void writeMultiReferenceOutputs() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String[] inputs = {
                "Read Genesis 1:1 and John 99:1.",
                "Please read Luke 2:1 and Luke 2:2 for me.",
                "Read Rom 3:23, Rom 6:23 and Eph 2:8 for me.",
                "Read Psalm 1:1 and Psalm 2:1 together.",
                "Give me John 3:16-17 and Romans 8:28.",
                "Read John 3:16 and then John 3:16 once more.",
                "Read Acts 99:1 and Joel 99:1 for me.",
                "Read Genesis 1:1, John 3:16 and Genesis 1:1.",
                "Read Gen 1:1, Jn 3:16 and Rev 22:21.",
                "Read Rev 22:21 and Gen 1:1.",
        };
        StringBuilder out = new StringBuilder();
        out.append("=== MULTI-REFERENCE, PRE-MODEL (PreModel.decide), after the fix ===\n");
        for (String input : inputs) {
            PreModel.Decision decision = PreModel.decide(context, input);
            out.append("INPUT: ").append(input).append('\n');
            out.append("ROUTE: ").append(decision == null ? "null (no pre-model route; model or evidence path)" : decision.status).append('\n');
            out.append("TEXT:\n").append(decision == null ? "(none)" : decision.answer).append("\n----\n");
        }
        Path dir = Paths.get("build/probe");
        Files.createDirectories(dir);
        Files.write(dir.resolve("multiref-pre-model.txt"), out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
