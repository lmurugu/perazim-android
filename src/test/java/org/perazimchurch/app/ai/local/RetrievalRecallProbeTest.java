package org.perazimchurch.app.ai.local;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Retrieval-only probe (2 Dec): the bundled KJV candidates the pipeline uses for each frozen question. Asserts nothing. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RetrievalRecallProbeTest {
    private static final Path FIXTURES = Paths.get("tools/ai-eval/row8-frozen/devset");
    private static final Path REPORTS = Paths.get("build/reports/ai-eval/retrieval-recall");

    @Test
    public void writeCandidates() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        writeFor(c, "dev30-usable-v1.jsonl", "candidates-current.jsonl");
        writeFor(c, "heldout-30-v1.jsonl", "candidates-heldout-current.jsonl");
    }

    private static void writeFor(Context c, String input, String output) throws Exception {
        List<String> lines = Files.readAllLines(FIXTURES.resolve(input), StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            JSONObject q = new JSONObject(line);
            String prompt = q.getString("prompt");
            JSONArray items = LocalScriptureRetriever.retrieveVerifiedBundledKjv(c, prompt);
            JSONArray locs = new JSONArray();
            for (int i = 0; i < items.length(); i++) locs.put(items.getJSONObject(i).optString("location"));
            JSONObject row = new JSONObject();
            row.put("id", q.getString("id"));
            row.put("prompt", prompt);
            row.put("candidates", locs);
            out.append(row.toString()).append('\n');
        }
        Files.createDirectories(REPORTS);
        Files.write(REPORTS.resolve(output), out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
