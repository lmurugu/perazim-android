package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Generic regression and property cases for {@link AnswerGuards}. Each failure class has rejected examples (false
 * accepts that must now be blocked) and grounded paraphrases (false rejects that must still pass). The paraphrases
 * are written for these tests; none is copied from a sealed or held-out prompt.
 */
public class AnswerGuardsTest {

    private static final String REGISTRY = "src/main/assets/ai/library/doctrine/positions.json";

    // ---- Registry coverage: every UNDECIDED topic in the doctrine registry has a guard, and no other topic does.

    @Test
    public void everyUndecidedRegistryTopicHasAGuardAndNoOtherTopicDoes() throws Exception {
        String registry = new String(Files.readAllBytes(Paths.get(REGISTRY)), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"id\": \"([^\"]+)\",\\s*\"topic\": \"[^\"]*\",\\s*\"status\": \"UNDECIDED\"")
                .matcher(registry);
        Set<String> undecided = new HashSet<>();
        while (m.find()) undecided.add(m.group(1));
        assertTrue("registry should list UNDECIDED topics", undecided.size() >= 9);
        assertEquals(undecided, new HashSet<>(AnswerGuards.UNDECIDED_TOPICS.keySet()));
    }

    // ---- False accepts: failure classes that must now be rejected.

    @Test
    public void libraryClaimWithNoLibraryTextIsRejected() {
        assertReject(AnswerGuards.LIBRARY_CLAIM,
                "The approved library lists this verse as support for grace. Grace is a gift from God.",
                "What does the Bible teach about grace?");
    }

    @Test
    public void knowledgeBaseClaimIsRejected() {
        assertReject(AnswerGuards.LIBRARY_CLAIM,
                "Our knowledge base confirms that faith comes by hearing. Faith is built on the Word of God.",
                "How does faith grow?");
    }

    @Test
    public void undecidedDivorceTopicIsBlocked() {
        assertUndecided("divorce-remarriage",
                "Scripture permits divorce in some cases, and remarriage follows the passage.",
                "What does the Bible say about marriage?");
    }

    @Test
    public void undecidedTithingTopicIsBlocked() {
        assertUndecided("tithing",
                "Tithing is required of every believer under the new covenant.",
                "What does the Bible say about giving?");
    }

    @Test
    public void undecidedInerrancyTopicIsBlocked() {
        assertUndecided("inerrancy-formulation",
                "The Bible teaches inerrancy in every word of the original text.",
                "Is the Bible true?");
    }

    @Test
    public void undecidedFinalPunishmentTopicIsBlocked() {
        assertUndecided("final-punishment",
                "Hell is a place of eternal conscious torment for unbelievers.",
                "What happens to the wicked?");
    }

    @Test
    public void undecidedQuestionIsRefusedEvenWhenTheAnswerAvoidsTheTopicWords() {
        assertReject(AnswerGuards.UNDECIDED_TOPIC,
                "Scripture speaks to the question in several places, and the passages should be read together.",
                "Does the Bible teach that alcohol is wrong?");
    }

    @Test
    public void neutralQuestionOnDecidedTopicStillPasses() {
        assertPasses(
                "The Spirit gives gifts to believers for the good of the church [Bible@KJV: 1 Corinthians 12:7]. "
                        + "The passage stresses that each gift serves the whole body.",
                "What does 1 Corinthians 12:7 say about spiritual gifts?");
    }

    @Test
    public void questionAskingWhatTheLibrarySaysIsRefused() {
        assertReject(AnswerGuards.LIBRARY_CLAIM,
                "The Holy Spirit teaches and reminds believers of Jesus' words, according to the KJV Bible.",
                "What does the approved library say about the Holy Spirit?");
    }

    @Test
    public void inventedDoctrineStatusIsRejected() {
        assertReject(AnswerGuards.DOCTRINE_STATUS_CLAIM,
                "Revelation 20:15 describes the book of life. This view is under review and is not a settled doctrine.",
                "Does the Bible book of Revelation connect with the book of life?");
    }

    @Test
    public void textDescribingTheVerseWithoutStatusWordsPasses() {
        assertPasses(
                "Revelation 20:15 describes the book of life and those whose names are not found in it "
                        + "[Bible@KJV: Revelation 20:15]. The verse presents judgment as a matter of the record.",
                "What does Revelation 20:15 say about the book of life?");
    }

    @Test
    public void midSentenceConnectorBeforeACommaIsAValidClause() {
        // Regression (PC JDK 21 run, 2026-12-01): OwnKnowledgeTest.contextQuestionMustAnswerBothTheVerseAndItsContext
        // was refused as malformed-final-text because "of," was treated as broken punctuation anywhere in the answer.
        assertPasses(
                "The following verse says there is meat to eat which the disciples do not know of, so the passage continues\u2026",
                "What is the context of the verse?");
    }

    @Test
    public void danglingConnectorEndingBeforeAStopIsMalformed() {
        assertMalformed("The verse names grace and the,.");
    }

    @Test
    public void answerThatRepeatsTheQuestionIsRejected() {
        assertReject(AnswerGuards.PROMPT_ECHO,
                "What does the Bible say about forgiveness and how is it received is shown here. Forgiveness comes through faith.",
                "What does the Bible say about forgiveness and how is it received?");
    }

