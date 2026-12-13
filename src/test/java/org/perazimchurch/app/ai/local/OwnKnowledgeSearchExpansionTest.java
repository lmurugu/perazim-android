package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import org.perazimchurch.app.BuildConfig;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.perazimchurch.app.ai.guide.BibleFollowUpContext;
import org.perazimchurch.app.ai.remote.ConversationHistory;

import java.util.Collections;
import java.util.List;

/** Retrieval strips task wording and expands a KJV translation synonym without injecting an answer. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OwnKnowledgeSearchExpansionTest {
    @Test
    public void holySpiritForceQuerySearchesHolyGhostInsteadOfViolenceUsesOfForce() {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "A friend asked about holy spirit force. Give a careful comparison only where our sources support it, and cite Scripture separately.";

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context), question,
                Collections.emptyList());

        assertFalse("ambiguous force wording must not rank sexual violence verses",
                passages.stream().anyMatch(p -> p.startsWith("Deuteronomy 22:25:")));
        assertTrue("the KJV calls the topic the Holy Ghost",
                !passages.isEmpty() && passages.stream().allMatch(p -> p.contains("Holy Ghost")));
        assertFalse("the idiom 'gave up the ghost' is not a match for Holy Ghost",
                passages.stream().anyMatch(p -> p.startsWith("Mark 15:37:")));
        assertTrue("the established KJV synonym must count as relevant evidence",
                OwnKnowledge.citesTopicWord(question,
                        Collections.singletonList("The Holy Ghost shall come upon thee.")));
        assertFalse("unrelated force wording must fail relevance checks",
                OwnKnowledge.citesTopicWord(question,
                        Collections.singletonList("the man force her and lie with her")));
    }

    @Test
    public void citationRelevanceIgnoresInstructionWordsAndRequiresTheActualTopic() {
        String worksQuestion = "What does the approved library say about works salvation? Describe it fairly, "
                + "then distinguish that source's claim from the Bible's teaching.";
        assertFalse("generic 'teaching' wording cannot make an unrelated verse look relevant",
                OwnKnowledge.citesTopicWord(worksQuestion,
                        Collections.singletonList("Then came one and told them, saying, they are teaching the people.")));
        assertTrue("a verse that actually names works remains relevant",
                OwnKnowledge.citesTopicWord(worksQuestion,
                        Collections.singletonList("Not of works, lest any man should boast.")));

        String followUpQuestion = "PRIOR EXCHANGE user asked about karma and reincarnation; assistant said Scripture "
                + "teaches something different. CURRENT USER QUESTION: Does the Bible book of Luke connect with that? "
                + "Explain how using relevant evidence, and separate direct text from inference.";
        assertFalse("follow-up scaffolding and a prior topic cannot make an unrelated Thessalonians verse relevant",
                OwnKnowledge.citesTopicWord(followUpQuestion,
                        Collections.singletonList("And the Lord direct your hearts into the love of God.")));
    }

    @Test
    public void instructionPhraseAboutRealLimitsDoesNotSendSearchToVersesAboutState() {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "Explain Penal substitution in the atonement from the Bible and any relevant approved library material. "
                + "Separate direct text from interpretation, and state real limits.";

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context), question,
                Collections.emptyList());

        assertFalse("'state real limits' is answer guidance, not a Scripture topic",
                passages.stream().anyMatch(p -> p.startsWith("Philippians 2:20:")
                        || p.startsWith("Proverbs 27:23:") || p.startsWith("Isaiah 22:19:")));
        assertTrue("the actual topic word should retrieve atonement text",
                passages.stream().anyMatch(p -> p.toLowerCase(java.util.Locale.ROOT).contains("atonement")));
    }

    @Test
    public void askingForAnAnswerDoesNotRetrieveVersesOnlyAboutTheWordAsking() {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "How would you explain Tithing to someone asking in good faith? "
                + "Use relevant evidence and label inference or disagreement.";

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context), question,
                Collections.emptyList());

        assertFalse("a question-writing word must not outrank the topic of tithing",
                passages.stream().anyMatch(p -> p.startsWith("Psalms 78:18:")
                        || p.startsWith("1 Corinthians 10:25:")));
        assertTrue("topic evidence should still be found",
                passages.stream().anyMatch(p -> p.toLowerCase(java.util.Locale.ROOT).contains("tith")));
    }

    @Test
    public void followUpSearchDoesNotUsePreviousAssistantWordsAsBibleEvidenceHints() {
        Context context = ApplicationProvider.getApplicationContext();
        List<ConversationHistory.Turn> history = java.util.Arrays.asList(
                new ConversationHistory.Turn("user", "Explain Nahum 1:7 in its immediate context."),
                new ConversationHistory.Turn("assistant", "Nahum 1:7 is cited here. Shibboleth proves this."));
        String retrievalQuestion = BibleFollowUpContext.retrievalQuestion("How does 1 Kings connect with that?", history);

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context), retrievalQuestion,
                Collections.emptyList());

        assertTrue("prior user reference is freshly reloaded from KJV", passages.stream()
                .anyMatch(p -> p.startsWith("Nahum 1:7:")));
        assertFalse("the previous assistant's Shibboleth wording must not retrieve Judges 12:6", passages.stream()
                .anyMatch(p -> p.startsWith("Judges 12:6:")));
    }

    @Test
    public void bookOnlyFollowUpSearchesTheNamedBookForThePriorTopic() {
        Context context = ApplicationProvider.getApplicationContext();
        List<ConversationHistory.Turn> history = java.util.Arrays.asList(
                new ConversationHistory.Turn("user", "What does Jesus teach about prayer in John 11?"),
                new ConversationHistory.Turn("assistant", "Prayer is part of the scene in John 11:41."));
        String retrievalQuestion = BibleFollowUpContext.retrievalQuestion(
                "Does the Bible book of Luke connect with that?", history);

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context), retrievalQuestion,
                Collections.emptyList());

        assertTrue("fresh KJV evidence for the named book is found", passages.stream()
                .anyMatch(p -> p.startsWith("Luke ")));
        assertTrue("the prior named passage remains separately available as context", passages.stream()
                .anyMatch(p -> p.startsWith("John 11:")));
        assertTrue("broad topic matches are restricted to the named book, except for the explicit prior passage",
                passages.stream().allMatch(p -> p.startsWith("Luke ") || p.startsWith("John 11:")));
    }

    @Test
    public void referenceOnlyFollowUpDerivesConcordanceTermsFromVerifiedPriorVerse() {
        Context context = ApplicationProvider.getApplicationContext();
        List<ConversationHistory.Turn> history = java.util.Arrays.asList(
                new ConversationHistory.Turn("user", "Help me understand Psalm 23:1. Explain the nearby context "
                        + "and cite only the evidence you were given."),
                new ConversationHistory.Turn("assistant", "Psalm 23:1 uses the shepherd image."));
        String retrievalQuestion = BibleFollowUpContext.retrievalQuestion(
                "Does the Bible book of John connect with that?", history);

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context), retrievalQuestion,
                Collections.emptyList());

        assertTrue("the verified prior Psalm verse remains available as context", passages.stream()
                .anyMatch(p -> p.startsWith("Psalms 23:1:")));
        assertTrue("the verified Psalm topic is searched within John", passages.stream()
                .anyMatch(p -> p.startsWith("John 10:") && p.toLowerCase(java.util.Locale.ROOT).contains("shepherd")));
        assertTrue("current-book search does not leak other concordance matches", passages.stream()
                .allMatch(p -> p.startsWith("John ") || p.startsWith("Psalms 23:")));

        try {
            org.json.JSONArray evidence = OfflineKnowledgeStore.retrieve(context,
                    OfflineKnowledgeStore.trustedKeys(context), BuildConfig.VERSION_NAME,
                    System.currentTimeMillis(), retrievalQuestion);
            boolean priorVerseVisible = false;
            boolean currentBookVerseVisible = false;
            boolean currentBookVerseCitable = false;
            for (int i = 0; i < evidence.length(); i++) {
                org.json.JSONObject item = evidence.getJSONObject(i);
                String location = item.optString("location", "");
                if ("Psalms 23:1".equals(location)) priorVerseVisible = true;
                if (location.startsWith("John 10:") && item.optString("text", "").toLowerCase(java.util.Locale.ROOT)
                        .contains("shepherd")) {
                    currentBookVerseVisible = true;
                    currentBookVerseCitable |= item.optBoolean("citationEligible", true);
                }
            }
            assertTrue("governed evidence retrieval must retain the prior verse", priorVerseVisible);
            assertTrue("governed evidence retrieval must surface the new book concordance", currentBookVerseVisible);
            assertTrue("a fresh KJV concordance hit in the requested book must be citable", currentBookVerseCitable);

            String explicitlyCitedFollowUp = BibleFollowUpContext.retrievalQuestion(
                    "Does John 10:11 connect with that?", history);
            org.json.JSONArray explicitlyCitedEvidence = OfflineKnowledgeStore.retrieve(context,
                    OfflineKnowledgeStore.trustedKeys(context), BuildConfig.VERSION_NAME,
                    System.currentTimeMillis(), explicitlyCitedFollowUp);
            boolean currentCitationEligible = false;
            boolean priorCitationEligible = false;
            boolean nearbyUnrequestedCitationEligible = false;
            for (int i = 0; i < explicitlyCitedEvidence.length(); i++) {
                org.json.JSONObject item = explicitlyCitedEvidence.getJSONObject(i);
                String location = item.optString("location", "");
                if ("John 10:11".equals(location)) {
                    currentCitationEligible = item.optBoolean("citationEligible", false);
                }
                if ("Psalms 23:1".equals(location)) {
                    priorCitationEligible = item.optBoolean("citationEligible", false);
                }
                if (("John 10:10".equals(location) || "John 10:12".equals(location))
                        && item.optBoolean("citationEligible", false)) {
                    nearbyUnrequestedCitationEligible = true;
                }
            }
            assertTrue("an explicit citation in the current follow-up is citeable", currentCitationEligible);
            assertTrue("the previous user-cited passage is freshly reloaded and remains citable",
                    priorCitationEligible);
            assertFalse("nearby verses outside the current explicit citation stay context-only",
                    nearbyUnrequestedCitationEligible);
        } catch (Exception failure) {
            throw new AssertionError("governed evidence retrieval failed for a Bible follow-up", failure);
        }
    }

    @Test
    public void relationshipFollowUpIgnoresTaskWordsAndSearchesPriorVerseTermsInNamedBook() {
        Context context = ApplicationProvider.getApplicationContext();
        List<ConversationHistory.Turn> history = java.util.Arrays.asList(
                new ConversationHistory.Turn("user", "Help me understand Hosea 13:3. Explain the nearby context "
                        + "and cite only the evidence you were given."),
                new ConversationHistory.Turn("assistant", "Hosea 13:3 describes a morning cloud and early dew."));
        String retrievalQuestion = BibleFollowUpContext.retrievalQuestion(
                "How does the Bible book of Hebrews relate to that point? Use relevant evidence and mark any inference clearly.",
                history);
        String currentQuestion = "How does the Bible book of Hebrews relate to that point? Use relevant evidence and mark any inference clearly.";

        KjvVerseText kjv = KjvVerseText.load(context);
        List<String> passages = OwnKnowledge.passagesFor(kjv, retrievalQuestion, Collections.emptyList());

        assertTrue("the prior user reference is reloaded from the bundled KJV", passages.stream()
                .anyMatch(p -> p.startsWith("Hosea 13:3:")));
        assertTrue("concordance terms must come from the verified prior KJV text, not task words: " + passages,
                passages.stream().anyMatch(p -> p.startsWith("Hebrews 12:1:")
                        && p.toLowerCase(java.util.Locale.ROOT).contains("cloud")));
        assertTrue("a lowercase instruction word must not make the current book ambiguous", passages.stream()
                .allMatch(p -> p.startsWith("Hosea ") || p.startsWith("Hebrews ")));

        try {
            org.json.JSONArray governed = OfflineKnowledgeStore.retrieve(context,
                    OfflineKnowledgeStore.trustedKeys(context), BuildConfig.VERSION_NAME,
                    System.currentTimeMillis(), retrievalQuestion);
            boolean priorVerseVisible = false;
            boolean crossBookHitVisible = false;
            boolean crossBookHitCitable = false;
            for (int i = 0; i < governed.length(); i++) {
                org.json.JSONObject item = governed.getJSONObject(i);
                String location = item.optString("location", "");
                if ("Hosea 13:3".equals(location)) priorVerseVisible = true;
                if ("Hebrews 12:1".equals(location)) {
                    crossBookHitVisible = true;
                    crossBookHitCitable = item.optBoolean("citationEligible", false);
                }
            }
            assertTrue("governed retrieval must retain the prior source verse", priorVerseVisible);
            assertTrue("the current book's verified concordance result must survive the evidence cap", crossBookHitVisible);
            assertTrue("the newly retrieved current-book KJV passage must be citeable", crossBookHitCitable);

            String modelQuestion = BibleFollowUpContext.modelQuestion(currentQuestion, history);
            LocalPrompt.Built prompt = LocalPrompt.buildBounded(modelQuestion,
                    BibleFollowUpContext.modelHistory(currentQuestion, history), governed,
                    org.perazimchurch.app.ai.guide.GuideRuntime.contextFor(context, modelQuestion).text,
                    OwnKnowledge.scriptureEvidenceRule(1, modelQuestion));
            boolean priorVerseShown = false;
            boolean crossBookHitShown = false;
            for (int i = 0; i < prompt.shownEvidence.length(); i++) {
                String location = prompt.shownEvidence.getJSONObject(i).optString("location", "");
                if ("Hosea 13:3".equals(location)) priorVerseShown = true;
                if ("Hebrews 12:1".equals(location)) crossBookHitShown = true;
            }
            assertTrue("the prior verse must survive prompt budgeting", priorVerseShown);
            assertTrue("the verified current-book hit must survive the model prompt budget", crossBookHitShown);
            String safeFallback = OwnKnowledge.scriptureOnlyReplyFromEvidence(prompt.shownEvidence, true, false);
            String rejectedDraftFallback = OnDeviceAi.scriptureFallbackAfterCitationRejection(
                    prompt.shownEvidence, true, true, false);
            assertTrue("follow-up fallback must preserve the exact prior KJV verse",
                    safeFallback != null && safeFallback.contains("Hosea 13:3: Therefore they shall be as the morning cloud"));
            assertTrue("follow-up fallback must preserve the exact current-book KJV verse",
                    safeFallback != null && safeFallback.contains("Hebrews 12:1: Wherefore seeing we also are compassed about"));
            assertTrue("fallback must state that a direct connection was not verified",
                    safeFallback != null && safeFallback.contains("couldn't verify a direct connection"));
            assertEquals("citation rejection must use the same exact-evidence fallback", safeFallback,
                    rejectedDraftFallback);
            assertNull("non-scripture answers must not be converted into a KJV-only fallback",
                    OnDeviceAi.scriptureFallbackAfterCitationRejection(prompt.shownEvidence, false, true, false));
            assertFalse("fallback must not substitute broad Hebrews draft references",
                    safeFallback != null && safeFallback.contains("Hebrews 1:1:"));
        } catch (Exception failure) {
            throw new AssertionError("governed cross-book evidence retrieval failed", failure);
        }
    }

    @Test
    public void inflectedQuestionTermsMatchVerbatimKjvForms() {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "What does the Bible say about tithing?";

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context), question,
                Collections.emptyList());

        assertTrue("tithing should find exact KJV occurrences of tithes", passages.stream()
                .anyMatch(p -> p.toLowerCase(java.util.Locale.ROOT).contains("tithes")));
        assertTrue("morphologically matching KJV evidence can support the query",
                OwnKnowledge.citesTopicWord(question,
                        Collections.singletonList("Bring ye all the tithes into the storehouse.")));
        assertFalse("the morphology match must still reject unrelated verses",
                OwnKnowledge.citesTopicWord(question,
                        Collections.singletonList("The people heard the words of the king.")));
    }

    @Test
    public void ordinaryBookTopicSearchDoesNotReturnMatchesFromOtherBooks() {
        Context context = ApplicationProvider.getApplicationContext();

        List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(context),
                "What does Luke say about prayer?", Collections.emptyList());

        assertFalse("the topic has matches in the named book", passages.isEmpty());
        assertTrue("a named book scopes general word search", passages.stream().allMatch(p -> p.startsWith("Luke ")));
    }

    @Test
    public void scriptureAnswerPromptsStateOneWordLimitIncludingCitationsAcrossTasks() {
        String general = OwnKnowledge.scriptureEvidenceRule(1);
        String comparison = OwnKnowledge.scriptureEvidenceRule(2, "Compare John 1:1 and John 1:14.");
        String context = OwnKnowledge.scriptureEvidenceRule(2, "Explain John 3:16 in its immediate context.");

        assertTrue(general.contains("under 60 words including citations"));
        assertTrue(comparison.contains("under 60 words total including citations"));
        assertTrue(context.contains("under 60 words total including citations"));
        assertTrue(general.contains("quote it only when exact wording is requested"));
    }
}
