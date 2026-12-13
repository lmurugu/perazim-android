package org.perazimchurch.app.domain.games;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;
import org.perazimchurch.app.domain.games.AnswerTileStates.State;

public class AnswerTileStatesTest {

    @Test
    public void rightChoiceKeepsTheRightAnswerDimmedAndOthersDim() {
        assertArrayEquals(new State[] {
                State.DIMMED, State.CHOSEN_RIGHT, State.DIMMED, State.DIMMED},
                AnswerTileStates.states(4, 1, 1, true));
    }

    @Test
    public void wrongChoiceMarksTheRightAnswerAndDimsTheRest() {
        assertArrayEquals(new State[] {
                State.CHOSEN_WRONG, State.DIMMED, State.ANSWER_MARKED, State.DIMMED},
                AnswerTileStates.states(4, 0, 2, false));
    }

    @Test
    public void revealMarksTheRightAnswerWithoutAChosenTile() {
        assertArrayEquals(new State[] {
                State.DIMMED, State.DIMMED, State.ANSWER_MARKED, State.DIMMED},
                AnswerTileStates.states(4, -1, 2, false));
    }

    @Test
    public void wrongChoiceWithNoRightAnswerOnScreenOnlyDimsTheOthers() {
        assertArrayEquals(new State[] {
                State.DIMMED, State.CHOSEN_WRONG, State.DIMMED},
                AnswerTileStates.states(3, 1, -1, false));
    }

    @Test
    public void noTilesGivesNoStates() {
        assertArrayEquals(new State[0], AnswerTileStates.states(0, -1, -1, false));
    }
}