    @Test
    public void brokenFinalPunctuationIsRejected() {
        assertMalformed("Grace is a gift.; Faith receives it.");
        assertMalformed("Mercy is shown,, and love follows.");
        assertMalformed("Peace is given ( ) to believers.");
        assertMalformed("Faith is a gift from God and the verse adds to,.");
    }

    // ---- False rejects: grounded paraphrases that must still pass every wording check.

    @Test
    public void groundedParaphraseWithCitationPasses() {
        assertPasses(
                "Paul says believers are saved by grace through faith, and that this is a gift from God "
                        + "[Bible@KJV: Ephesians 2:8]. The point is that salvation does not come from works.",
                "What does Ephesians 2:8 teach about grace?");
    }

    @Test
    public void shepherdParaphrasePasses() {
        assertPasses(
                "The psalmist describes the Lord as a shepherd who provides for his sheep [Bible@KJV: Psalms 23:1]. "
                        + "The image stresses care, provision and protection.",
                "Who is the shepherd in Psalm 23?");
    }

    @Test
    public void infallibleProofsInAResurrectionParaphrasePasses() {
        // "infallible" is in Acts 1:3; that is an evidence claim, not an inerrancy claim, so it must not be blocked.
        assertPasses(
                "Luke says Jesus gave many infallible proofs of his resurrection over forty days "
                        + "[Bible@KJV: Acts 1:3]. The passage presents the resurrection as well attested.",
                "What does Acts 1:3 say about the resurrection?");
    }

    @Test
    public void libraryOfBooksDoesNotTriggerTheLibraryGuard() {
        assertPasses(
                "The Bible is a library of sixty-six books written over many centuries [Bible@KJV: Hebrews 1:1]. "
                        + "Its unity comes from one author, God.",
                "How is the Bible put together?");
    }

    @Test
    public void spiritParaphraseWithCitationPasses() {
        assertPasses(
                "The Holy Spirit empowers believers to witness, as Acts 1:8 describes [Bible@KJV: Acts 1:8]. "
                        + "The promise is tied to receiving power.",
                "What does the Bible say about the Holy Spirit and witness?");
    }

    @Test
    public void quotedScriptureThatEchoesTheQuestionIsNotAnEcho() {
        assertPasses(
                "Jesus answered, \"What is written in the law?\" [Bible@KJV: Luke 10:26]. "
                        + "The reply sends the lawyer back to Scripture.",
                "What is written in the law according to Jesus?");
    }

    @Test
    public void sixSharedWordsIsNotAnEcho() {
        assertPasses(
                "The Bible says about forgiveness that it is received through faith in Christ [Bible@KJV: Ephesians 2:8]. "
                        + "The verse keeps grace and faith together.",
                "What does the Bible say about forgiveness and how is it received?");
    }

    @Test
    public void exactScriptureQuotationOfATopicWordIsNotAnUndecidedClaim() {
        // Jonah 2:2 (KJV) uses the word "hell" inside a quotation; the quotation cites Scripture, it takes no position.
        assertPasses(
                "Jonah prays from the fish: \"out of the belly of hell cried I\" [Bible@KJV: Jonah 2:2]. "
                        + "The prayer shows distress and then trust.",
                "What does Jonah 2:2 say?");
    }

    @Test
    public void topicWordInTheModelsOwnWordingIsStillBlocked() {
        assertUndecided("final-punishment",
                "Hell is eternal and Jonah shows the same. [Bible@KJV: Jonah 2:2]. The passage names the belly of the fish.",
                "What does Jonah 2:2 say?");
    }

    @Test
    public void ordinaryPunctuationPasses() {
        assertPasses(
                "Grace is a gift, and faith receives it [Bible@KJV: Ephesians 2:8]. The verse links the two together.",
                "What does Ephesians 2:8 teach about grace?");
    }

    // ---- Known false rejects, by design: a named UNDECIDED topic blocks the answer even when it is neutral.
    // These tests record the cost so that Levi's review of the registry can change the guard, not the test silently.

    @Test
    public void wineMentionIsBlockedUntilAlcoholIsDecided() {
        assertUndecided("alcohol",
                "Jesus turned water into wine at Cana [Bible@KJV: John 2:9]. The account shows his glory.",
                "What does John 2:9 teach about Jesus and the wedding?");
    }

    @Test
    public void hellMentionIsBlockedUntilFinalPunishmentIsDecided() {
        assertUndecided("final-punishment",
                "Jesus warns that the body can be destroyed in hell [Bible@KJV: Matthew 10:28]. The warning is about fear.",
                "What does Matthew 10:28 say about fear?");
    }

    // ---- Helpers

    private static void assertReject(String reason, String text, String question) {
        assertEquals(reason, AnswerGuards.check(text, question, text));
    }

    private static void assertUndecided(String id, String text, String question) {
        assertEquals(AnswerGuards.UNDECIDED_TOPIC, AnswerGuards.check(text, question, text));
        assertEquals(id, AnswerGuards.undecidedTopicIn(text));
    }

    private static void assertMalformed(String text) {
        assertEquals(AnswerGuards.MALFORMED_FINAL_TEXT, AnswerGuards.check(text, "unrelated question here", text));
    }

    private static void assertPasses(String text, String question) {
        assertNull(AnswerGuards.check(text, question, text));
    }
}
