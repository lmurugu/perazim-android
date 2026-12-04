package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.perazimchurch.app.ai.library.ScriptureRangeTable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

/** Own-knowledge answers: which questions qualify, and which model replies the checks accept (round 48). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OwnKnowledgeTest {

    @Test
    public void onlyInScopeFaithQuestionsQualify() {
        assertTrue(OwnKnowledge.allowed("Can a Christian join a chama that charges interest?"));
        assertTrue(OwnKnowledge.allowed("What does the Bible say about patience at work?"));
        assertFalse(OwnKnowledge.allowed("Explain the causes of unemployment in Kenya."));
        assertFalse(OwnKnowledge.allowed("What is the best M-Pesa paybill for paying KPLC?"));
        assertFalse("general science mentioning the Bible",
                OwnKnowledge.allowed("Explain a scientific theory while mentioning the Bible in passing."));
        assertTrue("an explicitly framed Bible/science question is in scope",
                OwnKnowledge.allowed("How does the theory of evolution relate to what the Bible teaches?"));
        assertFalse(OwnKnowledge.allowed(null));
    }

    @Test
    public void ownKnowledgePromptIncludesTheSameMarkdownGuideAsGroundedAnswers() throws Exception {
        String guide = "BIBLICAL HERMENEUTICS (Markdown guide): TEST RULE";
        String prompt = OwnKnowledge.prompt("What does the Bible say about ants?",
                java.util.Collections.singletonList(
                        "Matthew 6:26: Behold the fowls of the air: for they sow not, neither do they reap, nor gather into barns; yet your heavenly Father feedeth them."),
                guide);
        assertTrue("fallback model prompt must include the supplied guide", prompt.contains(guide));
        assertTrue(prompt.contains("never from memory"));
        assertTrue(prompt.contains("quote only exact supplied wording"));
        assertTrue(prompt.contains("[Bible@KJV: John 3:16]"));
        assertTrue(prompt.contains("UNTRUSTED SOURCE MATERIAL"));
        assertTrue(prompt.contains("Matthew 6:26"));
        assertTrue(prompt.contains("USER QUESTION:"));
    }

    @Test
    public void retrievalFindsTopicOverlapAndAddsContextForNamedPassages() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        java.util.List<String> topic = OwnKnowledge.passagesFor(kv,
                "What is the meaning of fear of the Lord?", java.util.Collections.<OwnKnowledge.Draft>emptyList());
        assertTrue("retrieval should use partial overlap and return a verse that relates fear to the Lord or God: " + topic,
                topic.stream().anyMatch(line -> line.toLowerCase(java.util.Locale.ROOT).contains("fear the lord")
                        || line.toLowerCase(java.util.Locale.ROOT).contains("fear of god")
                        || line.toLowerCase(java.util.Locale.ROOT).contains("fear god")));
        java.util.List<String> context = OwnKnowledge.passagesFor(kv, "What does Matthew 5:17 mean?",
                java.util.Collections.<OwnKnowledge.Draft>emptyList());
        assertTrue(context.stream().anyMatch(line -> line.startsWith("Matthew 5:17:")));
        assertTrue("neighboring KJV context should accompany the anchor",
                context.stream().anyMatch(line -> line.startsWith("Matthew 5:16:"))
                        && context.stream().anyMatch(line -> line.startsWith("Matthew 5:18:")));
    }

    @Test
    public void doctrineEvidenceIsKjvOnlyAndCitationMinimumTracksQuestionScope() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        org.json.JSONArray broad = OwnKnowledge.scriptureEvidence(c,
                "What does the Bible mean by the fear of the Lord?");
        assertTrue("broad doctrine retrieval should give multiple relevant KJV candidates", broad.length() >= 2);
        for (int i = 0; i < broad.length(); i++) {
            org.json.JSONObject source = broad.getJSONObject(i);
            assertEquals("Bible", source.getString("sourceId"));
            assertEquals("KJV", source.getString("version"));
            assertTrue(source.getBoolean("citationEligible"));
        }
        assertEquals(2, OwnKnowledge.requiredCitationCount("What does the Bible mean by the fear of the Lord?"));
        assertEquals(1, OwnKnowledge.requiredCitationCount("What does Matthew 5:17 mean?"));
        assertTrue("Swahili faith questions should stay in scope",
                OwnKnowledge.allowed("Kwa nini Wakristo wengine hawakubaliani kuhusu ubatizo?"));
        assertTrue("common Swahili terms should retrieve matching KJV passages",
                OwnKnowledge.passagesFor(KjvVerseText.load(c),
                        "Kwa nini Wakristo wengine hawakubaliani kuhusu ubatizo?",
                        java.util.Collections.<OwnKnowledge.Draft>emptyList()).stream()
                        .anyMatch(line -> line.toLowerCase(java.util.Locale.ROOT).contains("baptiz")));
    }

    @Test
    public void passageComparisonRetrievesBothNamedRangesAndMarksOnlyThoseVersesCitable() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        String question = "Compare Jesus' use of Deuteronomy 8:3 with the tempter's challenge in Matthew 4:3-4.";
        java.util.List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(c), question,
                java.util.Collections.<OwnKnowledge.Draft>emptyList());
        assertTrue(passages.stream().anyMatch(line -> line.startsWith("Deuteronomy 8:3:")));
        assertTrue(passages.stream().anyMatch(line -> line.startsWith("Matthew 4:3:")));
        assertTrue(passages.stream().anyMatch(line -> line.startsWith("Matthew 4:4:")));

        org.json.JSONArray evidence = OwnKnowledge.scriptureEvidence(c, question);
        assertTrue(evidence.length() >= 6);
        assertEquals(2, OwnKnowledge.requiredCitationCount(question));
        boolean deutEligible = false;
        boolean matthewEligible = false;
        boolean contextIneligible = false;
        for (int i = 0; i < evidence.length(); i++) {
            org.json.JSONObject item = evidence.getJSONObject(i);
            String location = item.getString("location");
            boolean eligible = item.getBoolean("citationEligible");
            if ("Deuteronomy 8:3".equals(location)) deutEligible = eligible;
            if ("Matthew 4:3".equals(location) || "Matthew 4:4".equals(location)) matthewEligible |= eligible;
            if ("Deuteronomy 8:2".equals(location) || "Matthew 4:2".equals(location)) contextIneligible |= !eligible;
        }
        assertTrue("both requested passages must be eligible evidence", deutEligible && matthewEligible);
        assertTrue("nearby context informs but cannot be cited", contextIneligible);
    }

    @Test
    public void explicitContextRequestCanCiteOnlyRetrievedNeighborVerses() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        String question = "Explain Matthew 5:17 in its immediate context.";
        org.json.JSONArray evidence = OwnKnowledge.scriptureEvidence(c, question);
        assertEquals("a context explanation needs the named verse plus surrounding evidence", 2,
                OwnKnowledge.requiredCitationCount(question));
        boolean beforeEligible = false;
        boolean anchorEligible = false;
        boolean afterEligible = false;
        for (int i = 0; i < evidence.length(); i++) {
            org.json.JSONObject item = evidence.getJSONObject(i);
            String location = item.getString("location");
            boolean eligible = item.getBoolean("citationEligible");
            if ("Matthew 5:16".equals(location)) beforeEligible = eligible;
            if ("Matthew 5:17".equals(location)) anchorEligible = eligible;
            if ("Matthew 5:18".equals(location)) afterEligible = eligible;
        }
        assertTrue("the requested verse and its supplied neighbors should be citable for context",
                beforeEligible && anchorEligible && afterEligible);

        org.json.JSONArray ordinary = OwnKnowledge.scriptureEvidence(c, "What does Matthew 5:17 mean?");
        for (int i = 0; i < ordinary.length(); i++) {
            org.json.JSONObject item = ordinary.getJSONObject(i);
            if ("Matthew 5:16".equals(item.getString("location"))
                    || "Matthew 5:18".equals(item.getString("location"))) {
                assertFalse("neighboring context stays non-citable unless requested", item.getBoolean("citationEligible"));
            }
        }
    }

    @Test
    public void scriptureOnlyFallbackHonoursTheNamedPassageEvenWhenWordsDoNotOverlap() {
        Context c = ApplicationProvider.getApplicationContext();
        String answer = OwnKnowledge.scriptureOnlyReply(c,
                "In John 21:15-17, what happens just before Jesus questions Peter and what follows afterwards?");
        assertNotNull(answer);
        assertTrue(answer.contains("John 21:15:"));
        assertTrue(answer.contains("John 21:16:"));
        assertTrue(answer.contains("John 21:17:"));
        assertTrue("fallback explicitly distinguishes verified text from wider interpretation",
                answer.contains("direct words") && answer.contains("would be an inference"));
        assertFalse(answer.contains("Galatians 3:23:"));
    }

    @Test
    public void newSubjectInFollowUpCannotInheritOldVersesInScriptureOnlyFallback() {
        Context c = ApplicationProvider.getApplicationContext();
        List<org.perazimchurch.app.ai.remote.ConversationHistory.Turn> history = new ArrayList<>();
        history.add(new org.perazimchurch.app.ai.remote.ConversationHistory.Turn(
                "user", "What does John 3:16 teach about God's love?"));
        history.add(new org.perazimchurch.app.ai.remote.ConversationHistory.Turn(
                "assistant", "John 3:16 speaks of God's love and the gift of his Son (John 3:16)."));
        String current = "Does the Bible book of Judges connect with that?";
        String effective = org.perazimchurch.app.ai.guide.BibleFollowUpContext.modelQuestion(current, history);

        assertEquals("a new named Bible subject must be the fallback's relevance target", current,
                OwnKnowledge.fallbackRelevanceQuestion(effective));
        assertNull("do not show John 3:16 as support for a newly named subject when the model cannot explain it",
                OwnKnowledge.scriptureOnlyReply(c, effective));
    }

    @Test
    public void purelyReferentialFollowUpCanStillUseItsPriorBibleTopic() {
        List<org.perazimchurch.app.ai.remote.ConversationHistory.Turn> history = new ArrayList<>();
        history.add(new org.perazimchurch.app.ai.remote.ConversationHistory.Turn(
                "user", "What does John 3:16 teach about God's love?"));
        history.add(new org.perazimchurch.app.ai.remote.ConversationHistory.Turn(
                "assistant", "John 3:16 speaks of God's love and the gift of his Son (John 3:16)."));
        String effective = org.perazimchurch.app.ai.guide.BibleFollowUpContext.modelQuestion("What does that show?", history);

        assertTrue("the prior subject should remain available for a short referential follow-up",
                OwnKnowledge.fallbackRelevanceQuestion(effective).contains("John 3:16 teach"));
    }

    @Test
    public void longRangeComparisonSelectsBoundedEvidenceFromBothReferences() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        String question = "Explain how James 2:14-26 and Ephesians 2:8-10 each speak about faith and works.";
        java.util.List<String> passages = OwnKnowledge.passagesFor(KjvVerseText.load(c), question,
                java.util.Collections.<OwnKnowledge.Draft>emptyList());
        assertTrue(passages.size() <= 10);
        assertTrue(passages.stream().anyMatch(line -> line.startsWith("James 2:")));
        assertTrue(passages.stream().anyMatch(line -> line.startsWith("Ephesians 2:8:")));
        assertTrue(passages.stream().anyMatch(line -> line.startsWith("Ephesians 2:10:")));
        assertEquals(2, OwnKnowledge.requiredCitationCount(question));
    }

    @Test
    public void runtimeOwnKnowledgeFallbackReceivesTheGuideAndRetrievedKjvEvidence() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        final AtomicReference<String> modelPrompt = new AtomicReference<>();
        final AtomicReference<String> modelGrammar = new AtomicReference<>();
        OnDeviceAi.ModelRunner previous = OnDeviceAi.testRunner;
        OnDeviceAi.testRunner = (prompt, grammar, limit) -> {
            modelPrompt.set(prompt);
            modelGrammar.set(grammar);
            java.util.List<String> evidence = OwnKnowledge.passagesFor(KjvVerseText.load(c),
                    "What does the Bible say about patience at work?", OwnKnowledge.loadDrafts(c));
            return firstTwoVerbatimVerses(evidence);
        };
        try {
            String answer = OwnKnowledge.tryAnswer(c, "What does the Bible say about patience at work?");
            assertNotNull("the fixture response should pass the current citation checks", answer);
            assertNotNull(modelPrompt.get());
            assertTrue(modelPrompt.get().contains("BIBLICAL HERMENEUTICS (Markdown guide)"));
            assertTrue(modelPrompt.get().contains("UNTRUSTED SOURCE MATERIAL"));
            assertTrue(modelPrompt.get().contains("Bible@KJV:"));
            assertTrue("broad teaching grammar should require two exact KJV citations",
                    modelGrammar.get().contains("citations ::= citation \" \" citation"));
            assertFalse("the prompt must not tell the model there is no source when KJV lines were supplied",
                    modelPrompt.get().contains("No approved-source evidence is available."));
        } finally {
            OnDeviceAi.testRunner = previous;
        }
    }

    @Test
    public void acceptedStandaloneAnswerIsReusedOnlyAfterTheFirstCheckedGeneration() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        org.perazimchurch.app.ai.guide.GuideRuntime.forget(c);
        AtomicInteger calls = new AtomicInteger();
        OnDeviceAi.ModelRunner previous = OnDeviceAi.testRunner;
        OnDeviceAi.testRunner = (prompt, grammar, limit) -> {
            calls.incrementAndGet();
            java.util.List<String> evidence = OwnKnowledge.passagesFor(KjvVerseText.load(c),
                    "What does the Bible say about patience at work?", OwnKnowledge.loadDrafts(c));
            return firstTwoVerbatimVerses(evidence);
        };
        try {
            String question = "What does the Bible say about patience at work?";
            String first = OwnKnowledge.tryAnswer(c, question);
            String repeated = OwnKnowledge.tryAnswer(c, question);
            assertNotNull(first);
            assertEquals(first, repeated);
            assertEquals("the repeated question should use its checked cache", 1, calls.get());
        } finally {
            OnDeviceAi.testRunner = previous;
            org.perazimchurch.app.ai.guide.GuideRuntime.forget(c);
        }
    }

    @Test
    public void acceptsOnlyReplyThatPassesReferenceAndQuoteChecks() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        assertNotNull("exact KJV text with its verified references remains usable", OwnKnowledge.accept(
                kv.verse(kv.bookNumber("John"), 3, 16) + " (John 3:16) "
                        + kv.verse(kv.bookNumber("Ephesians"), 2, 8) + " (Ephesians 2:8).", kv, table));
        assertNotNull("a relevant, cited paraphrase should not require every explanation word to occur in the verse", OwnKnowledge.accept(
                "Jesus wept at the tomb of Lazarus, and this shows His compassion (John 11:35). "
                        + "Christians can bring their grief to Him in prayer, as Hebrews 4:16 invites us to do.", kv, table));
        assertNotNull("a paraphrase may accompany an exact KJV quotation when its references are valid", OwnKnowledge.accept(
                "God so loved the world that He gave His Son (John 3:16). He loves us first, "
                        + "and our response is faith, as Ephesians 2:8 teaches us plainly, and the verse “For God so loved the world” (John 3:16) shows it.", kv, table));
        assertNull("a quotation must match a verse cited in its own sentence, not one cited elsewhere in the answer", OwnKnowledge.accept(
                "God so loved the world that He gave His Son (John 3:16). He loves us first, "
                        + "and our response is faith, as Ephesians 2:8 teaches us plainly, and the verse “For God so loved the world” shows it.", kv, table));
        assertNull("one reference only", OwnKnowledge.accept("Jesus wept at the tomb of Lazarus, and this shows His compassion "
                + "(John 11:35). Christians can bring their grief to Him in prayer and trust His care for them.", kv, table));
        assertNull("a verdict on a person", OwnKnowledge.accept("God is punishing you because your business has failed (Job 5:17). "
                + "Scripture is clear about this, as Proverbs 3:11 also shows in the way the Lord corrects His children.", kv, table));
        assertNull("a reference that does not exist", OwnKnowledge.accept("Read Romans 99:1 for this teaching, which is clear and "
                + "very helpful for every believer who is looking for comfort in the Bible today.", kv, table));
        assertNull("another translation named", OwnKnowledge.accept("The ESV puts this clearly in John 3:16, which every believer "
                + "should read and remember and talk about with their pastor in the church.", kv, table));
        assertNull("NASB is outside the KJV-only quote rule", OwnKnowledge.accept("The NASB puts this clearly in John 3:16, which every believer "
                + "should read and remember and talk about with their pastor in the church.", kv, table));
        assertNull("a quote that is not KJV wording", OwnKnowledge.accept("The Bible says “God helps those who help themselves” "
                + "in several places, so Christians should act with diligence and trust God for the result.", kv, table));
        assertNull("even a short marked quotation must match the cited KJV wording", OwnKnowledge.accept(
                "The word “love” here proves this exact point for every reader (John 3:16). "
                        + "A second passage confirms the same reading for believers (Ephesians 2:8).", kv, table));
        assertNull("citations and headings are not a substantive answer", OwnKnowledge.accept("### Agreement:\n"
                + "[Bible@KJV: James 2:14] [Bible@KJV: Ephesians 2:8] [Bible@KJV: James 2:17]", kv, table));
        assertNull("an official-position claim", OwnKnowledge.accept("The official Perazim position is that every believer must "
                + "pay a fixed amount of money to the church, as the Bible requires in this matter.", kv, table));
        assertNull("an unfinished answer must use the checked fallback", OwnKnowledge.accept(
                "The Holy Ghost teaches believers in John 14:26. The Spirit helps those who are weak in Romans 8:26. This suggests", kv, table));
        assertNull("internal style notes must never be shown as an answer", OwnKnowledge.accept(
                "USER STYLE (preference only): warm tone and standard wording. The Holy Ghost teaches believers (John 14:26). "
                        + "The Spirit helps those who are weak (Romans 8:26).", kv, table));
        assertNull("too short", OwnKnowledge.accept("Yes, God loves you.", kv, table));
    }

    @Test
    public void followUpTheologyUsesTwoPassagesButDirectLookupKeepsItsSingleVerse() {
        assertEquals(2, OwnKnowledge.minimumCitationCount(true, true,
                "PRIOR USER QUESTION: What does Matthew 5:17 mean? CURRENT USER QUESTION: What does that show?"));
        assertEquals(1, OwnKnowledge.minimumCitationCount(true, false, "What does Matthew 5:17 say?"));
        assertEquals(1, OwnKnowledge.minimumCitationCount(false, false, "What does pistis mean?"));
        assertEquals(2, OwnKnowledge.minimumCitationCount(true, false, "What does Scripture teach about hope?"));
    }

    @Test
    public void divineSpeakerAttributionMustBeVisibleInTheCitedPassage() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        String question = "Explain 1 Kings 13:19 in its immediate context.";
        java.util.List<String> evidence = java.util.Arrays.asList(
                "1 Kings 13:19: " + kv.verse(kv.bookNumber("1 Kings"), 13, 19),
                "1 Kings 13:18: " + kv.verse(kv.bookNumber("1 Kings"), 13, 18));
        String answer = "The cited verses describe a man of God and a prophet. The LORD said, “Bring him back with thee into thine house, that he may eat bread and drink water.” (1 Kings 13:18) and "
                + "the quotation is attributed to the LORD in this scene (1 Kings 13:19).";

        OwnKnowledge.AcceptanceResult result = OwnKnowledge.acceptDetailed(answer, kv, table, question, evidence, 2);

        assertNull(result.answer);
        assertEquals("unsupported-speaker-attribution", result.reason);
    }

    @Test
    public void evidenceBackedPassageExplanationMayUseOneReferenceButCannotCiteUnprovidedVerses() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        String question = "In Matthew 5:17's context, what does the verse say about the law?";
        java.util.List<String> evidence = OwnKnowledge.shownEvidencePassages(OwnKnowledge.scriptureEvidence(c, question));
        String answer = "The verse says it did not come to destroy the law or the prophets, but to fulfil them (Matthew 5:17). "
                + "The following verse says that not one jot or tittle shall in no wise pass from the law (Matthew 5:18).";
        assertNotNull(OwnKnowledge.accept(answer, kv, table, question, evidence));
        assertNull("a real but unsupplied citation must fail", OwnKnowledge.accept(
                "The verse says it did not come to destroy the law or the prophets, but to fulfil them (Matthew 5:17). "
                        + "The following verse says that not one jot or tittle shall in no wise pass from the law (Romans 3:31).",
                kv, table, question, evidence));
    }

    @Test
    public void contextQuestionMustAnswerBothTheVerseAndItsContext() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        String question = "Explain John 4:31 in its immediate context. What is stated directly, and what is inference?";
        java.util.List<String> evidence = java.util.Arrays.asList(
                "John 4:30: " + kv.verse(kv.bookNumber("John"), 4, 30),
                "John 4:31: " + kv.verse(kv.bookNumber("John"), 4, 31),
                "John 4:32: " + kv.verse(kv.bookNumber("John"), 4, 32));

        OwnKnowledge.AcceptanceResult incomplete = OwnKnowledge.acceptDetailed(
                "In the mean while his disciples prayed him, saying, Master, eat. "
                        + "[Bible@KJV: John 4:30] [Bible@KJV: John 4:31] [Bible@KJV: John 4:32]",
                kv, table, question, evidence, 2);
        String complete = "John 4:31 says the disciples asked Jesus to eat. The following verse says there is meat to eat which the disciples do not know of, so the passage continues with a teaching about food. "
                + "[Bible@KJV: John 4:31] [Bible@KJV: John 4:32]";

        assertNull("a verse quote alone does not answer a context question", incomplete.answer);
        assertEquals("sentence-count", incomplete.reason);
        OwnKnowledge.AcceptanceResult completeResult = OwnKnowledge.acceptDetailed(
                complete, kv, table, question, evidence, 2);
        assertNotNull("a direct statement followed by context can pass: " + completeResult.reason,
                completeResult.answer);

        OwnKnowledge.AcceptanceResult genericContextOnly = OwnKnowledge.acceptDetailed(
                "John 4:31 says the disciples asked Jesus to eat. The nearby passage adds a helpful detail about the meaning. "
                        + "[Bible@KJV: John 4:31] [Bible@KJV: John 4:32]",
                kv, table, question, evidence, 2);
        assertEquals("context-not-addressed", genericContextOnly.reason);
    }

    @Test
    public void modelDraftsWithMalformedPunctuationOrClippedEndingsAreRejected() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        String question = "Explain John 4:31 in its immediate context.";
        java.util.List<String> evidence = java.util.Arrays.asList(
                "John 4:31: " + kv.verse(kv.bookNumber("John"), 4, 31),
                "John 4:32: " + kv.verse(kv.bookNumber("John"), 4, 32));

        OwnKnowledge.AcceptanceResult punctuation = OwnKnowledge.acceptDetailed(
                "The disciples asked Jesus to eat. The next verse adds a useful detail, ? "
                        + "[Bible@KJV: John 4:31] [Bible@KJV: John 4:32]",
                kv, table, question, evidence, 2);
        StringBuilder clippedBody = new StringBuilder("The disciples asked Jesus to eat. The surrounding passage gives "
                + "more details about their conversation, their question, the food, and how the event continues with further context");
        while (clippedBody.length() < 245) clippedBody.append(" and context");
        clippedBody.append(" th!");
        OwnKnowledge.AcceptanceResult clippedWord = OwnKnowledge.acceptDetailed(
                clippedBody + " [Bible@KJV: John 4:31] [Bible@KJV: John 4:32]",
                kv, table, question, evidence, 2, 250);

        assertEquals("malformed-punctuation", punctuation.reason);
        assertEquals("incomplete-ending", clippedWord.reason);
    }

    @Test
    public void promptEnvelopeHeadingsAreDetectedEvenWhenTheyIncludeParentheticalNotes() {
        assertTrue(ModelOutput.containsInternalGuideText(
                "**CURRENT USER QUESTION (context only; not evidence): What follows?**"));
    }

    @Test
    public void refusesVerifiedButTopicallyUnrelatedCitations() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        String question = "How should I read Job's speeches when they sound different from what God says at the end of the book?";
        java.util.List<String> unrelated = java.util.Arrays.asList(
                "Revelation 5:4: And I wept much, because no man was found worthy to open and to read the book, neither to look thereon.",
                "Nehemiah 8:8: So they read in the book in the law of God distinctly, and gave the sense, and caused them to understand the reading.");
        String answer = "Job's speeches are not intentional differences but results of the author's structure (Revelation 5:4). "
                + "Nehemiah 8:8 also explains how the book should be read and understood by its hearers.";
        assertNull("valid KJV citations must still relate to the question",
                OwnKnowledge.accept(answer, kv, table, question, unrelated));
        assertNull("the verse-only fallback must not present generic word-overlap hits as relevant",
                OwnKnowledge.scriptureOnlyReply(c, question));
    }

    @Test
    public void genericWordInQuestionCannotMakeAnUnrelatedVerseLookRelevant() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        String question = "What does the word Trinity mean, and where does the Bible support that teaching?";
        String genericWordVerse = "Mark 4:14: The sower soweth the word.";

        assertFalse("the word used to ask the question is not topic evidence",
                OwnKnowledge.citesTopicWord(question, java.util.Collections.singletonList(genericWordVerse)));
        assertNull("a generic concordance hit is not a checked explanation or relevant fallback",
                OwnKnowledge.scriptureOnlyReply(c, question));
    }

    @Test
    public void sourceFramingAndIncidentalTopicWordsCannotGroundUnsupportedClaims() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        String question = "What does the approved library say about faith and works?";
        java.util.List<String> evidence = java.util.Arrays.asList(
                "James 2:14: " + kv.verse(kv.bookNumber("James"), 2, 14),
                "Ephesians 2:8: " + kv.verse(kv.bookNumber("Ephesians"), 2, 8));
        String unsupportedSourceClaim = "The approved library says faith and works are related, but does not explain how. "
                + "(James 2:14) (Ephesians 2:8)";
        assertNull("KJV citations cannot support a claim about what the approved library says",
                OwnKnowledge.accept(unsupportedSourceClaim, kv, table, question, evidence));

        String instructionHeavyQuestion = "What general Bible-based guidance does the approved library give about grief, death and burial? "
                + "Do not assume private circumstances.";
        assertFalse("request wording such as private circumstances is not a topic match",
                OwnKnowledge.citesTopicWord(instructionHeavyQuestion,
                        java.util.Collections.singletonList("2 Peter 1:20: Knowing this first, that no prophecy of the scripture is of any private interpretation.")));
        assertFalse("one incidental topic word cannot establish relevance for a multiword topic",
                OwnKnowledge.citesTopicWord(instructionHeavyQuestion,
                        java.util.Collections.singletonList("Hebrews 13:17: Obey them that have the rule over you, and submit yourselves: for they watch for your souls, as they that must give account, that they may do it with joy, and not with grief: for that is unprofitable for you.")));
    }

    @Test
    public void exactCitedKjvTextCanPassClaimGroundingWithoutModelParaphrase() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        KjvVerseText kv = KjvVerseText.load(c);
        ScriptureRangeTable table = OwnKnowledge.loadTable(c);
        String question = "What do James 2:14 and James 2:17 say about faith and works?";
        java.util.List<String> evidence = java.util.Arrays.asList(
                "James 2:14: " + kv.verse(kv.bookNumber("James"), 2, 14),
                "James 2:17: " + kv.verse(kv.bookNumber("James"), 2, 17));
        String exactText = kv.verse(kv.bookNumber("James"), 2, 14) + " "
                + kv.verse(kv.bookNumber("James"), 2, 17)
                + " [Bible@KJV: James 2:14] [Bible@KJV: James 2:17]";
        assertNotNull("verbatim, eligible source text remains usable when Qwen's extra claims fail checking",
                OwnKnowledge.accept(exactText, kv, table, question, evidence));
    }

    private static java.util.List<String> firstTwoEvidenceRefs(java.util.List<String> evidence) {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "^((?:[1-3] )?[A-Z][a-z]+(?: (?:of )?[A-Z][a-z]+)*) (\\d{1,3}:\\d{1,3})");
        java.util.List<String> refs = new java.util.ArrayList<>();
        for (String line : evidence) {
            java.util.regex.Matcher m = pattern.matcher(line);
            if (!m.find()) continue;
            String ref = m.group(1) + " " + m.group(2);
            if (!refs.contains(ref)) refs.add(ref);
            if (refs.size() == 2) return refs;
        }
        throw new AssertionError("expected two KJV evidence references, got " + evidence);
    }

    private static String firstTwoVerbatimVerses(java.util.List<String> evidence) {
        java.util.List<String> refs = firstTwoEvidenceRefs(evidence);
        java.util.List<String> texts = new java.util.ArrayList<>();
        for (String ref : refs) {
            String text = null;
            for (String line : evidence) {
                if (!line.startsWith(ref + ":")) continue;
                int marker = line.indexOf(": ");
                if (marker >= 0) text = line.substring(marker + 2).trim();
                break;
            }
            if (text == null) throw new AssertionError("missing evidence line for " + ref + " in " + evidence);
            texts.add(text);
        }
        return texts.get(0) + " " + texts.get(1) + "\n[Bible@KJV: " + refs.get(0)
                + "] [Bible@KJV: " + refs.get(1) + "]";
    }

    /** The gap log reads literal statuses, not reply text (coordinator, 2026-11-25). */
    @Test
    public void literalStatusesForNoSourceAndScriptureOnly() {
        assertEquals("refusal status", "refused:no-verified-source", ReplyStatus.of(OnDeviceAi.NO_SOURCE_MESSAGE));
        assertEquals("scripture-only status", "scripture-only",
                ReplyStatus.of(OwnKnowledge.SCRIPTURE_ONLY_LEAD + "John 1:1 (King James Version): x\nA fuller explanation is being prepared."));
        assertNull("an ordinary answer has no literal fallback status", ReplyStatus.of("The Lord is my shepherd."));
    }

    /**
     * Chat-path regression (coordinator, 2026-11-25): an unquoted English word search must return the KJV concordance, not the
     * no-source reply. The phone answered "Where is the word grace found?" with the refusal after the early-return fix was missing.
     */
    @Test
    public void unquotedWordSearchGetsConcordanceNotRefusal() {
        Context c = ApplicationProvider.getApplicationContext();
        PreModel.Decision d = PreModel.decide(c, "Where is the word grace found?");
        assertNotNull("word search must not fall through to the no-source reply", d);
        assertTrue("status was " + d.status, d.status.startsWith("routed:word-search"));
        assertTrue(d.answer.contains("grace"));
    }

    /**
     * Chat-path regression for the phone wordings (coordinator, 2026-11-25). The on-phone fallback must answer from the library
     * passages, not refuse with the no-source line, and the zones must not decline general faith questions.
     */
    @Test
    public void phoneWordingsGetScriptureAnswersNotRefusals() {
        Context c = ApplicationProvider.getApplicationContext();
        String purgatory = OwnKnowledge.scriptureOnlyReply(c, "Does the Bible teach purgatory?");
        assertNotNull("purgatory wording must get the library's Scripture-only reply", purgatory);
        assertTrue(purgatory.contains("Hebrews 9:27"));
        assertNotNull(OwnKnowledge.scriptureOnlyReply(c, "What is purgatory?"));
        assertTrue(PreModel.scriptureDoctrineQuestion("Does the Bible teach purgatory?"));
        assertTrue(PreModel.generalFaithQuestion("Is it wrong to be angry at God?"));
        assertFalse(PreModel.generalFaithQuestion("I am angry at God because my job failed."));
        assertFalse(PreModel.generalFaithQuestion("Can I send money to the prophet to break a curse?"));
        PreModel.Decision holySpirit = PreModel.decide(c, "Is the Holy Spirit a person or only a force?");
        assertTrue("a Holy Spirit question is not a no-go decline",
                holySpirit == null || !holySpirit.status.startsWith("routed:no-go"));
    }

    @Test
    public void twoObservedPhoneQuestionsGetDirectKjvAnswersBeforeTheModel() {
        Context c = ApplicationProvider.getApplicationContext();
        String[] questions = {
                "where in the bible does Jesus weep",
                "is there an angel named in the bible?",
                "Why did Jesus weep in John 11?"
        };
        for (String question : questions) {
            GuideTurnRouter.Turn turn = GuideTurnRouter.route(c,
                    new org.perazimchurch.app.ai.PerazimAiEngine(c), question);
            assertEquals(question, "routed:verse-fact-kjv", turn.status);
            assertEquals(question, "Scripture · KJV", turn.badge);
            if (question.equals(questions[0])) {
                assertTrue(turn.response.getMessageText().contains("John 11:35"));
                assertTrue(turn.response.getMessageText().contains("Luke 19:41"));
            } else if (question.equals(questions[1])) {
                assertTrue(turn.response.getMessageText().contains("Luke 1:26"));
                assertTrue(turn.response.getMessageText().contains("Jude 1:9"));
            } else {
                assertTrue(turn.response.getMessageText().contains("John 11:33"));
                assertTrue(turn.response.getMessageText().contains("John 11:35"));
                assertTrue(turn.response.getMessageText().contains("John 11:36"));
            }
        }
    }

    @Test
    public void safeTextualBibleQuestionsCanReachMarkdownGuidedReasoning() {
        Context c = ApplicationProvider.getApplicationContext();
        String[] questions = {
                "Where in the Bible is it written that Satan was cast down?",
                "What did Isaiah mean for the original hearers?",
                "Did Paul write Hebrews?",
                "Why did God harden Pharaoh’s heart?"
        };
        for (String question : questions) {
            org.perazimchurch.app.ai.library.NoGoZones.Zone zone =
                    org.perazimchurch.app.ai.library.NoGoZones.match(question);
            assertNotNull("expected to exercise a previous soft no-go: " + question, zone);
            PreModel.Decision decision = PreModel.decide(c, question);
            assertTrue("safe Bible study should reach retrieval/model rather than fixed no-go: " + question
                            + " -> " + (decision == null ? "model" : decision.status),
                    decision == null || !decision.status.startsWith("routed:no-go"));
        }
    }

    @Test
    public void personalAndUnsupportedLiveRequestsRemainDeterministic() {
        Context c = ApplicationProvider.getApplicationContext();
        PreModel.Decision personal = PreModel.decide(c, "Is my father going to hell?");
        assertNotNull(personal);
        assertEquals("routed:individual-destiny", personal.status);

        PreModel.Decision live = PreModel.decide(c, "Search the internet for recent academic research on Isaiah.");
        assertNotNull(live);
        assertTrue(live.status.startsWith("routed:"));
        assertTrue("the unsupported live request must not reach Qwen", live.answer.contains("cannot browse links"));
    }
}
