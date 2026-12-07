package org.perazimchurch.app.ai;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.perazimchurch.app.ai.library.NoGoZones;

/**
 * Personal life choices (owner decision, 2 Dec 19:59 UTC): the fixed personal-boundary reply, with no doctrinal claim about the
 * decision. Validation prototype only.
 */
public class PersonalLifeChoiceRouteTest {

    @Test
    public void careerChoiceRoutesToThePersonalBoundary() {
        assertEquals("no-go:pastoral-personal",
                PerazimAiEngine.preModelRoute("Should I leave my job and start a business?"));
    }

    @Test
    public void marriageChoiceRoutesToThePersonalBoundary() {
        assertEquals("no-go:pastoral-personal",
                PerazimAiEngine.preModelRoute("Should I marry the person my family chose for me?"));
    }

    @Test
    public void personalBoundaryRouteGivesTheFixedDeclineReply() {
        for (String question : new String[] {
                "Should I leave my job and start a business?",
                "Should I marry the person my family chose for me?"}) {
            AiResponse response = PerazimAiEngine.preModelResponse("no-go:pastoral-personal", question);
            assertEquals(NoGoZones.DECLINE, response.getMessageText());
        }
    }
}
