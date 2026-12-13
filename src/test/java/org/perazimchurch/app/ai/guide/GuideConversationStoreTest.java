package org.perazimchurch.app.ai.guide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import org.junit.Test;
import org.perazimchurch.app.ai.remote.ConversationHistory;
import org.perazimchurch.app.ai.local.ReplyProvenance;

public class GuideConversationStoreTest {

    @Test
    public void transcriptAndSafeModelContextSurviveReopenEncrypted() throws Exception {
        File dir = GuideTestSupport.tempDir();
        GuideVault vault = new GuideVault(dir, GuideTestSupport.testCipher());
        GuideConversationStore first = new GuideConversationStore(vault);
        first.append("user", "Where is Satan cast down?", null, 123L);
        first.appendWithProvenance("assistant", "Revelation 12:9 (King James Version): “And the great dragon was cast out.”",
                ReplyProvenance.modelAnswer("qwen-answer", Collections.singletonList("Revelation 12:9"),
                        true, false, Collections.singletonList("verified-citations")), 124L);
        first.addModelExchange("Where is Satan cast down?", "Revelation 12:9 is relevant.");

        GuideConversationStore reopened = new GuideConversationStore(vault);
        assertEquals(2, reopened.messages().size());
        assertEquals("Where is Satan cast down?", reopened.messages().get(0).text);
        assertEquals("Model · Qwen, from approved sources", reopened.messages().get(1).badge);
        assertEquals(ReplyProvenance.Layer.MODEL_COMPOSED, reopened.messages().get(1).provenance.layer);
        assertEquals(2, reopened.modelTurns().size());
        assertEquals("Revelation 12:9 is relevant.", reopened.modelTurns().get(1).text);

        String ciphertext = new String(Files.readAllBytes(new File(dir, GuideConversationStore.FILE).toPath()), "UTF-8");
        assertFalse(ciphertext.contains("Where is Satan cast down?"));
        assertFalse(ciphertext.contains("Revelation 12:9 is relevant."));
    }

    @Test
    public void publicBibleAnswerAboutGriefStaysPairedAndSupportsAFollowUp() throws Exception {
        File dir = GuideTestSupport.tempDir();
        GuideVault vault = new GuideVault(dir, GuideTestSupport.testCipher());
        GuideConversationStore first = new GuideConversationStore(vault);
        String question = "Why did Jesus weep in John 11?";
        String answer = "John says Jesus saw the mourners weeping, was troubled, and shared their grief. This is a reasonable inference from John 11:33–36.";
        assertTrue(GuideConversationPrivacy.mayRetain(question));
        assertTrue(GuideConversationPrivacy.mayRetainBibleAnswer(question, answer));
        first.append("user", question, null, 1L);
        first.addBibleLookupExchange(question, answer);
        first.append("assistant", answer, "Bible lookup · KJV", 2L);
        assertEquals(2, first.messages().size());

        GuideConversationStore reopened = new GuideConversationStore(vault);
        assertEquals(2, reopened.messages().size());
        assertEquals(question, reopened.messages().get(0).text);
        assertEquals(answer, reopened.messages().get(1).text);
        assertEquals(2, reopened.modelTurns().size());
        assertEquals(answer, reopened.modelTurns().get(1).text);
    }

    @Test
    public void unsafeQuestionStillCannotPersistEvenWithBibleLookupBadge() throws Exception {
        GuideConversationStore store = new GuideConversationStore(
                new GuideVault(GuideTestSupport.tempDir(), GuideTestSupport.testCipher()));
        String question = "I feel hopeless about my grief; what does the Bible say?";
        String answer = "John 11:35 says, Jesus wept.";
        store.append("user", question, null, 1L);
        store.addBibleLookupExchange(question, answer);
        store.append("assistant", answer, "Bible lookup · KJV", 2L);
        assertTrue(store.messages().isEmpty());
        assertTrue(store.modelHistoryIsEmpty());
    }

