package org.perazimchurch.app.ai.guide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;

public class GuideAnswerCacheTest {
    private static final long NOW = 10_000_000L;

    @Test
    public void checkedAnswerPersistsForExactPromptOnlyAndIsEncrypted() throws Exception {
        File dir = GuideTestSupport.tempDir();
        GuideVault vault = new GuideVault(dir, GuideTestSupport.testCipher());
        GuideAnswerCache first = new GuideAnswerCache(vault);
        String prompt = "question + current guide + exact KJV evidence";
        first.put(prompt, "Where in the Bible is Satan cast down?", "Revelation 12:9 (KJV)", NOW);

        GuideAnswerCache reopened = new GuideAnswerCache(vault);
        assertEquals("Revelation 12:9 (KJV)", reopened.get(prompt,
                "Where in the Bible is Satan cast down?", NOW + 1));
        assertNull(reopened.get(prompt + " changed evidence", "Where in the Bible is Satan cast down?", NOW + 1));
        String ciphertext = new String(Files.readAllBytes(new File(dir, GuideAnswerCache.FILE).toPath()), "UTF-8");
        assertFalse(ciphertext.contains("Revelation 12:9"));
        assertFalse(ciphertext.contains(prompt));
        reopened.remove(prompt);
        assertNull(reopened.get(prompt, "Where in the Bible is Satan cast down?", NOW + 2));
    }

    @Test
    public void sensitiveAndContextualFollowUpsAreNotCached() throws Exception {
        GuideAnswerCache cache = new GuideAnswerCache(
                new GuideVault(GuideTestSupport.tempDir(), GuideTestSupport.testCipher()));
        cache.put("prompt", "I want to die", "sensitive answer", NOW);
        cache.put("prompt2", "What about him?", "contextual answer", NOW);
        assertNull(cache.get("prompt", "I want to die", NOW + 1));
        assertNull(cache.get("prompt2", "What about him?", NOW + 1));
        assertFalse(GuideAnswerCache.isCacheableQuestion("Continue from there"));
        assertFalse(GuideAnswerCache.isCacheableQuestion("What does it mean?"));
        assertFalse(GuideAnswerCache.isCacheableQuestion("What does this passage mean?"));
        assertFalse(GuideAnswerCache.isCacheableQuestion("What are my Bible notes?"));
        assertFalse(GuideAnswerCache.isCacheableQuestion("My friend experienced abuse."));
        assertTrue(GuideAnswerCache.isCacheableQuestion("Where in the Bible is it written that Satan was cast down?"));
        assertTrue(GuideAnswerCache.isCacheableQuestion("Why did God harden Pharaoh’s heart?"));
    }

    @Test
    public void expiredEntriesAreDiscarded() throws Exception {
        GuideAnswerCache cache = new GuideAnswerCache(
                new GuideVault(GuideTestSupport.tempDir(), GuideTestSupport.testCipher()));
        cache.put("stable prompt", "What does Romans 8 say?", "Romans 8 (KJV)", NOW);
        assertNull(cache.get("stable prompt", "What does Romans 8 say?",
                NOW + GuideAnswerCache.MAX_AGE_MILLIS + 1));
    }
}
