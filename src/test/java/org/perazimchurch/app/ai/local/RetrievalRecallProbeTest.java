package org.perazimchurch.app.ai.local;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
    private static final String BASE = "/home/murugu/Android/codex-handover/ai-review-2026-12-01/fix4-context-grammar/review/row8-binding-fix";

    @Test
    public void writeCandidates() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        writeFor(c, "devset/dev30-usable-v1.jsonl", "retrieval/candidates-current.jsonl");
        writeFor(c, "devset/heldout-30-v1.jsonl", "retrieval/candidates-heldout-current.jsonl");
    }

    private static void writeFor(Context c, String input, String output) throws Exception {
        List<String> lines = Files.readAllLines(Paths.get(BASE, input), StandardCharsets.UTF_8);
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
        Files.write(Paths.get(BASE, output), out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
