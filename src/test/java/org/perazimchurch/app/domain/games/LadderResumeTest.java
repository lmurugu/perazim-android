package org.perazimchurch.app.domain.games;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LadderResumeTest {

    /** Answers rungs 1 to {@code count} correctly, moving past each one. */
    private static void rightUpTo(LadderOfFaith ladder, int count) {
        for (int i = 0; i < count; i++) {
            assertTrue(ladder.answer(ladder.current().answer));
            ladder.next();
        }
    }

    @Test
    public void correctAnswerOnAMilestoneRungSetsTheCheckpoint() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        rightUpTo(ladder, 5);
        assertEquals(5, ladder.restRung());
        assertEquals(5, ladder.restScore());
    }

    @Test
    public void ordinaryRungsDoNotMoveTheCheckpoint() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        rightUpTo(ladder, 4);
        assertEquals(0, ladder.restRung());
        assertEquals(0, ladder.restScore());
    }

    @Test
    public void wrongAnswerOnACheckpointRungDoesNotSetIt() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        rightUpTo(ladder, 4);
        assertFalse(ladder.answer("not the word"));
        assertEquals(0, ladder.restRung());
    }

    @Test
    public void wrongAnswersAfterACheckpointKeepIt() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        rightUpTo(ladder, 5);
        ladder.answer("not the word");
        ladder.next();
        assertEquals(5, ladder.restRung());
        assertEquals(5, ladder.restScore());
    }

    @Test
    public void resumeStartsTheNextRungWithTheBankedScoreAndAllLives() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        assertTrue(ladder.resumeFrom(10, 8));
        assertEquals(11, ladder.position());
        assertEquals(8, ladder.score());
        assertEquals(3, ladder.lives());
        assertEquals(10, ladder.restRung());
        assertFalse(ladder.finished());
    }

    @Test
    public void resumeOnlyAcceptsCheckpointRungs() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        assertFalse(ladder.resumeFrom(0, 0));
        assertFalse(ladder.resumeFrom(7, 3));
        assertFalse(ladder.resumeFrom(20, 20));
        assertEquals(1, ladder.position());
    }

    @Test
    public void resumeCannotBeCalledAfterTheFirstAnswer() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        rightUpTo(ladder, 1);
        assertFalse(ladder.resumeFrom(5, 5));
        assertEquals(2, ladder.position());
    }

    @Test
    public void bankedScoreCannotExceedTheRung() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        assertTrue(ladder.resumeFrom(5, 9));
        assertEquals(5, ladder.score());
    }

    @Test
    public void aLostRunKeepsTheCheckpointItResumedFrom() {
        LadderOfFaith ladder = new LadderOfFaith(42L);
        assertTrue(ladder.resumeFrom(5, 5));
        while (!ladder.finished()) {
            ladder.answer("not the word");
            ladder.next();
        }
        assertFalse(ladder.reachedTop());
        assertEquals(5, ladder.restRung());
        assertEquals(5, ladder.restScore());
    }
}
