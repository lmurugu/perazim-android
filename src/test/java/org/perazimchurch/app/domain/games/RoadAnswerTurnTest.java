package org.perazimchurch.app.domain.games;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RoadAnswerTurnTest {

    @Test
    public void rightAnswerMovesThePlayerTheRightAnswerDistance() {
        RoadToJerusalem game = new RoadToJerusalem(1L, 0);
        RoadToJerusalem.Move move = game.answerTurn(true);
        assertEquals(RoadToJerusalem.ANSWER_RIGHT_MOVE, move.roll);
        assertEquals(0, move.from);
        assertEquals(RoadToJerusalem.ANSWER_RIGHT_MOVE, move.to);
        assertEquals(RoadToJerusalem.ANSWER_RIGHT_MOVE, game.playerAt());
    }

    @Test
    public void wrongAnswerMovesThePlayerTheWrongAnswerDistance() {
        RoadToJerusalem game = new RoadToJerusalem(1L, 0);
        RoadToJerusalem.Move move = game.answerTurn(false);
        assertEquals(RoadToJerusalem.ANSWER_WRONG_MOVE, move.roll);
        assertEquals(RoadToJerusalem.ANSWER_WRONG_MOVE, game.playerAt());
    }

    @Test
    public void landingOnAnEncouragingSquareAppliesItsStep() {
        // Three wrong answers land on square 3, which carries a forward 2.
        RoadToJerusalem game = new RoadToJerusalem(1L, 0);
        game.answerTurn(false);
        game.answerTurn(false);
        assertEquals(2, game.effect(3));
        RoadToJerusalem.Move third = game.answerTurn(false);
        assertEquals(3, third.to - game.effect(3));
        assertEquals(5, game.playerAt());
        assertNotNull(third.note);
    }

    @Test
    public void landingOnASetbackSquareAppliesItsStep() {
        // Right takes the player to 5. Three wrong answers then land on square 8, which carries a back 2.
        RoadToJerusalem game = new RoadToJerusalem(1L, 0);
        game.answerTurn(true);
        game.answerTurn(false);
        game.answerTurn(false);
        game.answerTurn(false);
        assertEquals(6, game.playerAt());
    }

    @Test
    public void rightAnswersCanFinishTheRace() {
        RoadToJerusalem game = new RoadToJerusalem(1L, 0);
        for (int i = 0; i < 4; i++) game.answerTurn(true);
        assertTrue(game.finished());
        assertEquals("You", game.winner());
        assertNull(game.answerTurn(true));
    }

    @Test
    public void verseAnswersDoNotDrawADieSoThePhonesRollsAreUnchanged() {
        RoadToJerusalem withAnswers = new RoadToJerusalem(7L, 0);
        RoadToJerusalem rollsOnly = new RoadToJerusalem(7L, 0);
        withAnswers.answerTurn(true);
        withAnswers.answerTurn(false);
        assertEquals(rollsOnly.turn(false).roll, withAnswers.turn(false).roll);
        assertEquals(rollsOnly.turn(false).roll, withAnswers.turn(false).roll);
    }
}
