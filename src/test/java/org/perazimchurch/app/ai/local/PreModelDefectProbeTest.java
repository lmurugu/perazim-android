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
 * Probe, not a regression test: writes what PreModel.decide returns for new phrasings of the two defects (alias recognition,
 * and fixed-text reference substitution). Output goes to build/probe; nothing is asserted here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreModelDefectProbeTest {

    @Test
    public void writeDefectOutputs() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String[] aliases = {
                "Show me Exod 20:3 please.",
                "Quote Lev 19:18 for me.",
                "Read Phil 4:13.",
                "Give me Heb 11:1.",
                "What is in Rom 8:28?",
                "Please read 1 Cor 13:4 only.",
                "Read Jn 3:16 please.",
                "Read Deut 6:4 and then Matt 5:3.",
                "Show me Song of Songs 4:1.",
                "Read Ex 3:14.",
        };
        String[] henry = {
                "What does Matthew Henry say about Psalm 23:1?",
                "Matthew Henry's view on John 1:1, please.",
                "According to Matthew Henry, what is Ephesians 2:8 about?",
                "What does Matthew Henry comment on about prayer?",
                "Matthew Henry on Hebrews 11:1, what does he write?",
                "What did Matthew Henry write about Luke 15:11?",
        };
        StringBuilder out = new StringBuilder();
        append(out, "ALIAS DEFECT, PRE-MODEL (PreModel.decide)", context, aliases);
        append(out, "REFERENCE SUBSTITUTION, PRE-MODEL (PreModel.decide)", context, henry);
        Path dir = Paths.get("build/probe");
        Files.createDirectories(dir);
        Files.write(dir.resolve("defect-pre-model.txt"), out.toString().getBytes(StandardCharsets.UTF_8));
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
