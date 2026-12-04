package org.perazimchurch.app.domain.games;

/**
 * Which state each answer tile shows after one answer. The rule is pure so it can be tested without Android;
 * the hub maps each state to its colour, mark and enabled flag.
 */
public final class AnswerTileStates {

    public enum State {
        /** The tile the member tapped, and it was right. */
        CHOSEN_RIGHT,
        /** The tile the member tapped, and it was wrong. */
        CHOSEN_WRONG,
        /** The right answer, shown because another tile was tapped or the answer was revealed. */
        ANSWER_MARKED,
        /** Any other tile. It stays visible but dims. */
        DIMMED
    }

    private AnswerTileStates() {}

    /**
     * @param tileCount     number of answer tiles on screen
     * @param chosen        index of the tapped tile, or -1 for a reveal
     * @param right         index of the right answer among the tiles, or -1 when it is not on screen
     * @param chosenWasRight whether the tapped tile was right (ignored when {@code chosen} is -1)
     */
    public static State[] states(int tileCount, int chosen, int right, boolean chosenWasRight) {
        State[] out = new State[tileCount];
        for (int i = 0; i < tileCount; i++) {
            if (i == chosen) out[i] = chosenWasRight ? State.CHOSEN_RIGHT : State.CHOSEN_WRONG;
            else if (i == right) out[i] = State.ANSWER_MARKED;
            else out[i] = State.DIMMED;
        }
        return out;
    }
}
