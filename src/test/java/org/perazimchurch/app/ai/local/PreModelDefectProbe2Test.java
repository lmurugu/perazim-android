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
 * Probe 2, not a regression test: PreModel.decide output after the defect fixes, for new phrasings of the alias defect and the
 * commentary and reference-substitution defect, plus named creed, named dictionary and Bible controls. Nothing is asserted here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreModelDefectProbe2Test {

    @Test
    public void writeDefectOutputsAfterFix() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String[] aliases = {
                "Please show Exod 3:14 to me.",
                "Look up Lev 19:18 for me.",
                "What does Phil 4:6 say?",
                "Show Rom 12:2 please.",
                "Read 2 Cor 5:17 aloud.",
                "Quote Eccl 3:1 for me.",
                "Read Jude 3 please.",
                "Read Mk 1:1 and Jn 1:1 together.",
                "Read Gen 99:1 please.",
                "Read Jn 3 please.",
        };
        String[] commentary = {
                "Matthew Henry's remarks on Romans 8:28, please.",
                "Quote John Wesley's note on John 3:16.",
                "According to Matthew Henry, what is the point of Romans 8:28?",
                "Does the Westminster Creed teach the Sabbath rest?",
                "Look up deacons in the dictionary, please.",
                "According to Philippians 4:6, what should we do with worry?",
                "What does Psalm 91 say about refuge?",
        };
        StringBuilder out = new StringBuilder();
        append(out, "ALIAS DEFECT AFTER FIX, PRE-MODEL (PreModel.decide)", context, aliases);
        append(out, "COMMENTARY, CREED, DICTIONARY AND BIBLE CONTROLS AFTER FIX, PRE-MODEL (PreModel.decide)", context, commentary);
        Path dir = Paths.get("build/probe");
        Files.createDirectories(dir);
        Files.write(dir.resolve("defect-pre-model-after.txt"), out.toString().getBytes(StandardCharsets.UTF_8));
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
