package org.perazimchurch.app.domain.games;

import java.util.List;

/**
 * Picks the level the hub's Continue card opens. Pure rules, no Android types. The hub supplies the progress
 * it already keeps on this phone.
 */
public final class ContinueRule {

    /** What the hub knows about each game's progress on this phone. */
    public interface Progress {
        int levelCount(String gameId);
        /** The highest unlocked level for the game, at least 1. */
        int unlockedLevel(String gameId);
        boolean cleared(String gameId, int level);
    }

    /** A level to open. */
    public static final class Target {
        public final String gameId;
        public final int level;

        Target(String gameId, int level) {
            this.gameId = gameId;
            this.level = level;
        }
    }

    private ContinueRule() {}

    /**
     * The last level played, when it is still open and not cleared. Otherwise the open level of the first game in
     * {@code order} that is not cleared. Returns null when every open level is cleared.
     */
    public static Target pick(List<String> order, String lastGame, int lastLevel, Progress progress) {
        if (lastGame != null && order.contains(lastGame) && isOpen(lastGame, lastLevel, progress)
                && !progress.cleared(lastGame, lastLevel)) {
            return new Target(lastGame, lastLevel);
        }
        for (String gameId : order) {
            int level = Math.min(progress.unlockedLevel(gameId), progress.levelCount(gameId));
            if (level >= 1 && !progress.cleared(gameId, level)) return new Target(gameId, level);
        }
        return null;
    }

    private static boolean isOpen(String gameId, int level, Progress progress) {
        return level >= 1 && level <= progress.levelCount(gameId) && level <= progress.unlockedLevel(gameId);
    }
}
