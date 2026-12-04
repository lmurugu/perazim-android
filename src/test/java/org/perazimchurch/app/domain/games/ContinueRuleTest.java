package org.perazimchurch.app.domain.games;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

import org.junit.Test;

public class ContinueRuleTest {

    /** Three games of three levels. Each entry gives the highest unlocked level and the cleared levels. */
    private static ContinueRule.Progress progress(Map<String, Integer> unlocked, Map<String, Set<Integer>> cleared) {
        return new ContinueRule.Progress() {
            @Override public int levelCount(String gameId) { return 3; }
            @Override public int unlockedLevel(String gameId) { return unlocked.getOrDefault(gameId, 1); }
            @Override public boolean cleared(String gameId, int level) {
                return cleared.getOrDefault(gameId, new HashSet<>()).contains(level);
            }
        };
    }

    private static final List<String> ORDER = Arrays.asList("bible_quiz", "word_search", "road_to_jerusalem");

    @Test
    public void lastPlayedLevelIsOpenedWhenItIsOpenAndNotCleared() {
        Map<String, Integer> unlocked = new HashMap<>();
        unlocked.put("word_search", 2);
        ContinueRule.Target target = ContinueRule.pick(ORDER, "word_search", 2, progress(unlocked, new HashMap<>()));
        assertEquals("word_search", target.gameId);
        assertEquals(2, target.level);
    }

    @Test
    public void clearedLastLevelFallsBackToTheFirstGameWithAnOpenLevel() {
        Map<String, Set<Integer>> cleared = new HashMap<>();
        cleared.put("word_search", new HashSet<>(Arrays.asList(1)));
        ContinueRule.Target target = ContinueRule.pick(ORDER, "word_search", 1, progress(new HashMap<>(), cleared));
        assertEquals("bible_quiz", target.gameId);
        assertEquals(1, target.level);
    }

    @Test
    public void noLastPlayedUsesTheOpenLevelOfTheFirstUnfinishedGame() {
        Map<String, Integer> unlocked = new HashMap<>();
        unlocked.put("bible_quiz", 3);
        Map<String, Set<Integer>> cleared = new HashMap<>();
        cleared.put("bible_quiz", new HashSet<>(Arrays.asList(1, 2)));
        ContinueRule.Target target = ContinueRule.pick(ORDER, null, 0, progress(unlocked, cleared));
        assertEquals("bible_quiz", target.gameId);
        assertEquals(3, target.level);
    }

    @Test
    public void lastLevelThatIsNotOpenYetIsIgnored() {
        ContinueRule.Target target = ContinueRule.pick(ORDER, "road_to_jerusalem", 3, progress(new HashMap<>(), new HashMap<>()));
        assertEquals("bible_quiz", target.gameId);
    }

    @Test
    public void gamesOutsideTheListAreIgnored() {
        ContinueRule.Target target = ContinueRule.pick(ORDER, "vine_words", 1, progress(new HashMap<>(), new HashMap<>()));
        assertEquals("bible_quiz", target.gameId);
    }

    @Test
    public void nullWhenEveryOpenLevelIsCleared() {
        Map<String, Integer> unlocked = new HashMap<>();
        Map<String, Set<Integer>> cleared = new HashMap<>();
        for (String id : ORDER) {
            unlocked.put(id, 3);
            cleared.put(id, new HashSet<>(Arrays.asList(3)));
        }
        assertNull(ContinueRule.pick(ORDER, null, 0, progress(unlocked, cleared)));
    }
}
