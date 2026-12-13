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
 * Probe, not a regression test: writes what PreModel.decide displays for named-commentary and Bible-control inputs, and for the
 * Patch 1 demonstration prompts, so the outputs can be read verbatim. Output goes to build/probe; nothing is asserted here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreModelProbeTest {

    @Test
    public void writeDecideOutputs() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String[] commentary = {
                "What does Matthew Henry say about Romans 8:28?",
                "What does Wesley's notes say about John 3:16?",
                "According to Matthew Henry, what is Romans 8:28 about?",
                "According to Romans 8:28, what does God work together?",
                "What does Psalm 23 say about the shepherd?",
                "What does the dictionary say about deacons?",
                "How should a church care for widows, according to Acts 6 and 1 Timothy 5?",
                "What does the Apostles' Creed say about the resurrection?",
        };
        String[] patch1 = {
                "Compare that with Romans 4:3.",
                "Quote that verse again.",
                "Compare John 1:1 and John 3:16.",
                "Read Gen 1:1 for me.",
                "Read Ps 23:1 and then Psalm 2:1.",
                "Read 1 Cor 13:4 and Song of Songs 2:4.",
                "Read John 99:1.",
                "Read Jn 3 for me.",
                "Read 1 John 3:16.",
                "Some say the Bible contradicts itself about the order of creation. Genesis 1:1 and John 1:1 both seem to matter. How should I answer?",
                "The Bible contradicts itself about the order of creation.",
                "In which chapter of Leviticus is the law about the scapegoat on the Day of Atonement?",
        };
        StringBuilder out = new StringBuilder();
        append(out, "NAMED COMMENTARY AND BIBLE CONTROLS", context, commentary);
        append(out, "PATCH 1 DEMONSTRATION PROMPTS (decide-level, no history)", context, patch1);
        Path dir = Paths.get("build/probe");
        Files.createDirectories(dir);
        Files.write(dir.resolve("decide-outputs.txt"), out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void append(StringBuilder out, String heading, Context context, String[] inputs) {
        out.append("=== ").append(heading).append(" ===\n");
        for (String input : inputs) {
            PreModel.Decision decision = PreModel.decide(context, input);
            out.append("INPUT: ").append(input).append('\n');
            out.append("ROUTE: ").append(decision == null ? "null (no pre-model route; model or evidence path)" : decision.status).append('\n');
            out.append("TEXT:\n").append(decision == null ? "(none)" : decision.answer).append("\n----\n");
        }
    }
}