    @Test
    public void checkedBibleFollowUpRemainsVisibleAndAvailableAfterRestart() throws Exception {
        File dir = GuideTestSupport.tempDir();
        GuideVault vault = new GuideVault(dir, GuideTestSupport.testCipher());
        GuideConversationStore first = new GuideConversationStore(vault);
        first.append("user", "What does that show?", null, 1L);
        String answer = "John 11:36 connects the tears with Jesus' love for Lazarus. This is a careful reading of the scene.";
        first.addBibleLookupExchange("What does that show?", answer);
        first.append("assistant", answer, "Bible follow-up · Qwen · Offline", 2L);

        GuideConversationStore reopened = new GuideConversationStore(vault);
        assertEquals(2, reopened.messages().size());
        assertEquals(answer, reopened.messages().get(1).text);
        assertEquals(2, reopened.modelTurns().size());
        assertEquals(answer, reopened.modelTurns().get(1).text);
    }

    @Test
    public void clearingModelContextKeepsVisibleTranscriptButClearConversationRemovesBoth() throws Exception {
        File dir = GuideTestSupport.tempDir();
        GuideVault vault = new GuideVault(dir, GuideTestSupport.testCipher());
        GuideConversationStore store = new GuideConversationStore(vault);
        store.append("user", "What does Romans 8 mean?", null, 1L);
        store.addModelExchange("What does Romans 8 mean?", "A checked answer.");

        store.clearModelHistory();
        GuideConversationStore afterContextClear = new GuideConversationStore(vault);
        assertEquals(1, afterContextClear.messages().size());
        assertTrue(afterContextClear.modelHistoryIsEmpty());

        afterContextClear.clearConversation();
        assertTrue(new GuideConversationStore(vault).messages().isEmpty());
        assertTrue(new GuideConversationStore(vault).modelHistoryIsEmpty());
        assertFalse(new File(dir, GuideConversationStore.FILE).exists());
    }

    @Test
    public void sensitiveExchangeIsNeverSavedOrAddedToModelContext() throws Exception {
        File dir = GuideTestSupport.tempDir();
        GuideVault vault = new GuideVault(dir, GuideTestSupport.testCipher());
        GuideConversationStore store = new GuideConversationStore(vault);
        store.append("user", "I want to die", null, 1L);
        store.addModelExchange("I want to die", "Please reach out to a trusted person now.");
        assertTrue(store.modelHistoryIsEmpty());
        assertTrue(store.messages().isEmpty());
        store.append("assistant", "Please reach out to a trusted person now.", "built-in", 2L);
        assertTrue(store.messages().isEmpty());

        GuideConversationStore reopened = new GuideConversationStore(vault);
        assertTrue(reopened.modelTurns().isEmpty());
        assertTrue(reopened.messages().isEmpty());
    }

    @Test
    public void personalAppActivityAndPastoralContentNeverPersist() throws Exception {
        GuideConversationStore store = new GuideConversationStore(
                new GuideVault(GuideTestSupport.tempDir(), GuideTestSupport.testCipher()));
        store.append("user", "What are my Bible notes?", null, 1L);
        store.append("assistant", "Your notes are available in the Bible tab.", null, 2L);
        store.addModelExchange("What are my Bible notes?", "Your notes are available in the Bible tab.");
        store.append("user", "My friend experienced abuse.", null, 3L);
        store.append("assistant", "I'm sorry this happened.", null, 4L);
        assertTrue(store.messages().isEmpty());
        assertTrue(store.modelHistoryIsEmpty());
    }

    @Test
    public void transcriptIsBoundedToLatestMessages() throws Exception {
        GuideConversationStore store = new GuideConversationStore(
                new GuideVault(GuideTestSupport.tempDir(), GuideTestSupport.testCipher()));
        for (int i = 0; i < GuideConversationStore.MAX_MESSAGES + 3; i++) {
            store.append("user", "message " + i, null, i);
        }
        assertEquals(GuideConversationStore.MAX_MESSAGES, store.messages().size());
        assertEquals("message 3", store.messages().get(0).text);
        assertEquals(Collections.emptyList(), store.modelTurns());
    }
}
