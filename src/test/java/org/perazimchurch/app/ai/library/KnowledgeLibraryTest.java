package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;

/** Host checks for the knowledge library: every file loads, hashes match, and fail-closed rules hold. */
public class KnowledgeLibraryTest {

    private static final File LIB = new File("src/main/assets/ai/library");

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static String sha256(File f) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    @Test
    public void everyFileInTheIndexLoadsAndHashesMatch() throws Exception {
        JSONObject index = new JSONObject(read(new File(LIB, "INDEX.json")));
        JSONArray parts = index.getJSONArray("parts");
        Set<String> indexedPaths = new HashSet<>();
        for (int p = 0; p < parts.length(); p++) {
            JSONArray list = parts.getJSONObject(p).getJSONArray("files");
            for (int i = 0; i < list.length(); i++) {
                JSONObject entry = list.getJSONObject(i);
                String relativePath = entry.getString("path");
                assertTrue("duplicate index path " + relativePath, indexedPaths.add(relativePath));
                File file = new File(LIB, relativePath);
                assertTrue("missing " + file, file.isFile());
                // Every knowledge file must parse as JSON.
                String body = read(file);
                if (body.trim().startsWith("{")) new JSONObject(body);
                assertEquals("hash of " + file.getName(), entry.getString("sha256"), sha256(file));
            }
        }
        Set<String> actualPaths = new HashSet<>();
        try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(LIB.toPath())) {
            paths.filter(Files::isRegularFile)
                    .map(LIB.toPath()::relativize)
                    .map(path -> path.toString().replace(File.separatorChar, '/'))
                    .filter(path -> !"INDEX.json".equals(path))
                    .forEach(actualPaths::add);
        }
        assertEquals("every source library file must appear in the generated index", actualPaths, indexedPaths);
    }

    @Test
    public void doctrineRegisterHoldsNoPositionTextAndOnlyKnownStatuses() throws Exception {
        JSONArray topics = new JSONObject(read(new File(LIB, "doctrine/positions.json"))).getJSONArray("topics");
        for (int i = 0; i < topics.length(); i++) {
            JSONObject topic = topics.getJSONObject(i);
            String status = topic.getString("status");
            assertTrue("status " + status,
                    status.equals("APPROVED") || status.equals("APPROVED_LEVI") || status.equals("UNDER_REVIEW")
                            || status.equals("UNDECIDED") || status.equals("DRAFT_PENDING_LEVI"));
            // Fail-closed: no content file is attached to any topic yet, and every draft stays pending.
            assertTrue(topic.isNull("contentFile"));
            if (topic.has("draft")) {
                assertEquals("DRAFT_PENDING_LEVI", topic.getJSONObject("draft").getString("status"));
            }
            assertFalse(topic.has("approvedText"));
        }
    }

    @Test
    public void doctrineEntriesAreApprovedByLevelAndCarryTheirVerses() throws Exception {
        JSONArray entries = new JSONObject(read(new File(LIB, "doctrine/entries.json"))).getJSONArray("entries");
        assertEquals(4, entries.length());
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            assertEquals("APPROVED_LEVI", entry.getString("status"));
            assertEquals("Levi", entry.getJSONObject("approval").getString("approver"));
            assertFalse(entry.has("approvedText"));
            assertTrue(entry.getJSONArray("verses").length() > 0);
        }
    }

    @Test
    public void onlyApprovedSourcesAreUsableByTheGuide() throws Exception {
        JSONArray sources = new JSONObject(read(new File(LIB, "sources/register.json"))).getJSONArray("sources");
        int approved = 0;
        for (int i = 0; i < sources.length(); i++) {
            JSONObject s = sources.getJSONObject(i);
            if (s.getString("status").equals("APPROVED_FOR_GUIDE")) approved++;
            else assertFalse(s.getString("id"), s.getString("status").equals("APPROVED_FOR_GUIDE"));
        }
        JSONArray approvedIds = new JSONObject(read(new File("src/main/assets/reference/approvals.json")))
                .getJSONArray("approvedSourceIds");
        assertEquals("the register and approval list must stay aligned", approvedIds.length(), approved);
    }

    @Test
    public void kenyaContactsOnlyUseRecordedStatuses() throws Exception {
        JSONArray rows = new JSONObject(read(new File(LIB, "kenya/crisis-contacts.json"))).getJSONArray("rows");
        for (int i = 0; i < rows.length(); i++) {
            String status = rows.getJSONObject(i).getString("status");
            assertTrue(status, status.equals("VERIFIED") || status.equals("PARTLY_VERIFIED")
                    || status.equals("UNCONFIRMED_CURRENT") || status.equals("LISTED_IN_RECORD"));
        }
    }
}
