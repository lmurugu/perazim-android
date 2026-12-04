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
 * On-device notes the user keeps for their own reference (validation prototype, 2 Dec). Notes are stored only in the app's
 * private files directory, one JSON object per line. Each note can be deleted, and deleteAll removes them all. Nothing is sent.
 */
public final class NotesStore {
    private static final String FILE_NAME = "guide-notes.jsonl";

    /** One note. */
    public static final class Note {
        public final String id;
        public final String text;
        public final long createdAtMillis;

        Note(String id, String text, long createdAtMillis) {
            this.id = id;
            this.text = text;
            this.createdAtMillis = createdAtMillis;
        }
    }

    private final File file;

    public NotesStore(File directory) {
        this.file = new File(directory, FILE_NAME);
    }

    /** Adds a note. The text is stored as given; blank text is rejected. */
    public synchronized Note add(String text, long nowMillis) throws IOException {
        String clean = text == null ? "" : text.trim();
        if (clean.isEmpty()) throw new IllegalArgumentException("A note needs text.");
        Note note = new Note(UUID.randomUUID().toString(), clean, nowMillis);
        List<Note> all = list();
        all.add(note);
        write(all);
        return note;
    }

    /** All notes, oldest first. */
    public synchronized List<Note> list() throws IOException {
        List<Note> notes = new ArrayList<>();
        if (!file.isFile()) return notes;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                try {
                    JSONObject o = new JSONObject(line);
                    notes.add(new Note(o.getString("id"), o.getString("text"), o.getLong("createdAtMillis")));
                } catch (JSONException e) {
                    throw new IOException("Notes file is damaged; no note was changed.", e);
                }
            }
        }
        return notes;
    }

    /** Deletes one note. Returns false when no note has that id. */
    public synchronized boolean delete(String id) throws IOException {
        List<Note> all = list();
        List<Note> kept = new ArrayList<>();
        for (Note n : all) if (!n.id.equals(id)) kept.add(n);
        if (kept.size() == all.size()) return false;
        write(kept);
        return true;
    }

    /** Deletes every note. */
    public synchronized void deleteAll() throws IOException {
        if (file.isFile() && !file.delete()) throw new IOException("Could not delete the notes file.");
    }

    private void write(List<Note> notes) throws IOException {
        File tmp = new File(file.getParentFile(), FILE_NAME + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Note n : notes) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("id", n.id);
                    o.put("text", n.text);
                    o.put("createdAtMillis", n.createdAtMillis);
                    w.write(o.toString());
                    w.write('\n');
                } catch (JSONException e) {
                    throw new IOException("Could not encode a note.", e);
                }
            }
        }
        if (file.isFile() && !file.delete()) throw new IOException("Could not replace the notes file.");
        if (!tmp.renameTo(file)) throw new IOException("Could not save the notes file.");
    }
}
