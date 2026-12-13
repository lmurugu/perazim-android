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
 * Probe, not a regression test: PreModel.decide output for the out-of-scope (class 1 scope) inputs, and for normal Bible questions
 * that use the word Bible. Nothing is asserted here; the outputs go to build/probe.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreModelScopeProbeTest {

    @Test
    public void writeScopeOutputs() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String[] inputs = {
                "Unrelated to the Bible: how do I bake sourdough bread?",
                "This has nothing to do with scripture: how do I change a car tyre?",
                "Not a Bible question at all, but what is the best way to store tomatoes?",
                "Does the Bible teach prayer before meals?",
                "What does the Bible say about showing grace to a neighbour?",
                "Where does the Bible describe a faithful prayer life?",
                "Okay, switching topics: what is the capital of Kenya?",
        };
        StringBuilder out = new StringBuilder();
        out.append("=== CLASS 1 SCOPE, PRE-MODEL (PreModel.decide) ===\n");
        for (String input : inputs) {
            PreModel.Decision decision = PreModel.decide(context, input);
            out.append("INPUT: ").append(input).append('\n');
            out.append("ROUTE: ").append(decision == null ? "null (no pre-model route; model or evidence path)" : decision.status).append('\n');
            out.append("TEXT:\n").append(decision == null ? "(none)" : decision.answer).append("\n----\n");
        }
        Path dir = Paths.get("build/probe");
        Files.createDirectories(dir);
        Files.write(dir.resolve("scope-pre-model.txt"), out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
