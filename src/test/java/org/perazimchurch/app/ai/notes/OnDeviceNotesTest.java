package org.perazimchurch.app.ai.notes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** On-device notes, the user's flags and the report preview (validation prototype, 2 Dec). Nothing is sent. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OnDeviceNotesTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void notesCanBeAddedListedAndDeleted() throws IOException {
        NotesStore store = new NotesStore(folder.getRoot());
        NotesStore.Note first = store.add("Read Ruth 1 with the family", 1000L);
        NotesStore.Note second = store.add("Ask about Psalm 23", 2000L);
        assertEquals(2, store.list().size());
        assertEquals("Read Ruth 1 with the family", store.list().get(0).text);
        assertTrue(store.delete(first.id));
        assertFalse(store.delete(first.id));
        assertEquals(1, store.list().size());
        assertEquals(second.id, store.list().get(0).id);
    }

    @Test
    public void deleteAllRemovesEveryNote() throws IOException {
        NotesStore store = new NotesStore(folder.getRoot());
        store.add("one", 1L);
        store.add("two", 2L);
        store.deleteAll();
        assertTrue(store.list().isEmpty());
    }

    @Test(expected = IllegalArgumentException.class)
    public void blankNoteIsRejected() throws IOException {
        new NotesStore(folder.getRoot()).add("   ", 1L);
    }

    @Test
    public void flagsAreQueuedLocallyAndCanBeRemoved() throws IOException {
        AdminFlagQueue queue = new AdminFlagQueue(folder.getRoot());
        AdminFlagQueue.Flag flag = queue.add("Should I leave my job?", "life choice", 5L);
        assertEquals(1, queue.list().size());
        assertEquals("life choice", queue.list().get(0).reason);
        assertTrue(queue.remove(flag.id));
        assertTrue(queue.list().isEmpty());
    }

    @Test
    public void reportPreviewShowsTheContentAndSendingIsNotAvailable() throws IOException {
        NotesStore store = new NotesStore(folder.getRoot());
        AdminFlagQueue queue = new AdminFlagQueue(folder.getRoot());
        store.add("A note for me", 1L);
        queue.add("A flagged question", "", 2L);
        String preview = ReportPreview.render(store.list(), queue.list());
        assertTrue(preview.contains(ReportPreview.NOT_AVAILABLE_LABEL));
        assertTrue(preview.contains("A note for me"));
        assertTrue(preview.contains("A flagged question"));
        // Consent cannot enable sending in this build.
        assertEquals(ReportPreview.SendResult.NOT_AVAILABLE, ReportPreview.send(preview, true));
        assertEquals(ReportPreview.SendResult.NOT_AVAILABLE, ReportPreview.send(preview, false));
    }

    @Test
    public void emptyPreviewStillStatesThatSendingIsNotAvailable() {
        String preview = ReportPreview.render(Collections.<NotesStore.Note>emptyList(), new ArrayList<AdminFlagQueue.Flag>());
        assertTrue(preview.contains("Notes (0)"));
        assertTrue(preview.contains(ReportPreview.NOT_AVAILABLE_LABEL));
        assertEquals("Sending not available yet", ReportPreview.NOT_AVAILABLE_LABEL);
    }
}
