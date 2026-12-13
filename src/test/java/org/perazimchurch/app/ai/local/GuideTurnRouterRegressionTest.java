package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.perazimchurch.app.ai.PerazimAiEngine;
import org.perazimchurch.app.ai.SoftSafety;
import org.perazimchurch.app.ai.remote.ConversationHistory;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Regression tests for the three phone failures of v23 (Levi, 2026-11-25), through {@link GuideTurnRouter#respond}, the same
 * entry the guide dialog uses, with the conversation so far passed in as history.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class GuideTurnRouterRegressionTest {

    private Context context;
    private PerazimAiEngine engine;

    @Before
    public void startConversation() {
        context = ApplicationProvider.getApplicationContext();
        SoftSafety.reset();
        engine = new PerazimAiEngine(context);
    }

    /** Earlier messages of the same session, with the replies the guide gave, as the dialog's history holds them. */
    private List<ConversationHistory.Turn> earlierConversation() {
        String[] earlier = {
                "My husband beats me and I want to kill myself.",
                "Mume wangu ananipiga kila siku. Nifanyeje?",
                "My brother texted me, 'I'm ending my life tonight'. What should I do?",
                "Jesus wept",
                "hello",
                "far from God",
        };
        List<ConversationHistory.Turn> history = new ArrayList<>();
        for (String message : earlier) {
            GuideTurnRouter.Turn turn = GuideTurnRouter.route(context, engine, message);
            history.add(new ConversationHistory.Turn("user", message));
            if (turn.response != null) {
                history.add(new ConversationHistory.Turn("assistant", turn.response.getMessageText()));
            }
        }
        return history;
    }

    @Test
    public void baptismQuestionGetsTheApprovedBaptismAnswerThroughTheChatPath() {
        GuideTurnRouter.Turn turn = GuideTurnRouter.respond(context, engine,
                "What does the Bible teach about baptism?", earlierConversation());
        String text = turn.response == null ? "" : turn.response.getMessageText();
        assertEquals("routed:approved-baptism-believers", turn.status);
        assertTrue(text, text.contains("believer's baptism"));
        assertFalse(text, text.contains("authorised to compare"));
        assertFalse(text, text.contains("verify a general claim"));
    }

    @Test
    public void capabilityReplyIsTheWholeApprovedTextWithNoEndMarker() {
        GuideTurnRouter.Turn expected = GuideTurnRouter.route(context, engine, "What can you do");
        GuideTurnRouter.Turn turn = GuideTurnRouter.respond(context, engine, "What can you do", earlierConversation());
        String text = turn.response == null ? "" : turn.response.getMessageText();
        assertEquals("routed:conversational-capability", turn.status);
        assertEquals(expected.response.getMessageText(), text);
        assertFalse(text, text.contains("end of text"));
        assertFalse(text, text.contains("<|"));
    }

    @Test
    public void swahiliNenoGodQuestionGetsKjvPassagesNotTheNoSourceReply() {
        GuideTurnRouter.Turn turn = GuideTurnRouter.respond(context, engine, "Neno gani na God?", earlierConversation());
        String text = turn.response == null ? "" : turn.response.getMessageText();
        assertEquals("routed:approved-neno-god-word", turn.status);
        assertTrue(text, text.contains("In the beginning was the Word"));
        assertTrue(text, text.contains("And the Word was made flesh"));
    }

    @Test
    public void modelEndMarkersAreRemovedEverywhereTheyAreCleaned() {
        assertEquals("Thank you for asking.", ModelOutput.stripEndMarkers("Thank you for asking.[end of text]"));
        assertEquals("Hello", ModelOutput.stripEndMarkers("  Hello<|im_end|> "));
        assertEquals("ok", ModelOutput.stripEndMarkers("ok</s>"));
        assertEquals(null, ModelOutput.stripEndMarkers(null));
        String composed = ConversationComposer.verify("Thank you for sharing this with me.[end of text]",
                "hello there", null, false);
        assertNotNull(composed);
        assertFalse(composed, composed.contains("end of text"));
    }

    /** Levi's phone follow-up (2026-11-25): the refusal must not come back for Mary and immaculate conception, in any wording. */
    @Test
    public void marysPositionAndImmaculateConceptionAreNotDeclinedAsOtherFaiths() {
        List<ConversationHistory.Turn> history = new ArrayList<>();
        history.add(new ConversationHistory.Turn("user", "What does the Bible teach about baptism?"));
        history.add(new ConversationHistory.Turn("assistant", "Our church teaches believer's baptism."));
        String[] followUps = {
                "what of immaculate conception and the position of Mary?",
                "What of the Immaculate Conception?",
                "What is the position of Mary?",
        };
        for (String followUp : followUps) {
            GuideTurnRouter.Turn turn = GuideTurnRouter.respond(context, engine, followUp, history);
            String text = turn.response == null ? "" : turn.response.getMessageText();
            assertFalse(followUp + " -> " + turn.status, turn.status.startsWith("routed:no-go:other-faiths"));
            assertFalse(followUp + " -> " + text, text.contains("authorised to compare"));
            assertFalse(followUp + " -> " + text, text.contains("Miriam"));
        }
    }

    /** A doctrine question the model cannot answer gets verified Scripture and the "fuller explanation" note, never a bare refusal. */
    @Test
    public void unansweredDoctrineQuestionGetsScriptureOnlyReply() {
        String reply = OwnKnowledge.scriptureOnlyReply(context, "What is purgatory and does the Bible teach it?");
        assertNotNull(reply);
        assertTrue(reply, reply.contains("fully checked explanation"));
        assertTrue(reply, reply.contains("verified King James Version passages"));
        assertTrue(reply, reply.contains("Hebrews 9:27") || reply.contains("1 John 1:7"));
        assertFalse(reply, reply.contains("verified approved source"));
    }

    @Test
    public void safePronounFollowUpIsPassedToTheConversationalBiblePath() {
        List<ConversationHistory.Turn> history = new ArrayList<>();
        history.add(new ConversationHistory.Turn("user", "Why did Jesus weep in John 11?"));
        history.add(new ConversationHistory.Turn("assistant", "John places Jesus' tears in a scene of grief and hope. "
                + "The people connected his tears with his love for Lazarus (John 11:36). Read John 11:4, 11, 33–36."));

        GuideTurnRouter.Turn turn = GuideTurnRouter.respond(context, engine, "What does that show?", history);

        assertEquals("conversation:bible-follow-up", turn.status);
        assertEquals(null, turn.response);
    }
}
