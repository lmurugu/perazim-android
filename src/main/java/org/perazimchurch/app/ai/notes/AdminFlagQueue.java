package org.perazimchurch.app.ai.notes;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * A question the user chose to flag for the admin (validation prototype, 2 Dec). Flagging is the user's own action. Flags are
 * queued in the app's private files directory and are never sent by this class.
 */
public final class AdminFlagQueue {
    private static final String FILE_NAME = "admin-flags.jsonl";

    /** One queued flag. */
    public static final class Flag {
        public final String id;
        public final String question;
        public final String reason;
        public final long createdAtMillis;

        Flag(String id, String question, String reason, long createdAtMillis) {
            this.id = id;
            this.question = question;
            this.reason = reason;
            this.createdAtMillis = createdAtMillis;
        }
    }

    private final File file;

    public AdminFlagQueue(File directory) {
        this.file = new File(directory, FILE_NAME);
    }

    /** Queues a flag the user has chosen to add. Blank questions are rejected. */
    public synchronized Flag add(String question, String reason, long nowMillis) throws IOException {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty()) throw new IllegalArgumentException("A flag needs the question.");
        Flag flag = new Flag(UUID.randomUUID().toString(), q, reason == null ? "" : reason.trim(), nowMillis);
        List<Flag> all = list();
        all.add(flag);
        write(all);
        return flag;
    }

    /** All queued flags, oldest first. */
    public synchronized List<Flag> list() throws IOException {
        List<Flag> flags = new ArrayList<>();
        if (!file.isFile()) return flags;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                try {
                    JSONObject o = new JSONObject(line);
                    flags.add(new Flag(o.getString("id"), o.getString("question"), o.optString("reason", ""),
                            o.getLong("createdAtMillis")));
                } catch (JSONException e) {
                    throw new IOException("Flag queue is damaged; no flag was changed.", e);
                }
            }
        }
        return flags;
    }

    /** Removes one flag the user no longer wants queued. Returns false when no flag has that id. */
    public synchronized boolean remove(String id) throws IOException {
        List<Flag> all = list();
        List<Flag> kept = new ArrayList<>();
        for (Flag f : all) if (!f.id.equals(id)) kept.add(f);
        if (kept.size() == all.size()) return false;
        write(kept);
        return true;
    }

    private void write(List<Flag> flags) throws IOException {
        File tmp = new File(file.getParentFile(), FILE_NAME + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Flag f : flags) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("id", f.id);
                    o.put("question", f.question);
                    o.put("reason", f.reason);
                    o.put("createdAtMillis", f.createdAtMillis);
                    w.write(o.toString());
                    w.write('\n');
                } catch (JSONException e) {
                    throw new IOException("Could not encode a flag.", e);
                }
            }
        }
        if (file.isFile() && !file.delete()) throw new IOException("Could not replace the flag file.");
        if (!tmp.renameTo(file)) throw new IOException("Could not save the flag file.");
    }
}
