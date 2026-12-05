package org.perazimchurch.app.presentation.ui.games;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.perazimchurch.app.data.local.session.SessionManager;
import org.perazimchurch.app.data.remote.GamesLeaderboardRemoteSource;
import org.json.JSONObject;
import androidx.annotation.NonNull;
import org.perazimchurch.app.domain.games.AnswerTileStates;
import org.perazimchurch.app.domain.games.BibleGames;
import org.perazimchurch.app.domain.games.ContinueRule;
import org.perazimchurch.app.domain.games.DailyVerse;
import org.perazimchurch.app.domain.games.engine.GameDefinition;
import org.perazimchurch.app.domain.games.engine.GameSession;
import org.perazimchurch.app.presentation.ui.games.common.GameCatalog;
import org.perazimchurch.app.presentation.ui.games.common.BibleBanks;
import org.perazimchurch.app.presentation.ui.games.common.GameBanks;
import org.perazimchurch.app.domain.games.catalog.Levels;
import org.perazimchurch.app.domain.games.catalog.WhoAmIBank;
import org.perazimchurch.app.domain.games.engine.StarRating;
import org.perazimchurch.app.presentation.ui.games.common.GameAudio;
import org.perazimchurch.app.presentation.ui.games.common.GameAudioSettings;
import org.perazimchurch.app.presentation.ui.games.common.GameFx;
import org.perazimchurch.app.domain.games.BibleGames.Card;
import org.perazimchurch.app.domain.games.FillTheGap;
import org.perazimchurch.app.domain.games.LadderOfFaith;
import org.perazimchurch.app.domain.games.MemoryMatch;
import org.perazimchurch.app.domain.games.MiniCrossword;
import org.perazimchurch.app.domain.games.RoadToJerusalem;
import org.perazimchurch.app.domain.games.TestamentSort;
import org.perazimchurch.app.domain.games.TimelineSort;
import org.perazimchurch.app.domain.games.WhoSaidIt;
import org.perazimchurch.app.domain.games.WordSearch;
import org.perazimchurch.app.domain.games.BibleGames.Mode;
import org.perazimchurch.app.domain.games.BibleGames.Round;
import org.perazimchurch.app.domain.games.BibleGames.VersePuzzle;
import org.perazimchurch.app.presentation.ui.games.common.GameChrome;
import org.perazimchurch.app.presentation.ui.games.common.GameContext;
import org.perazimchurch.app.presentation.ui.games.common.GameMissLog;
import org.perazimchurch.app.presentation.ui.games.common.GameUi;
import org.perazimchurch.app.presentation.ui.games.common.GameRegistry;
import org.perazimchurch.app.presentation.ui.games.common.GameResults;
import org.perazimchurch.app.ui.components.FeedbackManager;
import org.perazimchurch.app.ui.theme.PerazimTheme;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Three complete offline Bible games; best scores are local and account-scoped. */
public final class GamesHubDialog extends Dialog {

    @Override
    public void show() {
        super.show();
        org.perazimchurch.app.ui.theme.GlassPolish.install(this);
    }
    private final Activity activity;
    private final GameUi ui;
    private final String ownerId;
    private final SharedPreferences scores;
    private final String scorePrefix;
    private LinearLayout page;
    private ScrollView scroll;
    private Round round;
    private Mode mode;
    private VersePuzzle puzzle;
    /** Bible Quiz: once an answer is given, the question stays on screen with its marks and feedback until Next. */
    private boolean quizAnswered;
    /** The option the owner tapped, or null for a reveal. */
    private String quizChosen;
    private LadderOfFaith ladder;
    private long seed;
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Pause after an answer, so the answer's tile states show before the next screen. */
    private static final long ANSWER_PAUSE_MS = 500;

    /** Set before showing when a single game should open straight away, for example from Home. */
    private String pendingGame;

    /** Opens the Games tab directly on one game. Unknown ids open the hub. */
    public static void open(Activity activity, String gameId) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        GamesHubDialog dialog = new GamesHubDialog(activity);
        dialog.pendingGame = gameId;
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.getDecorView().setBackground(PerazimTheme.createBackgroundGradient());
        }
    }

    public static void show(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        GamesHubDialog dialog = new GamesHubDialog(activity);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            // The Dialog's default theme draws its own (light) window frame; paint the decor in the app's current mode too.
            window.getDecorView().setBackground(PerazimTheme.createBackgroundGradient());
        }
    }

    /**
     * A plain Dialog uses the framework's light Theme.Dialog, which paints a light window frame
     * and light default text. Pick a Material theme that matches the app's current mode instead.
     */
    private static int windowTheme() {
        return PerazimTheme.isLight()
                ? android.R.style.Theme_Material_Light_NoActionBar
                : android.R.style.Theme_Material_NoActionBar;
    }

    private GamesHubDialog(Activity activity) {
        super(activity, windowTheme());
        this.activity = activity;
        this.ui = new GameUi(activity);
        ownerId = SessionManager.getInstance(activity).getActiveUserId();
        scorePrefix = ownerKey(ownerId);
        scores = activity.getSharedPreferences("perazim_game_scores_v1", Context.MODE_PRIVATE);
        ui.configure(scores, scorePrefix, this::activeOwner, () -> seed = System.nanoTime());
    }

    @Override public void dismiss() {
        GameAudio.get(activity).leaveGames();
        super.dismiss();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        builtLight = PerazimTheme.isLight();
        applyWindow();
        Window window = getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        GameAudio.get(activity).bindAccount(scores, scorePrefix);
        if (pendingGame != null && launchGame(pendingGame)) return;
        hub();
    }

    private boolean builtLight;

    private void applyWindow() {
        Window window = getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(PerazimTheme.createBackgroundGradient());
        drawBehindSystemBars(window);
    }

    /**
     * The phone's light or dark setting can flip while the hub is open (System appearance).
     * When the window regains focus, rebuild in the new colours. A game in progress restarts its screen.
     */
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && PerazimTheme.isLight() != builtLight) {
            builtLight = PerazimTheme.isLight();
            applyWindow();
            hub();
        }
    }

    private boolean activeOwner() {
        boolean same = ownerId.equals(SessionManager.getInstance(activity).getActiveUserId());
        if (!same) {
            Toast.makeText(activity, "Your account changed. Open Games again to continue.", Toast.LENGTH_SHORT).show();
            dismiss();
        }
        return same;
    }

    /** Transparent status and navigation bars with the glow behind them, like MainActivity. */
    @SuppressWarnings("deprecation")
    private void drawBehindSystemBars(Window window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (PerazimTheme.isLight()) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        window.getDecorView().setSystemUiVisibility(flags);
    }

    private void screen(String title, String subtitle, boolean playing) {
        GameAudio.get(activity).setReactionWindow(getWindow());
        handler.removeCallbacksAndMessages(null);
        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackground(PerazimTheme.createBackgroundGradient());
        // Edge to edge like the rest of the app: content is padded below the status bar and above the nav bar.
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            scroll.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
            return insets;
        });
        page = new LinearLayout(activity);
        ui.setPage(page);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(16), dp(14), dp(28));
        scroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
        // Small round glass back button, matching the mockups (not a full-width button).
        ImageView back = new ImageView(activity);
        back.setImageResource(org.perazimchurch.app.R.drawable.ic_back_round);
        back.setColorFilter(PerazimTheme.COLOR_TEXT_PRIMARY);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setScaleType(ImageView.ScaleType.FIT_CENTER);
        back.setClickable(true);
        back.setSoundEffectsEnabled(false);
        back.setContentDescription(playing ? "Back to games" : "Close games");
        GradientDrawable glass = new GradientDrawable();
        glass.setShape(GradientDrawable.OVAL);
        glass.setColor(PerazimTheme.COLOR_SURFACE_2);
        glass.setStroke(dp(1), PerazimTheme.COLOR_STROKE);
        back.setBackground(glass);
        back.setOnClickListener(v -> {
            hideKeyboard();
            if (playing || campaignId != null) hub(); else dismiss();
        });
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView heading = new TextView(activity);
        heading.setText(title);
        heading.setTextSize(24);
        heading.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
        heading.setTypeface(Typeface.create("serif", Typeface.BOLD));
        heading.setPadding(dp(10), 0, dp(2), 0);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (playing || campaignId != null) header.addView(GameAudioSettings.button(activity));
        page.addView(header, wrapParams(5));
        if (!subtitle.isEmpty()) text(subtitle, 13, false);
        gap(16);
    }

    private String campaignId;
    private int campaignLevel;
    private boolean resultSaved;

    private GameDefinition game(String id) {
        for (GameDefinition definition : GameCatalog.all()) {
            if (definition.id().equals(id)) return definition;
        }
        return null;
    }

    private void hub() {
        if (!activeOwner()) return;
        GameAudio.get(activity).enterGame(null);
        refreshGameSettings();
        campaignId = null;
        round = null;
        openRow = null;
        screen("Bible Games", "Choose a game. Your level progress is saved on this phone.", false);
        continueCard();
        gamesGallery();
        statsBar();
        todayCard();
        button("Game sound", false).setOnClickListener(v -> GameAudioSettings.show(activity, scores, scorePrefix));
        leaderboardCard();
        flushStars();
        text("Stars stay on this phone. They go to the church leaderboard only for signed-in adult members, and your name shows only if you turn it on. Games do not change XP, streaks or Grace points.", 12, false);
    }

    // ---- Home: Continue and Today come first. Every game is still listed below in its group. ----

    /** Campaign games in hub order for Continue. Vine Words, Lamp Slide and Story Mosaic open from their own screens. */
    private static final List<String> CONTINUE_ORDER = Arrays.asList("bible_quiz", "who_am_i", "ladder_of_faith",
            "old_or_new", "who_said_it", "fill_the_gap", "verse_builder", "word_search", "memory_match",
            "story_timeline", "road_to_jerusalem");

    private ContinueRule.Progress progressOnThisPhone() {
        return new ContinueRule.Progress() {
            @Override public int levelCount(String id) { return game(id).levelCount(); }
            @Override public int unlockedLevel(String id) { return GameResults.unlockedLevel(scores, scorePrefix + id); }
            @Override public boolean cleared(String id, int level) { return GameResults.isCleared(scores, scorePrefix + id, level); }
        };
    }

    private void continueCard() {
        LinearLayout feature = new LinearLayout(activity);
        feature.setOrientation(LinearLayout.HORIZONTAL);
        feature.setGravity(Gravity.CENTER_VERTICAL);
        feature.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable featureFill = shape(PerazimTheme.COLOR_SURFACE_SOLID);
        featureFill.setStroke(dp(1), PerazimTheme.isLight() ? Color.parseColor("#E7D5EC") : Color.parseColor("#4A3554"));
        feature.setBackground(featureFill);
        LinearLayout.LayoutParams featureParams = new LinearLayout.LayoutParams(-1, -2);
        featureParams.bottomMargin = dp(12);
        page.addView(feature, featureParams);
        ContinueRule.Target target = ContinueRule.pick(CONTINUE_ORDER,
                scores.getString(scorePrefix + "lastGame", null), scores.getInt(scorePrefix + "lastLevel", 0),
                progressOnThisPhone());
        ImageView art = new ImageView(activity);
        int artId = target == null ? org.perazimchurch.app.R.drawable.game_art_quiz : game(target.gameId).iconResource();
        art.setImageResource(artId);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackground(shape(PerazimTheme.COLOR_SURFACE_2_SOLID));
        art.setClipToOutline(true);
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (artId == org.perazimchurch.app.R.drawable.game_art_quiz) art.setPadding(dp(8), dp(8), dp(8), dp(8));
        feature.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(12), 0, 0, 0);
        feature.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        copy.addView(pickerText("PICK UP WHERE YOU LEFT OFF", 10, true, PerazimTheme.COLOR_SUCCESS));
        if (target == null) {
            copy.addView(pickerText("Start a new challenge", 14, true, PerazimTheme.COLOR_TEXT_PRIMARY));
            copy.addView(pickerText("Choose from the games below.", 11, false, PerazimTheme.COLOR_TEXT_SECONDARY));
        } else {
            copy.addView(pickerText(game(target.gameId).title() + " · Level " + target.level, 14, true,
                    PerazimTheme.COLOR_TEXT_PRIMARY));
            String record = previousRecord(target.gameId);
            if (record.endsWith("not played yet")) record = "Progress saved on this phone";
            else record = record.replace("Your best: ", "Best: ");
            copy.addView(pickerText(record, 11, false, PerazimTheme.COLOR_TEXT_SECONDARY));
            Button resume = ui.button(copy, "Continue playing", true);
            resume.setOnClickListener(v -> playLevel(target.gameId, target.level));
        }
    }

    private void todayCard() {
        String date = org.perazimchurch.app.data.local.preference.GamificationStore.getTodayDateNairobi();
        int stars = scores.getInt(dailyStarsKey(date), -1);
        int days = scores.getInt(scorePrefix + "dailyDays", 0);
        LinearLayout today = ui.panel();
        addText(today, "Today's verse", 12, true);
        addText(today, stars < 0
                ? "One short verse puzzle, offline. It does not change your streak, XP, Grace points or the leaderboard."
                : "Done today " + GameResults.starLine(stars) + " · " + days + (days == 1 ? " day" : " days") + " completed.",
                14, false);
        ui.button(today, stars < 0 ? "Play today's verse" : "Play again", stars < 0)
                .setOnClickListener(v -> todaysVerse());
    }

    /** Today's stars are kept per date on this phone. They never reach the total, the streak or the leaderboard. */
    private String dailyStarsKey(String date) { return scorePrefix + "daily." + date; }

    // ---- Today's verse: one Fill the Gap set a day, offline. Own stars only; no streak, XP, Grace or total stars. ----

    private void todaysVerse() {
        if (!activeOwner()) return;
        String date = org.perazimchurch.app.data.local.preference.GamificationStore.getTodayDateNairobi();
        GameAudio.get(activity).startRound("fill_the_gap");
        FillTheGap game = new FillTheGap(GameBanks.verses(activity, Levels.band(1)), DailyVerse.seed(date));
        renderTodaysVerse(game, date, null);
    }

    private void renderTodaysVerse(FillTheGap game, String date, String feedback) {
        screen("Today's verse", "Choose the missing word. One verse set a day, offline.", true);
        if (game.finished()) {
            finishTodaysVerse(game, date);
            return;
        }
        FillTheGap.Question question = game.current();
        text("Verse " + game.position() + " of " + game.size() + " · Score " + game.score(), 12, false);
        ui.progress(game.position(), game.size(), "Today's progress");
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        addText(card, question.before + "_____" + question.after, 18, true);
        page.addView(card, wrapParams(12));
        if (feedback != null) text(feedback, 13, false);
        pauseButton(() -> renderTodaysVerse(game, date, feedback));
        List<Button> tiles = new ArrayList<>();
        for (String choice : question.choices) {
            Button option = button(choice, false);
            option.setTag(choice);
            tiles.add(option);
            option.setOnClickListener(v -> {
                if (!activeOwner()) return;
                boolean right = game.answer(choice);
                FillTheGap.Question answered = game.lastQuestion();
                String line = (right ? "Correct. " : "Not quite. The word was " + answered.answer + ". ")
                        + answered.reference + ".";
                answerCue(option, right);
                markAnswer(tiles, option, right, answered.answer);
                pauseThen(() -> renderTodaysVerse(game, date, line));
            });
        }
        addHelpTip("Read the verse with each choice in mind. Listen for the one you remember.");
    }

    private void finishTodaysVerse(FillTheGap game, String date) {
        int stars = roundStars(game.score(), game.size());
        String key = dailyStarsKey(date);
        boolean firstToday = !scores.contains(key);
        scores.edit().putInt(key, Math.max(scores.getInt(key, 0), stars))
                .putInt(scorePrefix + "dailyDays", scores.getInt(scorePrefix + "dailyDays", 0) + (firstToday ? 1 : 0))
                .apply();
        screen("Today's verse", "Daily verse · Result saved on this phone", true);
        text(GameResults.starLine(stars), 28, true);
        text(game.score() + " / " + game.size() + " correct", 17, true);
        text("Today's stars stay on this phone. They do not add to your total or the leaderboard.", 14, false);
        button("Play again", false).setOnClickListener(v -> todaysVerse());
        button("Back to Games", true).setOnClickListener(v -> hub());
    }

    /**
     * Game picker styled after Claude's latest reaction mock-up: one compact two-column picker,
     * app artwork thumbnails and the exact play-family labels shown in the mock-up. Progress stays
     * visible on every tile, while the game-specific mechanics remain in their existing screens.
     */
    private void gamesGallery() {
        openRow = null;
        text("Choose a game", 17, true);
        text("14 Bible games · Pick a challenge and keep building your progress.", 12, false);
        String[] ids = {
                "bible_quiz", "who_am_i", "verse_builder", "ladder_of_faith",
                "word_search", "memory_match", "story_timeline", "road_to_jerusalem",
                "old_or_new", "who_said_it", "fill_the_gap", "vine_words",
                "lamp_slide", "story_mosaic"
        };
        for (String id : ids) {
            GameDefinition def = game(id);
            if (def == null) continue;
            int count = def.levelCount();
            int done = GameResults.clearedCount(scores, scorePrefix + id, count, "story_mosaic".equals(id));
            int unlocked = Math.min(count, GameResults.unlockedLevel(scores, scorePrefix + id));
            String units = "story_mosaic".equals(id) ? "scenes" : "levels";
            String progress = "Level " + unlocked + " · " + done + "/" + count + " cleared";
            String priorResult = previousRecord(id);
            if (!priorResult.isEmpty() && !priorResult.endsWith("not played yet")) {
                progress += " · " + priorResult.replace("Your best: ", "Best ");
            }
            gameCard(def.iconResource(), def.title(), gameFamily(id), progress,
                    done + "/" + count + " " + units + " cleared", () -> launchGame(id));
        }
        // Balance the last row so the final card keeps the same width as all other game tiles.
        if (openRow != null) {
            View spacer = new View(activity);
            openRow.addView(spacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
            openRow = null;
        }
    }

    private String gameFamily(String id) {
        switch (id) {
            case "bible_quiz": return "Quick recall";
            case "who_am_i": return "Clue trail";
            case "verse_builder": return "Word order";
            case "ladder_of_faith": return "Progression";
            case "word_search": return "Word hunt";
            case "memory_match": return "Pair match";
            case "story_timeline": return "Story order";
            case "road_to_jerusalem": return "Journey race";
            case "old_or_new": return "Book sort";
            case "who_said_it": return "Voice match";
            case "fill_the_gap": return "Missing word";
            case "vine_words": return "Swipe words";
            case "lamp_slide": return "Slide puzzle";
            case "story_mosaic": return "Scene puzzle";
            default: return "Bible game";
        }
    }

    private String previousRecord(String id) {
        switch (id) {
            case "bible_quiz": return modeBestLine(Mode.QUIZ, 5);
            case "who_am_i": return modeBestLine(Mode.WHO_AM_I, 5);
            case "verse_builder": return modeBestLine(Mode.VERSE_ORDER, 5);
            case "ladder_of_faith": return modeBestLine(Mode.LADDER, 20);
            case "word_search": return solvedLine("WORD_SEARCH");
            case "memory_match": return solvedLine("MEMORY_MATCH");
            case "story_timeline": return solvedLine("TIMELINE");
            case "road_to_jerusalem": return solvedLine("ROAD");
            case "old_or_new": return bestLineOf("TESTAMENT_SORT", 8);
            case "who_said_it": return bestLineOf("WHO_SAID_IT", 5);
            case "fill_the_gap": return bestLineOf("FILL_THE_GAP", 5);
            default: return "";
        }
    }

    /** Home shortcuts and game cards use the same campaign and the same account keys. */
    private boolean launchGame(String id) {
        if (!activeOwner()) return true;
        if ("vine_words".equals(id) || "lamp_slide".equals(id) || "story_mosaic".equals(id)) {
            // Prepare the underlying dialog before a direct Home shortcut opens its own game dialog.
            hub();
            return GameRegistry.launch(id, new GameContext(activity, this::hub, scores, scorePrefix,
                    this::activeOwner, () -> seed = System.nanoTime()));
        }
        if (game(id) == null) return false;
        showCampaign(id);
        return true;
    }

    private void showCampaign(String id) {
        if (!activeOwner()) return;
        GameAudio.get(activity).stopAnnouncer();
        campaignId = id;
        GameDefinition def = game(id);
        GameResults.carryForwardPassedLevels(scores, scorePrefix + id, def.levelCount());
        screen(def.title(), "Choose a level", true);
        ui.levelPicker(id, def.levelCount(), level -> playLevel(id, level), level -> challenge(id, level));
    }

    private void playLevel(String id, int level) {
        if (!activeOwner() || level < 1 || level > game(id).levelCount()
                || level > GameResults.unlockedLevel(scores, scorePrefix + id)) return;
        campaignId = id;
        campaignLevel = level;
        resultSaved = false;
        seed = Levels.seed(level);
        if ("ladder_of_faith".equals(id) || "road_to_jerusalem".equals(id)) seed = System.nanoTime();
        recordPlay();
        scores.edit().putString(scorePrefix + "lastGame", id).putInt(scorePrefix + "lastLevel", level).apply();
        GameAudio.get(activity).startRound(id);
        switch (id) {
            case "bible_quiz": startMode(Mode.QUIZ); break;
            case "who_am_i": startMode(Mode.WHO_AM_I); break;
            case "verse_builder": startMode(Mode.VERSE_ORDER); break;
            case "ladder_of_faith": startMode(Mode.LADDER); break;
            case "word_search": wordSearch(); break;
            case "memory_match": memoryMatch(); break;
            case "story_timeline": timeline(); break;
            case "road_to_jerusalem": roadToJerusalem(); break;
            case "old_or_new": testamentSort(); break;
            case "who_said_it": whoSaidIt(); break;
            case "fill_the_gap": fillTheGap(); break;
            default: break;
        }
    }

    private int band(int level) { return (Levels.clamp(level) - 1) / Levels.PER_BAND; }

    private String stage() {
        return "Level " + campaignLevel + " · " + BibleBanks.label(Levels.band(campaignLevel));
    }

    private String challenge(String id, int level) {
        int b = band(level);
        switch (id) {
            case "word_search": return "Find " + (4 + b) + " hidden Bible names.";
            case "memory_match": return "Match " + (4 + b * 2) + " pairs.";
            case "story_timeline": return "Put " + (4 + b * 2) + " events in order.";
            case "road_to_jerusalem": return (20 + 5 * b) + " squares"
                    + (b == 2 ? " · The phone starts two squares ahead." : b == 1 ? " · More setbacks and boosts." : " · Win to clear the road.");
            case "ladder_of_faith": return (5 + level) + " hard rungs in a 20-rung climb.";
            case "verse_builder": return b == 0 ? "Start with short verses." : b == 1
                    ? "Build longer verses with more tiles." : "Rebuild the longest verses.";
            case "who_am_i": return b == 0 ? "Recognise Bible characters using three clues." : b == 1
                    ? "Work from fewer clues." : "Identify a character from one clue, without a hint.";
            default: return BibleBanks.label(Levels.band(level)) + " questions · Earn two stars to clear.";
        }
    }

    private void saveResult(int stars, boolean cleared, String summary) {
        if (resultSaved || !activeOwner()) return;
        resultSaved = true;
        GameResults.saveLevel(scores, scorePrefix + campaignId, campaignLevel, game(campaignId).levelCount(),
                stars, cleared, summary);
        GameAudio.get(activity).announce(campaignId, cleared ? GameAudio.Reaction.WIN : GameAudio.Reaction.RETRY, true);
    }

    private void showResult(int stars, boolean cleared, String summary, String retry) {
        String id = campaignId;
        int level = campaignLevel;
        int count = game(id).levelCount();
        boolean hasNext = level < count && GameResults.unlockedLevel(scores, scorePrefix + id) > level;
        String detail = hasNext ? "Next challenge · " + challenge(id, level + 1)
                : cleared ? "You reached the final level." : retry;
        String line = GameAudio.get(activity).announcerLine(id,
                cleared ? GameAudio.Reaction.WIN : GameAudio.Reaction.RETRY);
        chrome().showLevelResult(game(id).title(), level, stars, cleared, summary, detail, line,
                hasNext ? () -> playLevel(id, level + 1) : null, () -> playLevel(id, level), () -> showCampaign(id));
        page.addView(levelStrip(id, level, count), wrapParams(12));
    }

    private int roundStars(int score, int size) { return StarRating.stars(score, size, GameSession.NO_LIVES); }

    private void finishScored(String oldKey, int score, int size, String lastAnswer) {
        if (!activeOwner()) return;
        int stars = saveScored(oldKey, score, size);
        String summary = score + " / " + size + " correct";
        showResult(stars, stars >= 2, lastAnswer == null ? summary : summary + "\n" + lastAnswer,
                "Not this time. Let's try the level again.");
    }

    /**
     * Saves the best score and the level result of a finished scored run. The answer handlers call this on the
     * last answer itself, so leaving during the answer pause cannot lose the result. Saving twice is harmless.
     */
    private int saveScored(String oldKey, int score, int size) {
        int best = Math.max(scores.getInt(scorePrefix + oldKey, 0), score);
        scores.edit().putInt(scorePrefix + oldKey, best).apply();
        int stars = roundStars(score, size);
        saveResult(stars, stars >= 2, score + " / " + size + " correct");
        return stars;
    }

    /** A solved run (Word Search, Memory Match, Story Timeline, Road): save now, show the result after the answer pause. */
    private void solvedResultPaused(int stars, String summary) {
        saveResult(stars, true, summary);
        pauseThen(() -> showResult(stars, true, summary, ""));
    }

    private void statsBar() {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
        barParams.bottomMargin = dp(16);
        page.addView(bar, barParams);
        int streak = currentStreak();
        stat(bar, org.perazimchurch.app.R.drawable.ic_game_star, stars() + " stars");
        stat(bar, org.perazimchurch.app.R.drawable.ic_game_flame, streak + (streak == 1 ? " day" : " days"));
        stat(bar, org.perazimchurch.app.R.drawable.ic_game_trophy, "Best " + scores.getInt(scorePrefix + Mode.LADDER.name(), 0) + "/" + LadderOfFaith.RUNGS);
    }

    private void stat(LinearLayout bar, int icon, String label) {
        LinearLayout pill = new LinearLayout(activity);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(8), dp(6), dp(10), dp(6));
        pill.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        pill.addView(icon(icon, 26), new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView text = new TextView(activity);
        text.setText(label);
        text.setTextSize(12);
        text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
        text.setPadding(dp(6), 0, 0, 0);
        text.setSingleLine(true);
        pill.addView(text);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMargins(dp(2), 0, dp(2), 0);
        bar.addView(pill, params);
    }

    private ImageView icon(int drawable, int sizeDp) {
        ImageView view = new ImageView(activity);
        view.setImageResource(drawable);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private static int iconFor(Mode mode) {
        switch (mode) {
            case QUIZ: return org.perazimchurch.app.R.drawable.ic_game_scroll;
            case WHO_AM_I: return org.perazimchurch.app.R.drawable.ic_game_who;
            case VERSE_ORDER: return org.perazimchurch.app.R.drawable.ic_game_puzzle;
            default: return org.perazimchurch.app.R.drawable.ic_game_ladder;
        }
    }

    // ---- Stars and daily streak (local to this phone and account) ----

    private int stars() { return scores.getInt(scorePrefix + "stars", 0); }
    private void addStar() {
        // Levi's Q2: at most StarCap.DEFAULT_DAILY_CAP stars a local day count toward the leaderboard.
        String today = org.perazimchurch.app.data.local.preference.GamificationStore.getTodayDateNairobi();
        String dayKey = scorePrefix + "starDay", countKey = scorePrefix + "starDayCount";
        int earnedToday = today.equals(scores.getString(dayKey, "")) ? scores.getInt(countKey, 0) : 0;
        int allowed = org.perazimchurch.app.domain.games.StarCap.allowed(earnedToday, 1,
                org.perazimchurch.app.data.local.preference.GameSettingsStore.load(activity).dailyStarCap);
        if (allowed <= 0) return;
        scores.edit().putInt(scorePrefix + "stars", stars() + 1)
                .putString(dayKey, today).putInt(countKey, earnedToday + 1)
                .putInt(scorePrefix + "pendingStars", scores.getInt(scorePrefix + "pendingStars", 0) + 1).apply();
    }

    // ---- Church leaderboard (opt-in, first name only) ----

    private static final int MAX_STARS_PER_UPLOAD = 60;
    private boolean uploading;

    /**
     * Sends stars earned on this phone to the church leaderboard. Each batch keeps its run id until the server
     * confirms it, so a retry after a dropped connection is never counted twice. Guests keep their stars locally.
     */
    private void flushStars() {
        SessionManager session = SessionManager.getInstance(activity);
        if (uploading || session.isGuest()) return;
        String token = session.getAuthToken();
        String runKey = scorePrefix + "batchRunId", pointsKey = scorePrefix + "batchPoints";
        String runId = scores.getString(runKey, null);
        int points = scores.getInt(pointsKey, 0);
        if (runId == null) {
            int pending = scores.getInt(scorePrefix + "pendingStars", 0);
            if (pending <= 0) return;
            points = Math.min(pending, MAX_STARS_PER_UPLOAD);
            runId = java.util.UUID.randomUUID().toString().replace("-", "");
            scores.edit().putString(runKey, runId).putInt(pointsKey, points)
                    .putInt(scorePrefix + "pendingStars", pending - points).apply();
        }
        uploading = true;
        GamesLeaderboardRemoteSource.uploadStars(activity, token, runId, points, new GamesLeaderboardRemoteSource.Callback() {
            @Override public void onSuccess(@NonNull JSONObject json) {
                uploading = false;
                scores.edit().remove(runKey).remove(pointsKey).apply();
                if (scores.getInt(scorePrefix + "pendingStars", 0) > 0) flushStars();
            }
            @Override public void onError(int statusCode, @NonNull String message) {
                uploading = false;
                // A 400 means the batch itself was refused; drop it rather than retry forever.
                if (statusCode == 400) scores.edit().remove(runKey).remove(pointsKey).apply();
            }
        });
    }

    private void leaderboardCard() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        card.addView(icon(org.perazimchurch.app.R.drawable.ic_game_trophy, 48), new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout words = new LinearLayout(activity);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(12), 0, 0, 0);
        addText(words, "Church leaderboard", 19, true);
        addText(words, "See who is climbing this week. You choose whether your first name appears.", 14, false);
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        card.setClickable(true);
        card.setContentDescription("Open the church leaderboard");
        card.setOnClickListener(v -> leaderboard(false));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(16);
        page.addView(card, params);
    }

    private void leaderboard(boolean allTime) {
        if (!activeOwner()) return;
        flushStars();
        screen("Leaderboard", allTime ? "All-time stars from the whole church" : "Stars earned this week across the church", true);
        LinearLayout tabs = new LinearLayout(activity);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        page.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < 2; i++) {
            boolean tabAll = i == 1;
            Button tab = new Button(activity);
            styleButton(tab, tabAll ? "All time" : "This week", tabAll == allTime);
            tab.setOnClickListener(v -> { if (tabAll != allTime) leaderboard(tabAll); });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
            params.setMargins(dp(2), 0, dp(2), dp(8));
            tabs.addView(tab, params);
        }
        SessionManager session = SessionManager.getInstance(activity);
        boolean guest = session.isGuest();
        String token = guest ? null : session.getAuthToken();
        if (guest) {
            text("Sign in from Profile to add your stars to the church leaderboard.", 15, false);
        } else {
            optInRow(token);
        }
        LinearLayout board = new LinearLayout(activity);
        board.setOrientation(LinearLayout.VERTICAL);
        page.addView(board, new LinearLayout.LayoutParams(-1, -2));
        addText(board, "Loading the leaderboard…", 15, false);
        GamesLeaderboardRemoteSource.leaderboard(activity, token, allTime, new GamesLeaderboardRemoteSource.Callback() {
            @Override public void onSuccess(@NonNull JSONObject json) {
                if (!isShowing()) return;
                board.removeAllViews();
                renderBoard(board, json);
            }
            @Override public void onError(int statusCode, @NonNull String message) {
                if (!isShowing()) return;
                board.removeAllViews();
                addText(board, "The leaderboard needs an internet connection. Your stars are saved on this phone and will be added when you're back online.", 15, false);
            }
        });
    }

    private void optInRow(String token) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        TextView label = new TextView(activity);
        label.setText("Show my first name on the leaderboard");
        label.setTextSize(15);
        label.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.Switch toggle = new android.widget.Switch(activity);
        toggle.setEnabled(false);
        toggle.setContentDescription("Show my first name on the leaderboard");
        row.addView(toggle);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        page.addView(row, params);
        GamesLeaderboardRemoteSource.profile(activity, token, new GamesLeaderboardRemoteSource.Callback() {
            @Override public void onSuccess(@NonNull JSONObject json) {
                toggle.setChecked(json.optBoolean("optIn", false));
                if (!json.optBoolean("eligible", false)) {
                    label.setText("The church leaderboard is open to adult members. Your stars stay on this phone.");
                    return;
                }
                String name = json.optString("displayName", "");
                if (!name.isEmpty()) label.setText("Show me as \u201c" + name + "\u201d on the leaderboard");
                toggle.setEnabled(true);
                toggle.setOnCheckedChangeListener((button, checked) -> {
                    toggle.setEnabled(false);
                    GamesLeaderboardRemoteSource.setOptIn(activity, token, checked, new GamesLeaderboardRemoteSource.Callback() {
                        @Override public void onSuccess(@NonNull JSONObject result) { if (isShowing()) leaderboard(false); }
                        @Override public void onError(int statusCode, @NonNull String message) {
                            toggle.setOnCheckedChangeListener(null);
                            toggle.setChecked(!checked);
                            toggle.setEnabled(true);
                            Toast.makeText(activity, "Could not save. Check your connection and try again.", Toast.LENGTH_SHORT).show();
                        }
                    });
                });
            }
            @Override public void onError(int statusCode, @NonNull String message) {
                label.setText("Connect to the internet to choose whether your name appears.");
            }
        });
    }

    private void renderBoard(LinearLayout board, JSONObject json) {
        org.json.JSONArray entries = json.optJSONArray("entries");
        int count = entries == null ? 0 : entries.length();
        if (count == 0) {
            addText(board, "No one has joined the leaderboard yet. Turn on your name above and be the first to climb.", 15, false);
        } else {
            podium(board, entries);
            for (int i = 0; i < count; i++) {
                JSONObject e = entries.optJSONObject(i);
                if (e != null) boardRow(board, e);
            }
        }
        JSONObject me = json.optJSONObject("me");
        if (me != null) addText(board, "You are #" + me.optInt("rank") + " with " + me.optInt("points") + " stars.", 15, true);
    }

    /** Top three on raised glass steps: second, first (tallest, with a crown), third. */
    private void podium(LinearLayout board, org.json.JSONArray entries) {
        LinearLayout steps = new LinearLayout(activity);
        steps.setOrientation(LinearLayout.HORIZONTAL);
        steps.setGravity(Gravity.BOTTOM);
        int[] order = {1, 0, 2};
        int[] heights = {96, 128, 76};
        for (int k = 0; k < 3; k++) {
            int index = order[k];
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            JSONObject e = index < entries.length() ? entries.optJSONObject(index) : null;
            if (e != null) {
                if (index == 0) column.addView(icon(org.perazimchurch.app.R.drawable.ic_game_crown, 40), new LinearLayout.LayoutParams(dp(40), dp(40)));
                TextView name = new TextView(activity);
                name.setText(e.optString("name"));
                name.setTextSize(15);
                name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                name.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
                name.setGravity(Gravity.CENTER);
                name.setSingleLine(true);
                column.addView(name, new LinearLayout.LayoutParams(-1, -2));
                TextView step = new TextView(activity);
                step.setText(e.optInt("rank") + "\n" + e.optInt("points") + " \u2605");
                step.setTextSize(16);
                step.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                step.setGravity(Gravity.CENTER);
                step.setTextColor(index == 0 ? PerazimTheme.COLOR_BG_DEEP : PerazimTheme.COLOR_TEXT_PRIMARY);
                step.setBackground(shape(index == 0 ? PerazimTheme.COLOR_ORANGE_BRAND : PerazimTheme.COLOR_SURFACE));
                column.addView(step, new LinearLayout.LayoutParams(-1, dp(heights[k])));
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
            params.setMargins(dp(4), 0, dp(4), 0);
            steps.addView(column, params);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(16);
        board.addView(steps, params);
    }

    private void boardRow(LinearLayout board, JSONObject e) {
        boolean me = e.optBoolean("me", false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setBackground(shape(me ? PerazimTheme.COLOR_ORANGE_BRAND : PerazimTheme.COLOR_SURFACE));
        int ink = me ? PerazimTheme.COLOR_BG_DEEP : PerazimTheme.COLOR_TEXT_PRIMARY;
        TextView rank = new TextView(activity);
        rank.setText("#" + e.optInt("rank"));
        rank.setTextSize(16);
        rank.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        rank.setTextColor(ink);
        row.addView(rank, new LinearLayout.LayoutParams(dp(48), -2));
        TextView name = new TextView(activity);
        name.setText(e.optString("name") + (me ? " (you)" : ""));
        name.setTextSize(16);
        name.setTextColor(ink);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView points = new TextView(activity);
        points.setText(e.optInt("points") + " \u2605");
        points.setTextSize(16);
        points.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        points.setTextColor(ink);
        row.addView(points);
        row.setContentDescription("Rank " + e.optInt("rank") + ", " + e.optString("name") + (me ? ", you" : "") + ", " + e.optInt("points") + " stars");
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        board.addView(row, params);
    }
    private static long today() {
        long now = System.currentTimeMillis();
        return (now + java.util.TimeZone.getDefault().getOffset(now)) / 86_400_000L;
    }
    private int currentStreak() {
        long last = scores.getLong(scorePrefix + "streakDay", -1);
        int streak = scores.getInt(scorePrefix + "streak", 0);
        return last >= today() - 1 ? streak : 0;
    }
    private void recordPlay() {
        long last = scores.getLong(scorePrefix + "streakDay", -1);
        int next = org.perazimchurch.app.domain.games.GameStreak.next(last, today(), scores.getInt(scorePrefix + "streak", 0));
        scores.edit().putLong(scorePrefix + "streakDay", today()).putInt(scorePrefix + "streak", next).apply();
    }

    /** Row that holds two game-picker tiles side by side; closed after the second tile. */
    private LinearLayout openRow;

    private void gameCard(int artId, String title, String family, String progress,
                          String accessibleProgress, Runnable start) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(9), dp(9), dp(9), dp(9));
        GradientDrawable fill = shape(PerazimTheme.COLOR_SURFACE_SOLID);
        fill.setStroke(dp(1), PerazimTheme.isLight() ? Color.parseColor("#E7D5EC") : Color.parseColor("#4A3554"));
        card.setBackground(fill);
        card.setFocusable(true);
        ImageView art = new ImageView(activity);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setImageResource(artId);
        art.setBackground(shape(PerazimTheme.COLOR_SURFACE_2_SOLID));
        art.setClipToOutline(true);
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (artId == org.perazimchurch.app.R.drawable.game_art_quiz) art.setPadding(dp(6), dp(6), dp(6), dp(6));
        card.addView(art, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setPadding(dp(9), 0, dp(3), 0);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        card.addView(body, bodyParams);
        TextView name = pickerText(title, 12, true, PerazimTheme.COLOR_TEXT_PRIMARY);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        body.addView(name);
        TextView type = pickerText(family, 10, false, PerazimTheme.COLOR_TEXT_SECONDARY);
        body.addView(type);
        TextView saved = pickerText(progress, 10, false, PerazimTheme.COLOR_TEXT_SECONDARY);
        // Wraps onto as many lines as it needs, so the full progress shows on each tile. No ellipsis.
        saved.setMaxLines(Integer.MAX_VALUE);
        body.addView(saved);
        TextView arrow = pickerText("›", 18, true, PerazimTheme.COLOR_SUCCESS);
        card.addView(arrow, new LinearLayout.LayoutParams(dp(16), -2));
        card.setMinimumHeight(dp(66));
        card.setContentDescription(title + ", " + family + ". Level progress: " + accessibleProgress
                + (progress.contains("Best ") ? ". " + progress.substring(progress.indexOf("Best ")) : "") + ". Open game.");
        card.setOnClickListener(v -> {
            if (!activeOwner()) return;
            feedback().click(v);
            start.run();
        });
        GameFx.attachPress(card);
        if (openRow == null) {
            openRow = new LinearLayout(activity);
            openRow.setGravity(Gravity.TOP);
            page.addView(openRow, wrapParams(7));
        }
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1f);
        cell.setMargins(dp(3), 0, dp(3), 0);
        openRow.addView(card, cell);
        if (openRow.getChildCount() == 2) openRow = null;
    }

    private TextView pickerText(String value, int size, boolean bold, int color) {
        TextView text = new TextView(activity);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setMaxLines(1);
        return text;
    }

    private String bestLineOf(String key, int total) {
        String full = scorePrefix + key;
        return scores.contains(full) ? "Your best: " + scores.getInt(full, 0) + "/" + total : "Your best: not played yet";
    }

    private String modeBestLine(Mode selected, int total) {
        String key = scorePrefix + selected.name();
        return scores.contains(key) ? "Your best: " + scores.getInt(key, 0) + "/" + total : "Your best: not played yet";
    }

    private void startMode(Mode selected) {
        mode = selected;
        quizAnswered = false;
        quizChosen = null;
        if (mode == Mode.LADDER) { startLadder(); return; }
        List<Card> pool;
        if (mode == Mode.QUIZ) pool = BibleBanks.quiz(activity, Levels.band(campaignLevel));
        else if (mode == Mode.VERSE_ORDER) pool = BibleBanks.verses(activity, Levels.band(campaignLevel));
        else pool = characterCards();
        round = new Round(pool, seed);
        question();
    }

    private List<Card> characterCards() {
        List<Card> cards = new ArrayList<>();
        int clues = 3 - band(campaignLevel);
        for (WhoAmIBank.Person person : WhoAmIBank.PEOPLE) {
            cards.add(BibleGames.character(String.join("\n", person.clues.subList(0, clues)), person.answer,
                    person.reference, person.explanation, person.hint, person.aliases));
        }
        return cards;
    }

    // ---- Custom games: Word Search, Memory Match, Story Timeline, Mini Crossword, Road to Jerusalem ----

    private String solvedLine(String key) {
        int n = scores.getInt(scorePrefix + key, 0);
        return n == 0 ? "Solved: not yet" : "Solved: " + n + (n == 1 ? " time" : " times");
    }

    private void solvedOnce(String key) {
        scores.edit().putInt(scorePrefix + key, scores.getInt(scorePrefix + key, 0) + 1).apply();
    }

    private FeedbackManager feedback() { return ui.feedback(); }

    private String speak(GameAudio.Reaction reaction) {
        return GameAudio.get(activity).announce(campaignId, reaction);
    }

    /**
     * Answer cue for the hub games. With a view, GameFx pulses it when right or shakes it when wrong, and plays the
     * sound and haptic. Without one (a reveal, or a move with no tile) only the sound plays, as before.
     */
    private void answerCue(View view, boolean correct) {
        if (view == null) {
            GameAudio.get(activity).answerFeedback(correct);
            return;
        }
        float elevation = view.getElevation();
        if (correct) GameFx.correct(view); else GameFx.wrong(view);
        // GameFx.pulse raises the elevation and never lowers it. Put it back once the pulse has ended.
        handler.postDelayed(() -> view.setElevation(elevation), 400);
    }

    /** Runs the next screen after the answer pause, so the answer's tile states show first. */
    private void pauseThen(Runnable next) {
        handler.postDelayed(() -> { if (isShowing() && activeOwner()) next.run(); }, ANSWER_PAUSE_MS);
    }

    /**
     * Answer tile states. The chosen tile shows right or wrong. When the chosen tile was wrong, or nothing was
     * chosen (a reveal), the right answer is marked too. Every other tile dims. All tiles lock.
     */
    private void markAnswer(List<Button> tiles, View chosen, boolean right, String rightAnswer) {
        int chosenIndex = chosen == null ? -1 : tiles.indexOf(chosen);
        int rightIndex = -1;
        for (int i = 0; i < tiles.size() && rightIndex < 0; i++) {
            if (String.valueOf(tiles.get(i).getTag()).equals(rightAnswer)) rightIndex = i;
        }
        AnswerTileStates.State[] states = AnswerTileStates.states(tiles.size(), chosenIndex, rightIndex, right);
        for (int i = 0; i < tiles.size(); i++) {
            Button tile = tiles.get(i);
            String label = String.valueOf(tile.getTag());
            tile.setEnabled(false);
            switch (states[i]) {
                case CHOSEN_RIGHT:
                case ANSWER_MARKED:
                    styleTile(tile, label, true);
                    break;
                case CHOSEN_WRONG:
                    styleTile(tile, label, false);
                    break;
                default:
                    tile.setAlpha(0.4f);
                    break;
            }
        }
    }

    /**
     * Right uses a purple tint with a purple stroke; wrong uses a soft orange tint. The ✓ and ✗ marks carry the
     * state too, so the colour is never the only signal.
     */
    private void styleTile(Button tile, String label, boolean right) {
        boolean light = PerazimTheme.isLight();
        styleButton(tile, (right ? "✓ " : "✗ ") + label, false);
        GradientDrawable state = shape(right
                ? (light ? Color.parseColor("#F5ECF7") : Color.argb(66, 138, 43, 163))
                : (light ? Color.parseColor("#FFF1E5") : Color.argb(51, 225, 125, 47)));
        state.setStroke(dp(2), right ? PerazimTheme.COLOR_SUCCESS : PerazimTheme.COLOR_ORANGE_BRAND);
        tile.setBackground(state);
        tile.setTextColor(right
                ? (light ? Color.parseColor("#681A7D") : Color.parseColor("#E2C4F5"))
                : (light ? Color.parseColor("#8A4A12") : Color.parseColor("#F8C894")));
    }

    /** Text-only action, used for Reveal answer. No fill and muted text, so it does not look like an answer choice. */
    private Button quietButton(String label) {
        Button view = new Button(activity);
        view.setText(label);
        view.setAllCaps(false);
        view.setSoundEffectsEnabled(false);
        view.setTextSize(14);
        view.setTextColor(PerazimTheme.COLOR_TEXT_SECONDARY);
        view.setBackgroundColor(Color.TRANSPARENT);
        view.setMinHeight(dp(40));
        view.setMinimumHeight(dp(40));
        view.setPadding(dp(12), dp(4), dp(12), dp(4));
        view.setGravity(Gravity.CENTER);
        view.setStateListAnimator(null);
        view.setElevation(0f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(2);
        params.bottomMargin = dp(10);
        page.addView(view, params);
        GameFx.attachPress(view);
        return view;
    }

    private String helpNote(String tip) {
        String line = speak(GameAudio.Reaction.HELP);
        return line.isEmpty() ? tip : tip + "\n" + line;
    }

    private void addHelpTip(String tip) {
        Button help = button("Show a tip", false);
        TextView note = text("", 13, false);
        note.setVisibility(View.GONE);
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        help.setOnClickListener(v -> {
            if (!activeOwner()) return;
            note.setText(helpNote(tip));
            note.setVisibility(View.VISIBLE);
            help.setEnabled(false);
        });
    }

    private void wordSearch() {
        WordSearch game = new WordSearch(seed, 4 + band(campaignLevel));
        screen("Word Search", stage() + "\nSwipe from the first letter of a word to its last. Or tap the first letter, then the last.", true);
        TextView status = text("Found 0 of " + game.words().size(), 16, true);
        TextView[][] cells = new TextView[WordSearch.SIZE][WordSearch.SIZE];
        Set<Integer> foundCells = new HashSet<>();
        // Swipe in progress: start row, start column, current row, current column. Row -1 when no swipe is active.
        int[] drag = {-1, -1, -1, -1};
        // Tap fallback for TalkBack and touch-only use: the first letter a tap picked, waiting for the last. Row -1 when none.
        int[] pick = {-1, -1};
        LinearLayout grid = new LinearLayout(activity);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setBackground(shape(PerazimTheme.COLOR_SURFACE_2));
        grid.setPadding(dp(6), dp(6), dp(6), dp(6));
        grid.setContentDescription("Word search grid. Swipe across a word, or tap its first letter and then its last.");
        for (int r = 0; r < WordSearch.SIZE; r++) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < WordSearch.SIZE; c++) {
                TextView cell = new TextView(activity);
                cell.setSoundEffectsEnabled(false);
                cell.setText(String.valueOf(game.letter(r, c)));
                cell.setGravity(Gravity.CENTER);
                cell.setTextSize(16);
                cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                cell.setBackground(shape(PerazimTheme.COLOR_SURFACE_SOLID));
                cell.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
                cells[r][c] = cell;
                row.addView(cell, new LinearLayout.LayoutParams(0, dp(36), 1f));
            }
            grid.addView(row);
        }
        // One listener for the whole grid: a straight swipe from the first letter to the last is one selection.
        grid.setOnTouchListener((v, event) -> {
            if (game.complete()) return false;
            float x = event.getX(), y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    int[] at = wordCellAt(cells, x, y);
                    if (at == null) return false;
                    if (grid.getParent() != null) grid.getParent().requestDisallowInterceptTouchEvent(true);
                    drag[0] = at[0]; drag[1] = at[1]; drag[2] = at[0]; drag[3] = at[1];
                    feedback().gameCue(FeedbackManager.GameCue.PICK);
                    paintWordSearch(cells, foundCells, drag, pick);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (drag[0] < 0) return false;
                    int[] at = wordCellAt(cells, x, y);
                    if (at != null && (at[0] != drag[2] || at[1] != drag[3])) {
                        drag[2] = at[0];
                        drag[3] = at[1];
                        paintWordSearch(cells, foundCells, drag, pick);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    if (drag[0] < 0) return false;
                    int[] at = wordCellAt(cells, x, y);
                    if (at != null) { drag[2] = at[0]; drag[3] = at[1]; }
                    int sr = drag[0], sc = drag[1], er = drag[2], ec = drag[3];
                    drag[0] = -1;
                    v.performClick();
                    if (sr == er && sc == ec) {
                        // A tap, not a swipe. The first tap picks a first letter and the next tap picks the last.
                        if (pick[0] < 0) {
                            pick[0] = sr;
                            pick[1] = sc;
                            feedback().gameCue(FeedbackManager.GameCue.PICK);
                            Toast.makeText(activity, "Now tap the last letter of the word.", Toast.LENGTH_SHORT).show();
                        } else if (pick[0] == sr && pick[1] == sc) {
                            pick[0] = -1;
                            pick[1] = -1;
                        } else {
                            int pr = pick[0], pc = pick[1];
                            pick[0] = -1;
                            pick[1] = -1;
                            wordSearchTry(game, cells, foundCells, status, pr, pc, er, ec);
                        }
                        paintWordSearch(cells, foundCells, null, pick);
                        return true;
                    }
                    pick[0] = -1;
                    pick[1] = -1;
                    wordSearchTry(game, cells, foundCells, status, sr, sc, er, ec);
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    drag[0] = -1;
                    paintWordSearch(cells, foundCells, null, pick);
                    return true;
                }
                default:
                    return drag[0] >= 0;
            }
        });
        page.addView(grid, wrapParams(12));
        StringBuilder list = new StringBuilder("Find: ");
        for (String w : game.words()) list.append(w).append("   ");
        text(list.toString().trim(), 16, false);
        addHelpTip("Pick a name from the list, then swipe from its first letter to its last, or tap the first and last letters.");
        button("All levels", false).setOnClickListener(v -> showCampaign(campaignId));
    }

    /** Checks one selection from {@code (sr, sc)} to {@code (er, ec)}. Swipe and tap both use this. */
    private void wordSearchTry(WordSearch game, TextView[][] cells, Set<Integer> foundCells, TextView status,
                               int sr, int sc, int er, int ec) {
        int[][] hit = game.select(sr, sc, er, ec);
        if (hit != null) {
            for (int[] p : hit) foundCells.add(p[0] * WordSearch.SIZE + p[1]);
            addStar();
            answerCue(cells[er][ec], true);
            status.setText("Found " + game.found().size() + " of " + game.words().size());
            paintWordSearch(cells, foundCells, null, null);
            if (game.complete()) {
                solvedOnce("WORD_SEARCH");
                feedback().gameCue(FeedbackManager.GameCue.FOUND_ALL);
                solvedResultPaused(3, "All " + game.words().size() + " words found");
            }
        } else {
            answerCue(cells[er][ec], false);
            paintWordSearch(cells, foundCells, null, null);
            Toast.makeText(activity, "Not a word in that line. Try again.", Toast.LENGTH_SHORT).show();
        }
    }

    /** The grid cell under a point in the grid's own coordinates, as {row, column}, or null between cells. */
    private int[] wordCellAt(TextView[][] cells, float x, float y) {
        for (int r = 0; r < cells.length; r++) {
            for (int c = 0; c < cells[r].length; c++) {
                TextView cell = cells[r][c];
                View row = (View) cell.getParent();
                float left = row.getLeft() + cell.getLeft();
                float top = row.getTop() + cell.getTop();
                if (x >= left && x < left + cell.getWidth() && y >= top && y < top + cell.getHeight()) {
                    return new int[] {r, c};
                }
            }
        }
        return null;
    }

    /**
     * Paints the grid: found words in ghost purple, the tap-picked first letter and the swipe in progress in soft
     * purple. A swipe that is not a straight line only shows its start cell. Pass null for a part that is not active.
     */
    private void paintWordSearch(TextView[][] cells, Set<Integer> foundCells, int[] swipe, int[] pick) {
        Set<Integer> live = new HashSet<>();
        if (pick != null && pick[0] >= 0) live.add(pick[0] * WordSearch.SIZE + pick[1]);
        if (swipe != null && swipe[0] >= 0) {
            int dr = Integer.signum(swipe[2] - swipe[0]), dc = Integer.signum(swipe[3] - swipe[1]);
            int span = Math.max(Math.abs(swipe[2] - swipe[0]), Math.abs(swipe[3] - swipe[1]));
            boolean straight = swipe[0] == swipe[2] || swipe[1] == swipe[3]
                    || Math.abs(swipe[2] - swipe[0]) == Math.abs(swipe[3] - swipe[1]);
            int steps = straight ? span + 1 : 1;
            for (int i = 0; i < steps; i++) live.add((swipe[0] + dr * i) * WordSearch.SIZE + (swipe[1] + dc * i));
        }
        for (int r = 0; r < cells.length; r++) {
            for (int c = 0; c < cells[r].length; c++) {
                int index = r * WordSearch.SIZE + c;
                cells[r][c].setBackground(shape(live.contains(index) ? PerazimTheme.COLOR_PURPLE_SOFT
                        : foundCells.contains(index) ? PerazimTheme.COLOR_PURPLE_GHOST : PerazimTheme.COLOR_SURFACE_SOLID));
            }
        }
    }

    private void memoryMatch() {
        MemoryMatch game = new MemoryMatch(seed, 4 + 2 * band(campaignLevel));
        screen("Memory Match", stage() + "\nFlip two tiles. Match the pairs in as few moves as you can.", true);
        TextView status = text("0 / " + game.tiles().size() / 2 + " pairs · 0 moves", 16, true);
        LinearLayout reference = ui.panel();
        addText(reference, "Scripture connection", 12, true);
        TextView reveal = addText(reference, "Flip a card to see its verse reference.", 14, false);
        int cols = 4;
        TextView[] tileViews = new TextView[game.tiles().size()];
        LinearLayout grid = new LinearLayout(activity);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < tileViews.length; i += cols) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < i + cols && j < tileViews.length; j++) {
                final int index = j;
                TextView tile = new TextView(activity);
                tile.setSoundEffectsEnabled(false);
                tile.setGravity(Gravity.CENTER);
                tile.setTextSize(14);
                tile.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                tileViews[j] = tile;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(78), 1f);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(tile, lp);
                tile.setOnClickListener(v -> {
                    if (!activeOwner() || game.complete() || game.mismatchShowing() || !game.flip(index)) return;
                    if (game.mismatchShowing()) {
                        answerCue(tile, false);
                    }
                    else if (game.tiles().get(index).matched) answerCue(tile, true);
                    else feedback().gameCue(FeedbackManager.GameCue.PICK);
                    refreshTiles(game, tileViews);
                    int matched = 0;
                    for (MemoryMatch.Tile item : game.tiles()) if (item.matched) matched++;
                    status.setText(matched / 2 + " / " + game.tiles().size() / 2 + " pairs · " + game.moves() + " moves");
                    MemoryMatch.Tile t = game.tiles().get(index);
                    reveal.setText(t.faceUp || t.matched ? t.symbol.reference : "");
                    if (game.complete()) {
                        addStar();
                        solvedOnce("MEMORY_MATCH");
                        feedback().gameCue(FeedbackManager.GameCue.FOUND_ALL);
                        status.setText("Complete in " + game.moves() + " moves.");
                        int pairs = game.tiles().size() / 2;
                        int stars = game.moves() <= pairs + 2 ? 3 : game.moves() <= pairs * 2 ? 2 : 1;
                        solvedResultPaused(stars, pairs + " pairs found in " + game.moves() + " moves");
                    } else if (game.mismatchShowing()) {
                        handler.postDelayed(() -> {
                            game.hideMismatch();
                            refreshTiles(game, tileViews);
                        }, 800);
                    }
                });
            }
            grid.addView(row);
        }
        refreshTiles(game, tileViews);
        page.addView(grid, wrapParams(12));
        addHelpTip("Notice where each card was before it turns back over.");
        button("All levels", false).setOnClickListener(v -> showCampaign(campaignId));
    }

    private void refreshTiles(MemoryMatch game, TextView[] views) {
        List<MemoryMatch.Tile> tiles = game.tiles();
        for (int i = 0; i < views.length; i++) {
            MemoryMatch.Tile t = tiles.get(i);
            boolean shown = t.faceUp || t.matched;
            views[i].setText(t.matched ? "✓ " + t.symbol.label : shown ? t.symbol.label : "✦");
            views[i].setContentDescription(t.matched ? "Matched " + t.symbol.label : shown ? t.symbol.label : "Flip card " + (i + 1));
            views[i].setTextColor(shown ? PerazimTheme.COLOR_TEXT_DARK : PerazimTheme.COLOR_TEXT_PRIMARY);
            views[i].setBackground(shape(t.matched ? 0xFFF8C894
                    : shown ? PerazimTheme.COLOR_WARM_CREAM : PerazimTheme.COLOR_PURPLE_MUTED));
        }
    }

    private void timeline() {
        TimelineSort game = new TimelineSort(seed, 4 + 2 * band(campaignLevel));
        screen("Story Timeline", stage() + "\nDrag the next Bible event onto the timeline.", true);
        TextView status = text("Placed 0 of " + game.ordered().size(), 16, true);
        LinearLayout ordered = ui.panel();
        addText(ordered, "Your timeline", 13, true);
        final TextView nextSlot = addText(ordered, "What happened first?", 13, false);
        List<TimelineSort.Event> events = game.shuffled();
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        for (int i = 0; i < events.size(); i++) {
            final int index = i;
            Button chip = button(events.get(i).title, false);
            float[] down = new float[2];
            boolean[] dragging = {false};
            // A press that moves past touch slop drags the event; a press that does not is a tap and places it.
            chip.setOnTouchListener((v, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        down[0] = event.getRawX();
                        down[1] = event.getRawY();
                        dragging[0] = false;
                        // Keep the page from scrolling while a chip is pressed, so a vertical drag moves the chip.
                        if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getRawX() - down[0], dy = event.getRawY() - down[1];
                        if (!dragging[0] && Math.hypot(dx, dy) > slop) {
                            dragging[0] = true;
                            v.bringToFront();
                        }
                        if (dragging[0]) {
                            v.setTranslationX(dx);
                            v.setTranslationY(dy);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!dragging[0]) {
                            v.performClick();
                            timelinePlace(game, events, index, chip, nextSlot, ordered, status, false);
                        } else if (isOver(nextSlot, event.getRawX(), event.getRawY())) {
                            timelinePlace(game, events, index, chip, nextSlot, ordered, status, true);
                        } else {
                            v.setTranslationX(0);
                            v.setTranslationY(0);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setTranslationX(0);
                        v.setTranslationY(0);
                        return true;
                    default:
                        return false;
                }
            });
        }
        addHelpTip("Think of what had to happen before the other events could take place.");
        button("All levels", false).setOnClickListener(v -> showCampaign(campaignId));
    }

    /** Places an event on the timeline. A right placement adds it to the timeline. A wrong one snaps the chip back. */
    private void timelinePlace(TimelineSort game, List<TimelineSort.Event> events, int index, View chip,
                               TextView nextSlot, LinearLayout ordered, TextView status, boolean dropped) {
        if (game.isPlaced(index)) return;
        chip.setTranslationX(0);
        chip.setTranslationY(0);
        boolean placed = game.tap(index);
        TimelineSort.Event event = events.get(index);
        GameMissLog.answered(activity, "story_timeline", event.title, placed);
        if (placed) {
            addStar();
            ordered.removeView(nextSlot);
            TextView row = addText(ordered, game.placed() + ". " + event.title + " · " + event.reference, 14, true);
            answerCue(row, true);
            nextSlot.setText("What happened next?");
            ordered.addView(nextSlot);
            chip.setVisibility(View.GONE);
            status.setText("Placed " + game.placed() + " of " + game.ordered().size());
            if (game.complete()) {
                solvedOnce("TIMELINE");
                feedback().gameCue(FeedbackManager.GameCue.FOUND_ALL);
                int stars = game.mistakes() == 0 ? 3 : game.mistakes() < game.ordered().size() ? 2 : 1;
                solvedResultPaused(stars, game.ordered().size() + " events placed · " + game.mistakes() + " mistakes");
            }
        } else {
            answerCue(dropped ? nextSlot : chip, false);
            Toast.makeText(activity, "Not yet. Think about what comes first in the story.", Toast.LENGTH_SHORT).show();
        }
    }

    /** True when a screen point is over the view, with a little margin so a near miss still counts. */
    private boolean isOver(View target, float rawX, float rawY) {
        int[] at = new int[2];
        target.getLocationOnScreen(at);
        float pad = dp(24);
        return rawX >= at[0] - pad && rawX <= at[0] + target.getWidth() + pad
                && rawY >= at[1] - pad && rawY <= at[1] + target.getHeight() + pad;
    }

    private void miniCrossword() {
        MiniCrossword cw = new MiniCrossword();
        screen("Mini Crossword", "Fill in the grid from the clues below. Tap Check to see which letters are right.", true);
        EditText[][] cells = new EditText[MiniCrossword.SIZE][MiniCrossword.SIZE];
        LinearLayout grid = new LinearLayout(activity);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setBackground(shape(PerazimTheme.COLOR_SURFACE_2));
        grid.setPadding(dp(6), dp(6), dp(6), dp(6));
        for (int r = 0; r < MiniCrossword.SIZE; r++) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < MiniCrossword.SIZE; c++) {
                if (!cw.isLetter(r, c)) {
                    View black = new View(activity);
                    black.setBackgroundColor(PerazimTheme.COLOR_BG_DEEP);
                    row.addView(black, new LinearLayout.LayoutParams(0, dp(52), 1f));
                    continue;
                }
                EditText cell = new EditText(activity);
                cell.setGravity(Gravity.CENTER);
                cell.setSingleLine(true);
                cell.setTextSize(20);
                cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                cell.setBackground(shape(PerazimTheme.COLOR_SURFACE_SOLID));
                cell.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
                cell.setPadding(0, 0, 0, 0);
                cell.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
                cell.setFilters(new android.text.InputFilter[]{
                        new android.text.InputFilter.AllCaps(), new android.text.InputFilter.LengthFilter(1)});
                cell.setBackground(shape(PerazimTheme.COLOR_SURFACE));
                cells[r][c] = cell;
                row.addView(cell, new LinearLayout.LayoutParams(0, dp(52), 1f));
            }
            grid.addView(row);
        }
        page.addView(grid, wrapParams(12));
        for (MiniCrossword.Clue clue : cw.clues()) {
            text(clue.number + " " + clue.direction + ": " + clue.text, 15, false);
        }
        TextView status = text("", 16, true);
        button("Check my answers", true).setOnClickListener(v -> {
            feedback().click(v);
            String[][] typed = new String[MiniCrossword.SIZE][MiniCrossword.SIZE];
            int right = 0, total = 0;
            for (int r = 0; r < MiniCrossword.SIZE; r++) {
                for (int c = 0; c < MiniCrossword.SIZE; c++) {
                    if (cells[r][c] == null) { typed[r][c] = ""; continue; }
                    typed[r][c] = cells[r][c].getText().toString();
                    total++;
                    boolean ok = cw.matches(r, c, typed[r][c]);
                    if (ok) right++;
                    cells[r][c].setBackgroundColor(typed[r][c].isEmpty() ? PerazimTheme.COLOR_SURFACE
                            : ok ? 0x6610B981 : 0x66EF4444);
                }
            }
            if (cw.solved(typed)) {
                addStar();
                solvedOnce("CROSSWORD");
                feedback().gameCue(FeedbackManager.GameCue.FOUND_ALL);
                feedback().celebrateIn(getWindow());
                status.setText("Solved. Every answer is right.");
            } else {
                feedback().gameCue(FeedbackManager.GameCue.MISS);
                status.setText(right + " of " + total + " letters are right so far.");
            }
        });
    }

    private void roadToJerusalem() {
        RoadToJerusalem game = new RoadToJerusalem(seed, band(campaignLevel));
        List<FillTheGap.Verse> verses = GameBanks.verses(activity, Levels.band(campaignLevel));
        screen("Road to Jerusalem", stage() + "\nRoll the die or answer a verse. Reach Jerusalem first.", true);
        text("● You    ◆ Phone    + Boost    − Setback", 12, true);
        LinearLayout board = ui.panel();
        TextView[] squares = new TextView[game.finish() + 1];
        for (int row = game.finish() / 5 - 1; row >= 0; row--) {
            LinearLayout line = new LinearLayout(activity);
            for (int col = 0; col < 5; col++) {
                int sq = row * 5 + 1 + (row % 2 == 0 ? col : 4 - col);
                line.addView(roadCell(squares, sq), new LinearLayout.LayoutParams(0, dp(49), 1f));
            }
            board.addView(line);
        }
        LinearLayout end = new LinearLayout(activity);
        end.addView(roadCell(squares, 0), new LinearLayout.LayoutParams(0, dp(52), 1));
        board.addView(end);
        refreshRoad(game, squares);
        TextView status = text("Your turn", 15, true);
        Button roll = button("Roll the die", true);
        Button verse = button("Answer a short verse for a bigger move", false);
        LinearLayout verseArea = ui.panel();
        verseArea.setVisibility(View.GONE);
        List<Button> controls = new ArrayList<>();
        controls.add(roll);
        controls.add(verse);
        int[] round = {0};
        roll.setOnClickListener(v -> {
            if (!activeOwner() || game.finished()) return;
            setEnabledAll(controls, false);
            RoadToJerusalem.Move mine = game.turn(true);
            roadMove(game, squares, status, controls, mine,
                    "You rolled " + mine.roll + "." + (mine.note == null ? "" : " " + mine.note));
        });
        verse.setOnClickListener(v -> {
            if (!activeOwner() || game.finished()) return;
            setEnabledAll(controls, false);
            roadVerse(game, verses, squares, status, controls, verseArea, round[0]++);
        });
        addHelpTip("Orange marks your traveller. A plus moves you forward and a minus sends you back. "
                + "A right verse moves you " + RoadToJerusalem.ANSWER_RIGHT_MOVE + ", a wrong one "
                + RoadToJerusalem.ANSWER_WRONG_MOVE + ".");
    }

    /** A short verse for the player's turn, shown in a panel under the road controls. */
    private void roadVerse(RoadToJerusalem game, List<FillTheGap.Verse> verses, TextView[] squares, TextView status,
                           List<Button> controls, LinearLayout area, int round) {
        FillTheGap.Question question = new FillTheGap(verses, seed + round).current();
        area.removeAllViews();
        area.setVisibility(View.VISIBLE);
        addText(area, "Choose the missing word. A right word moves you " + RoadToJerusalem.ANSWER_RIGHT_MOVE
                + ", a wrong one " + RoadToJerusalem.ANSWER_WRONG_MOVE + ".", 13, false);
        addText(area, question.before + "_____" + question.after, 18, true);
        List<Button> tiles = new ArrayList<>();
        for (String choice : question.choices) {
            Button option = ui.button(area, choice, false);
            option.setTag(choice);
            tiles.add(option);
            option.setOnClickListener(v -> {
                if (!activeOwner()) return;
                boolean right = choice.equals(question.answer);
                answerCue(option, right);
                markAnswer(tiles, option, right, question.answer);
                pauseThen(() -> {
                    area.removeAllViews();
                    area.setVisibility(View.GONE);
                    RoadToJerusalem.Move mine = game.answerTurn(right);
                    String line = (right ? "Right word. " : "Not quite. The word was " + question.answer + " ("
                            + question.reference + "). ")
                            + "You moved " + mine.roll + "." + (mine.note == null ? "" : " " + mine.note);
                    roadMove(game, squares, status, controls, mine, line);
                });
            });
        }
    }

    /** Shows the player's move, cues the square it landed on, then lets the phone roll and re-enables the controls. */
    private void roadMove(RoadToJerusalem game, TextView[] squares, TextView status, List<Button> controls,
                          RoadToJerusalem.Move mine, String line) {
        status.setText(line);
        refreshRoad(game, squares);
        if (game.finished()) { finishRoad(game, squares); return; }
        int landing = Math.min(mine.from + mine.roll, game.finish());
        int effect = game.effect(landing);
        if (effect != 0) answerCue(squares[landing], effect > 0);
        else feedback().gameCue(FeedbackManager.GameCue.PICK);
        handler.postDelayed(() -> {
            if (!activeOwner() || !status.isAttachedToWindow()) return;
            RoadToJerusalem.Move theirs = game.turn(false);
            status.setText(line + "\nThe phone rolled " + theirs.roll + "." + (theirs.note == null ? "" : " " + theirs.note));
            refreshRoad(game, squares);
            if (game.finished()) finishRoad(game, squares);
            else setEnabledAll(controls, true);
        }, 650);
    }

    private void setEnabledAll(List<Button> buttons, boolean enabled) {
        for (Button b : buttons) b.setEnabled(enabled);
    }

    private TextView roadCell(TextView[] squares, int square) {
        TextView tile = new TextView(activity);
        tile.setTextSize(12);
        tile.setGravity(Gravity.CENTER);
        tile.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
        squares[square] = tile;
        return tile;
    }

    private void finishRoad(RoadToJerusalem game, TextView[] squares) {
        boolean won = "You".equals(game.winner());
        if (won) {
            addStar();
            solvedOnce("ROAD");
            answerCue(squares[game.finish()], true);
            solvedResultPaused(3, "You reached Jerusalem first");
        } else {
            String summary = "The phone reached Jerusalem first";
            saveResult(0, false, summary);
            showResult(0, false, summary, "Win the race to open the next road.");
        }
    }

    private void refreshRoad(RoadToJerusalem game, TextView[] squares) {
        for (int i = 0; i < squares.length; i++) {
            String label = i == 0 ? "Start" : i == game.finish() ? "✦ " + i : String.valueOf(i);
            int effect = game.effect(i);
            if (effect != 0) label += "\n" + (effect > 0 ? "+" : "") + effect;
            boolean you = game.playerAt() == i;
            boolean phone = game.computerAt() == i;
            if (you || phone) label += "\n" + (you ? "● " : "") + (phone ? "◆" : "");
            squares[i].setText(label);
            squares[i].setContentDescription((i == game.finish() ? "Jerusalem" : i == 0 ? "Start" : "Square " + i)
                    + (effect == 0 ? "" : " · " + effect) + (you ? " · You" : "") + (phone ? " · Phone" : ""));
            GradientDrawable tile = shape(you ? PerazimTheme.COLOR_ORANGE_GHOST : phone
                    ? PerazimTheme.COLOR_PURPLE_GHOST : PerazimTheme.COLOR_SURFACE_2_SOLID);
            tile.setStroke(dp(1), PerazimTheme.COLOR_STROKE);
            squares[i].setBackground(tile);
        }
    }

    /** Pause button for an active run. The shared logic lives in GameChrome. */
    private void pauseButton(Runnable resume) {
        chrome().pauseButton(resume);
    }

    /** Adapter that lets GameChrome draw on this dialog's page. */
    private GameChrome chrome() {
        return new GameChrome(new GameChrome.Host() {
            @Override public Activity activity() { return activity; }
            @Override public SharedPreferences scores() { return scores; }
            @Override public String scorePrefix() { return scorePrefix; }
            @Override public boolean activeOwner() { return GamesHubDialog.this.activeOwner(); }
            @Override public void screen(String title, String subtitle) { GamesHubDialog.this.screen(title, subtitle, false); }
            @Override public TextView text(String value, int size, boolean bold) { return GamesHubDialog.this.text(value, size, bold); }
            @Override public Button button(String label, boolean primary) { return GamesHubDialog.this.button(label, primary); }
            @Override public void click(View v) { feedback().click(v); }
            @Override public void newSeed() { seed = System.nanoTime(); }
            @Override public void hub() { GamesHubDialog.this.hub(); }
            @Override public void addRow(View row) { GamesHubDialog.this.page.addView(row, GamesHubDialog.this.wrapParams(12)); }
        });
    }

    // ---- Old or New?: sort each Bible book into its testament ----

    private void testamentSort() {
        renderTestamentSort(new TestamentSort(GameBanks.testamentEntries(activity, Levels.band(campaignLevel)), seed), null);
    }

    private void renderTestamentSort(TestamentSort game, String feedback) {
        screen("Old or New?", stage() + "\nPlace each book in its testament.", true);
        if (game.finished()) {
            finishScored("TESTAMENT_SORT", game.score(), game.size(), feedback);
            return;
        }
        TestamentSort.Book book = game.current();
        text("Book " + game.position() + " of " + game.size() + " · Score " + game.score(), 12, false);
        ui.progress(game.position(), game.size(), "Round progress");
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        addText(card, book.name, 20, true);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(12);
        page.addView(card, cardParams);
        if (feedback != null) text(feedback, 13, false);
        pauseButton(() -> renderTestamentSort(game, feedback));
        Button old = button("Old Testament", false);
        old.setTag("Old Testament");
        Button neu = button("New Testament", false);
        neu.setTag("New Testament");
        List<Button> tiles = Arrays.asList(old, neu);
        old.setOnClickListener(v -> pickTestament(game, book, TestamentSort.Testament.OLD, old, tiles));
        neu.setOnClickListener(v -> pickTestament(game, book, TestamentSort.Testament.NEW, neu, tiles));
        addHelpTip("Think of when the book takes place. The New Testament starts with the story of Jesus.");
    }

    /** One placement. The chosen testament shows its right or wrong state, then the next card follows after the pause. */
    private void pickTestament(TestamentSort game, TestamentSort.Book book, TestamentSort.Testament pick,
                               Button chosen, List<Button> tiles) {
        if (!activeOwner()) return;
        boolean right = game.place(pick);
        GameMissLog.answered(activity, "old_or_new", book.name, right);
        String line = answerLine(right, game);
        TestamentSort.Book placed = game.lastBook();
        if (game.finished()) saveScored("TESTAMENT_SORT", game.score(), game.size());
        answerCue(chosen, right);
        if (placed != null) {
            markAnswer(tiles, chosen, right, placed.testament == TestamentSort.Testament.OLD ? "Old Testament" : "New Testament");
        }
        pauseThen(() -> renderTestamentSort(game, line));
    }

    private String answerLine(boolean right, TestamentSort game) {
        TestamentSort.Book placed = game.lastBook();
        if (placed == null) return null;
        String home = placed.testament == TestamentSort.Testament.OLD ? "Old" : "New";
        return (right ? "Correct. " : "Not quite. " + placed.name + " belongs in the " + home + " Testament. ") + placed.fact;
    }

    // ---- Who Said It?: pick the speaker of a short KJV quotation ----

    private void whoSaidIt() {
        renderWhoSaidIt(new WhoSaidIt(GameBanks.quotes(activity, Levels.band(campaignLevel)), GameBanks.speakers(activity), seed), null);
    }

    private void renderWhoSaidIt(WhoSaidIt game, String feedback) {
        screen("Who Said It?", stage() + "\nChoose who spoke each quotation.", true);
        if (game.finished()) {
            finishScored("WHO_SAID_IT", game.score(), game.size(), feedback);
            return;
        }
        WhoSaidIt.Question question = game.current();
        text("Quotation " + game.position() + " of " + game.size() + " · Score " + game.score(), 12, false);
        ui.progress(game.position(), game.size(), "Round progress");
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        addText(card, "\u201C" + question.quote + "\u201D", 18, true);
        page.addView(card, wrapParams(12));
        if (feedback != null) text(feedback, 13, false);
        pauseButton(() -> renderWhoSaidIt(game, feedback));
        List<Button> tiles = new ArrayList<>();
        for (String choice : question.choices) {
            Button option = button(choice, false);
            option.setTag(choice);
            tiles.add(option);
            option.setOnClickListener(v -> {
                if (!activeOwner()) return;
                boolean right = game.answer(choice);
                GameMissLog.answered(activity, "who_said_it", question.quote, right);
                WhoSaidIt.Question answered = game.lastQuestion();
                String line = (right ? "Correct. " : "Not quite. It was " + answered.answer + ". ")
                        + answered.reference + ".";
                if (game.finished()) saveScored("WHO_SAID_IT", game.score(), game.size());
                answerCue(option, right);
                markAnswer(tiles, option, right, answered.answer);
                pauseThen(() -> renderWhoSaidIt(game, line));
            });
        }
        addHelpTip("Think about who is being spoken to and what is happening in the story.");
    }

    // ---- Fill the Gap: choose the missing word of a famous KJV verse ----

    private void fillTheGap() {
        renderFillTheGap(new FillTheGap(GameBanks.verses(activity, Levels.band(campaignLevel)), seed), null);
    }

    private void renderFillTheGap(FillTheGap game, String feedback) {
        screen("Fill the Gap", stage() + "\nChoose the missing word.", true);
        if (game.finished()) {
            finishScored("FILL_THE_GAP", game.score(), game.size(), feedback);
            return;
        }
        FillTheGap.Question question = game.current();
        text("Verse " + game.position() + " of " + game.size() + " · Score " + game.score(), 12, false);
        ui.progress(game.position(), game.size(), "Round progress");
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        addText(card, question.before + "_____" + question.after, 18, true);
        page.addView(card, wrapParams(12));
        if (feedback != null) text(feedback, 13, false);
        pauseButton(() -> renderFillTheGap(game, feedback));
        List<Button> tiles = new ArrayList<>();
        for (String choice : question.choices) {
            Button option = button(choice, false);
            option.setTag(choice);
            tiles.add(option);
            option.setOnClickListener(v -> {
                if (!activeOwner()) return;
                boolean right = game.answer(choice);
                GameMissLog.answered(activity, "fill_the_gap", question.before + "_____" + question.after, right);
                FillTheGap.Question answered = game.lastQuestion();
                String line = (right ? "Correct. " : "Not quite. The word was " + answered.answer + ". ")
                        + answered.reference + ".";
                if (game.finished()) saveScored("FILL_THE_GAP", game.score(), game.size());
                answerCue(option, right);
                markAnswer(tiles, option, right, answered.answer);
                pauseThen(() -> renderFillTheGap(game, line));
            });
        }
        addHelpTip("Try reading the verse with each choice. Listen for the one you remember.");
    }

    private LinearLayout.LayoutParams wrapParams(int bottomDp) { return ui.wrapParams(bottomDp); }

    // ---- Ladder of Faith ----

    /** Maps game events onto the app-wide FeedbackManager, so the user's sound, haptics and celebration switches apply. */
    private void announce(List<LadderOfFaith.Event> events) {
        FeedbackManager feedback = FeedbackManager.get(activity);
        for (LadderOfFaith.Event event : events) {
            switch (event) {
                case MILESTONE:
                    feedback.celebrateIn(getWindow());
                    break;
                case LIFELINE_USED:
                    if (scroll != null) feedback.click(scroll);
                    break;
                default:
                    break;
            }
        }
    }

    private void startLadder() {
        lastMissedCitation = null;
        org.perazimchurch.app.domain.games.GameSettings settings =
                org.perazimchurch.app.data.local.preference.GameSettingsStore.load(activity);
        ladder = new LadderOfFaith(seed,
                org.perazimchurch.app.data.local.preference.QuestionHistoryStore.load(
                        activity, org.perazimchurch.app.data.local.preference.QuestionHistoryStore.LADDER),
                settings.unseenPercent, settings.missedPercent,
                Math.max(0, 8 - campaignLevel), Math.min(7, 15 - campaignLevel));
        // A run lost earlier on this level resumes from its last checkpoint rung (5, 10 or 15), not from the start.
        ladder.resumeFrom(scores.getInt(ladderRestRungKey(), 0), scores.getInt(ladderRestScoreKey(), 0));
        showMap();
    }

    /** Scores key for the checkpoint rung a lost ladder run returns to on this level. 0 means start from rung 1. */
    private String ladderRestRungKey() { return scorePrefix + "LADDER_REST_RUNG_" + campaignLevel; }

    /** Scores key for the correct answers banked up to that checkpoint on this level. */
    private String ladderRestScoreKey() { return scorePrefix + "LADDER_REST_SCORE_" + campaignLevel; }

    private void showMap() {
        if (!activeOwner()) return;
        boolean done = ladder.finished();
        screen("Ladder of Faith", stage() + " · " + (done ? "Run complete · Score " + ladder.score()
                : "Rung " + ladder.position() + " of " + LadderOfFaith.RUNGS + " · " + tierName(ladder.currentTier())), true);
        livesRow();
        LadderMapView map = new LadderMapView(activity);
        int best = scores.getInt(scorePrefix + Mode.LADDER.name(), 0);
        map.setProgress(done ? ladder.score() : ladder.position(), best, done);
        map.setOnClimb(this::ladderQuestion);
        page.addView(map, new LinearLayout.LayoutParams(-1, -2));
        if (done) {
            button("See results", true).setOnClickListener(v -> ladderFinished());
        } else {
            button("Climb rung " + ladder.position(), true).setOnClickListener(v -> ladderQuestion());
            int rung = ladder.position();
            scroll.post(() -> scroll.scrollTo(0, Math.max(0, (int) (map.getTop() + map.nodeY(rung)) - scroll.getHeight() / 2)));
        }
    }

    private void livesRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setContentDescription(ladder.lives() + " lives left");
        for (int i = 0; i < LadderOfFaith.LIVES; i++) {
            ImageView heart = icon(org.perazimchurch.app.R.drawable.ic_game_heart, 28);
            heart.setAlpha(i < ladder.lives() ? 1f : 0.25f);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(28), dp(28));
            params.rightMargin = dp(4);
            row.addView(heart, params);
        }
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.bottomMargin = dp(10);
        page.addView(row, rowParams);
    }

    private void ladderQuestion() {
        if (!activeOwner()) return;
        if (ladder.finished()) { ladderFinished(); return; }
        Card card = ladder.current();
        screen("Ladder of Faith", stage() + "\nRung " + ladder.position() + " of " + LadderOfFaith.RUNGS + " · " + tierName(ladder.currentTier()) + " · Score " + ladder.score() + " · Lives " + ladder.lives(), true);
        livesRow();
        ui.progress(ladder.position(), LadderOfFaith.RUNGS, "Current rung");
        questionCard("Rung " + ladder.position(), card.prompt);
        if (ladder.peeked()) text("Verse Peek: " + card.reference, 16, true);
        Button hint = button("Show a hint", false);
        TextView hintText = text("", 16, false);
        hintText.setVisibility(View.GONE);
        hint.setOnClickListener(v -> { hintText.setText(helpNote(card.hint)); hintText.setVisibility(View.VISIBLE); hint.setEnabled(false); });

        LinearLayout lifelines = new LinearLayout(activity);
        lifelines.setOrientation(LinearLayout.HORIZONTAL);
        page.addView(lifelines, new LinearLayout.LayoutParams(-1, -2));
        Button fifty = new Button(activity);
        styleButton(fifty, "50/50", false);
        lifelineIcon(fifty, org.perazimchurch.app.R.drawable.ic_game_fifty);
        fifty.setEnabled(ladder.fiftyAvailable());
        fifty.setOnClickListener(v -> {
            if (!activeOwner() || !ladder.useFiftyFifty()) return;
            speak(GameAudio.Reaction.HELP);
            announce(ladder.drainEvents());
            ladderQuestion();
        });
        Button peek = new Button(activity);
        styleButton(peek, "Verse Peek", false);
        lifelineIcon(peek, org.perazimchurch.app.R.drawable.ic_game_eye);
        peek.setEnabled(ladder.peekAvailable());
        peek.setOnClickListener(v -> {
            if (!activeOwner() || !ladder.usePeek()) return;
            speak(GameAudio.Reaction.HELP);
            announce(ladder.drainEvents());
            ladderQuestion();
        });
        Button pass = new Button(activity);
        styleButton(pass, "Pass", false);
        lifelineIcon(pass, org.perazimchurch.app.R.drawable.ic_game_skip);
        pass.setEnabled(ladder.passAvailable());
        pass.setOnClickListener(v -> {
            if (!activeOwner() || !ladder.usePass()) return;
            if (!ladder.finished()) speak(GameAudio.Reaction.HELP);
            announce(ladder.drainEvents());
            ladderQuestion();
        });
        for (Button b : new Button[] { fifty, peek, pass }) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
            params.setMargins(dp(2), dp(3), dp(2), dp(3));
            lifelines.addView(b, params);
        }
        gap(8);

        List<String> hidden = ladder.hiddenOptions();
        List<String> options = new ArrayList<>(card.options);
        Collections.shuffle(options, new java.util.Random(seed + ladder.position()));
        List<Button> tiles = new ArrayList<>();
        for (String option : options) {
            if (hidden.contains(option)) continue;
            Button tile = button(option, false);
            tile.setTag(option);
            tiles.add(tile);
            tile.setOnClickListener(v -> ladderAnswer(option, tile, tiles));
        }
    }

    private void lifelineIcon(Button button, int drawable) {
        android.graphics.drawable.Drawable d = androidx.core.content.ContextCompat.getDrawable(activity, drawable);
        if (d == null) return;
        d.setBounds(0, 0, dp(30), dp(30));
        button.setCompoundDrawables(null, d, null, null);
        button.setCompoundDrawablePadding(dp(2));
        if (!button.isEnabled()) button.setAlpha(0.45f);
    }

    private static String tierName(int tier) {
        return tier == 1 ? "Easy" : tier == 2 ? "Medium" : "Hard";
    }

    /** Downloads the game settings in the background. Failures keep the cached or default values. */
    private void refreshGameSettings() {
        org.perazimchurch.app.data.remote.GamesLeaderboardRemoteSource.settings(activity,
                new org.perazimchurch.app.data.remote.GamesLeaderboardRemoteSource.Callback() {
                    @Override public void onSuccess(@NonNull JSONObject json) {
                        org.perazimchurch.app.data.local.preference.GameSettingsStore.save(activity,
                                json.optInt("dailyStarCap", -1), json.optInt("unseenPercent", -1), json.optInt("missedPercent", -1));
                    }
                    @Override public void onError(int statusCode, @NonNull String message) { /* keep cached values */ }
                });
    }

    /** Opens the Bible reader at the verse the member last missed in a lost Ladder run. */
    private void practiseLastMiss() {
        org.perazimchurch.app.domain.games.BookReference.Target target =
                org.perazimchurch.app.domain.games.BookReference.parse(lastMissedCitation);
        if (target == null) return;
        org.perazimchurch.app.presentation.ui.BibleReaderDialog reader = new org.perazimchurch.app.presentation.ui.BibleReaderDialog(activity);
        reader.setTargetPassage(target.bookId, target.chapter);
        reader.show();
    }

    private String lastMissedCitation;

    /**
     * One rung answer. The tile shows its right or wrong state at once, and the explanation follows after the
     * answer pause. The question history, the star and the last-run save all happen on the answer itself.
     */
    private void ladderAnswer(String value, Button chosen, List<Button> tiles) {
        if (!activeOwner() || ladder.answered()) return;
        hideKeyboard();
        Card card = ladder.current();
        boolean right = ladder.answer(value);
        answerCue(chosen, right);
        org.perazimchurch.app.data.local.preference.QuestionHistoryStore.record(
                activity, org.perazimchurch.app.data.local.preference.QuestionHistoryStore.LADDER, card.prompt, right);
        if (right) addStar(); else lastMissedCitation = card.reference;
        List<LadderOfFaith.Event> events = ladder.drainEvents();
        announce(events);
        boolean milestone = ladder.milestone();
        String headline = ladder.correct()
                ? (milestone ? "Milestone reached!" : "Well done!")
                : "Let's learn this one";
        String subline = "Score " + ladder.score() + " · Lives " + ladder.lives();
        boolean last = ladder.finished();
        if (last) saveLadder();
        markAnswer(tiles, chosen, right, card.answer);
        pauseThen(() -> {
            screen(headline, subline, true);
            text(card.answer, 24, true);
            text(card.reference, 17, false);
            text(card.explanation, 18, false);
            button(last ? "See results" : "Next rung", true).setOnClickListener(v -> {
                if (last) { showMap(); return; }
                if (ladder.next()) { if (milestone) showMap(); else ladderQuestion(); }
            });
            if (!last) button("View ladder map", false).setOnClickListener(v -> { if (ladder.next()) showMap(); });
        });
    }

    private int ladderStars() {
        return roundStars(ladder.score(), LadderOfFaith.RUNGS);
    }

    private void saveLadder() {
        if (resultSaved || !activeOwner()) return;
        String key = scorePrefix + Mode.LADDER.name();
        int best = Math.max(scores.getInt(key, 0), ladder.score());
        scores.edit().putInt(key, best).apply();
        // A lost run keeps its checkpoint for the next climb. Reaching the top starts the next climb from rung 1.
        boolean keep = !ladder.reachedTop() && ladder.restRung() > 0;
        scores.edit().putInt(ladderRestRungKey(), keep ? ladder.restRung() : 0)
                .putInt(ladderRestScoreKey(), keep ? ladder.restScore() : 0).apply();
        saveResult(ladderStars(), ladder.reachedTop(), ladder.score() + " / 20 correct");
    }

    private void ladderFinished() {
        if (!activeOwner()) return;
        saveLadder();
        String retry = !ladder.reachedTop() && ladder.restRung() > 0
                ? "Your next climb starts from rung " + ladder.restRung() + "."
                : "Reach rung 20 to open the next climb.";
        showResult(ladderStars(), ladder.reachedTop(), ladder.score() + " / 20 correct", retry);
        if (!ladder.reachedTop() && lastMissedCitation != null
                && org.perazimchurch.app.domain.games.BookReference.parse(lastMissedCitation) != null) {
            button("Practise " + lastMissedCitation, false).setOnClickListener(v -> practiseLastMiss());
        }
    }

    private String modeTitle() {
        return mode == Mode.QUIZ ? "Bible Quiz" : mode == Mode.WHO_AM_I ? "Who am I?" : "Verse Builder";
    }

    private void question() {
        if (!activeOwner()) return;
        if (round.finished()) { finishRound(); return; }
        Card card = round.current();
        screen(modeTitle(), stage() + "\nQuestion " + round.position() + " of " + round.size() + " · Score " + round.score(), true);
        ui.progress(round.position(), round.size(), "Question progress");
        if (mode == Mode.QUIZ) quizArt();
        questionCard(mode == Mode.VERSE_ORDER ? card.reference : modeTitle(), card.prompt);
        Button hint = button("Show a hint", false);
        if (mode == Mode.WHO_AM_I && band(campaignLevel) == 2) hint.setVisibility(View.GONE);
        if (quizAnswered) hint.setVisibility(View.GONE);
        TextView hintText = text("", 16, false);
        hintText.setVisibility(View.GONE);
        hint.setOnClickListener(v -> { String tip = card.hint;
            if (tip.isEmpty() && mode == Mode.VERSE_ORDER) tip = "Start with “" + card.words().get(0) + "”.";
            if (tip.isEmpty()) tip = "Read each option before you choose.";
            hintText.setText(helpNote(tip));
            hintText.setVisibility(View.VISIBLE);
            hint.setEnabled(false); });
        gap(12);

        List<Button> tiles = new ArrayList<>();
        if (mode == Mode.QUIZ) {
            List<String> options = new ArrayList<>(card.options);
            Collections.shuffle(options, new java.util.Random(seed + round.position()));
            LinearLayout row = null;
            for (int i = 0; i < options.size(); i++) {
                String option = options.get(i);
                if (i % 2 == 0) {
                    row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    page.addView(row, wrapParams(0));
                }
                Button tile = new Button(activity);
                styleButton(tile, option, false);
                tile.setTag(option);
                tile.setCompoundDrawablePadding(dp(8));
                tile.setCompoundDrawablesRelativeWithIntrinsicBounds(new LetterBadge(String.valueOf((char) ('A' + i)),
                        PerazimTheme.isLight() ? Color.parseColor("#EFE3F3") : Color.parseColor("#4A3554"),
                        PerazimTheme.COLOR_TEXT_PRIMARY, dp(22)), null, null, null);
                tiles.add(tile);
                tile.setOnClickListener(v -> submit(option, tile, tiles));
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1f);
                cell.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(tile, cell);
            }
            if (quizAnswered) markQuizAnswer(tiles);
        } else if (mode == Mode.WHO_AM_I) {
            EditText answer = new EditText(activity);
            answer.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);
            answer.setHintTextColor(PerazimTheme.COLOR_TEXT_SECONDARY);
            answer.setHint("Character's name");
            answer.setTextSize(19);
            answer.setSingleLine(true);
            answer.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            answer.setBackground(shape(PerazimTheme.COLOR_SURFACE_2));
            answer.setPadding(dp(14), dp(14), dp(14), dp(14));
            page.addView(answer, new LinearLayout.LayoutParams(-1, -2));
            button("Check answer", true).setOnClickListener(v -> {
                if (answer.getText().toString().trim().isEmpty()) { answer.setError("Enter a name first"); return; }
                submit(answer.getText().toString(), answer, tiles);
            });
        } else {
            puzzle = new VersePuzzle(card, seed + round.position());
            LinearLayout puzzleArea = new LinearLayout(activity);
            puzzleArea.setOrientation(LinearLayout.VERTICAL);
            page.addView(puzzleArea, new LinearLayout.LayoutParams(-1, -2));
            renderPuzzle(puzzleArea);
        }
        if (mode == Mode.QUIZ && quizAnswered) quizFeedback(card);
        else quietButton("Reveal answer").setOnClickListener(v -> submit("", null, tiles));
    }

    private void renderPuzzle(LinearLayout area) {
        area.removeAllViews();
        TextView sentence = addText(area, puzzle.sentence().isEmpty() ? "Your verse will appear here…" : puzzle.sentence(), 22, true);
        sentence.setPadding(dp(12), dp(12), dp(12), dp(12));
        sentence.setBackground(shape(PerazimTheme.COLOR_SURFACE));
        addText(area, "Tap each word in order. Every tile is used once.", 15, false);
        // Rows adapt to font scaling; at most two word tiles compete for width.
        LinearLayout row = null;
        int count = 0;
        for (int id : puzzle.tiles()) {
            if (count++ % 2 == 0) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                area.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            Button tile = new Button(activity);
            styleButton(tile, puzzle.word(id), false);
            tile.setEnabled(!puzzle.selected(id));
            tile.setAlpha(puzzle.selected(id) ? 0.4f : 1f);
            tile.setContentDescription(puzzle.word(id) + ", word tile " + (id + 1));
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(0, -2, 1f);
            tileParams.setMargins(dp(2), dp(3), dp(2), dp(3));
            row.addView(tile, tileParams);
            tile.setOnClickListener(v -> { if (puzzle.choose(id)) renderPuzzle(area); });
        }
        Button undo = new Button(activity);
        styleButton(undo, "Undo last word", false);
        area.addView(undo, new LinearLayout.LayoutParams(-1, -2));
        undo.setOnClickListener(v -> { puzzle.undo(); renderPuzzle(area); });
        Button clear = new Button(activity);
        styleButton(clear, "Start verse again", false);
        area.addView(clear, new LinearLayout.LayoutParams(-1, -2));
        clear.setOnClickListener(v -> { puzzle.clear(); renderPuzzle(area); });
        Button check = new Button(activity);
        styleButton(check, "Check verse", true);
        check.setEnabled(puzzle.complete());
        area.addView(check, new LinearLayout.LayoutParams(-1, -2));
        check.setOnClickListener(v -> submit(puzzle.sentence(), check, new ArrayList<>()));
    }

    /** Catalog id for the legacy round in progress, used when recording each answer. */
    private String legacyGameId() {
        if (mode == Mode.WHO_AM_I) return "who_am_i";
        if (mode == Mode.VERSE_ORDER) return "verse_builder";
        return "bible_quiz";
    }

    /**
     * One answer in a Bible Quiz, Who Am I? or Verse Builder round. The tile, box or check button shows its right or
     * wrong state at once, and the explanation follows after the answer pause. The last-answer save and the star
     * happen on the answer itself. {@code source} is what was used (null for a reveal); {@code tiles} are the options.
     */
    private void submit(String value, View source, List<Button> tiles) {
        if (!activeOwner() || round.answered()) return;
        hideKeyboard();
        Card card = round.current();
        boolean correct = round.answer(value);
        if (value.isEmpty()) speak(GameAudio.Reaction.HELP);
        else answerCue(source, correct);
        if (round.position() == round.size()) {
            int stars = roundStars(round.score(), round.size());
            String key = scorePrefix + mode.name();
            scores.edit().putInt(key, Math.max(scores.getInt(key, 0), round.score())).apply();
            saveResult(stars, stars >= 2, round.score() + " / " + round.size() + " correct");
        }
        GameMissLog.answered(activity, legacyGameId(), card.prompt, correct);
        if (correct) addStar();
        if (mode == Mode.QUIZ) {
            quizAnswered = true;
            quizChosen = value.isEmpty() ? null : value;
            question();
            return;
        }
        markAnswer(tiles, source, correct, card.answer);
        Runnable explain = () -> {
            screen(correct ? "Well done!" : "Let's learn this one", "Score " + round.score() + " · Question " + round.position() + " of " + round.size(), true);
            text(card.answer, 24, true);
            text(card.reference, 17, false);
            text(card.explanation, 18, false);
            button(round.position() == round.size() ? "See results" : "Next question", true).setOnClickListener(v -> {
                if (round.next()) question();
            });
        };
        if (source != null || !tiles.isEmpty()) pauseThen(explain);
        else explain.run();
    }

    /** Bible Quiz: marks the tiles after an answer. A reveal has no chosen tile. */
    private void markQuizAnswer(List<Button> tiles) {
        View chosen = null;
        for (Button tile : tiles) if (String.valueOf(tile.getTag()).equals(quizChosen)) chosen = tile;
        markAnswer(tiles, chosen, round.correct(), round.current().answer);
    }

    /**
     * Bible Quiz: the feedback sits under the answers as a card, so the question stays on screen until Next. A badge
     * shows right (purple) or wrong (orange), then the title, the answer and reference, the explanation, and the
     * next step.
     */
    private void quizFeedback(Card card) {
        boolean right = round.correct();
        boolean light = PerazimTheme.isLight();
        int accent = right ? PerazimTheme.COLOR_SUCCESS : PerazimTheme.COLOR_ORANGE_BRAND;
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable fill = shape(right
                ? (light ? Color.parseColor("#F5ECF7") : Color.argb(66, 138, 43, 163))
                : (light ? Color.parseColor("#FFF1E5") : Color.argb(51, 225, 125, 47)));
        fill.setStroke(dp(2), accent);
        panel.setBackground(fill);
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, -2);
        panelParams.topMargin = dp(12);
        page.addView(panel, panelParams);

        LinearLayout head = new LinearLayout(activity);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = new TextView(activity);
        badge.setText(right ? "✓" : "✗");
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(18);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setTextColor(Color.WHITE);
        GradientDrawable dot = shape(accent);
        dot.setCornerRadius(dp(20));
        badge.setBackground(dot);
        head.addView(badge, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(12), 0, 0, 0);
        TextView title = addText(copy, right ? "Well done!" : "Let's learn this one", 17, true);
        title.setTextColor(right
                ? (light ? Color.parseColor("#681A7D") : Color.parseColor("#E2C4F5"))
                : (light ? Color.parseColor("#8A4A12") : Color.parseColor("#F8C894")));
        addText(copy, card.answer + " · " + card.reference, 15, true);
        head.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        panel.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView explanation = addText(panel, card.explanation, 14, false);
        explanation.setPadding(0, dp(10), 0, dp(12));
        boolean last = round.position() == round.size();
        ui.button(panel, last ? "See results" : "Next question", true).setOnClickListener(v -> {
            if (!activeOwner()) return;
            quizAnswered = false;
            quizChosen = null;
            if (round.next()) question();
        });
    }

    /** Bible Quiz: a small rounded art tile above the question card. Padded so the star sits inside the clip. */
    private void quizArt() {
        ImageView art = new ImageView(activity);
        art.setImageResource(org.perazimchurch.app.R.drawable.game_art_quiz);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setPadding(dp(6), dp(6), dp(6), dp(6));
        art.setBackground(shape(PerazimTheme.COLOR_SURFACE_2_SOLID));
        art.setClipToOutline(true);
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(56), dp(56));
        params.bottomMargin = dp(10);
        page.addView(art, params);
    }

    /** Bible Quiz answer badge: a filled circle with the option letter, drawn as the tile's start icon. */
    private static final class LetterBadge extends Drawable {
        private final String letter;
        private final int fill;
        private final int ink;
        private final int size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        LetterBadge(String letter, int fill, int ink, int size) {
            this.letter = letter;
            this.fill = fill;
            this.ink = ink;
            this.size = size;
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            canvas.drawCircle(cx, cy, Math.min(bounds.width(), bounds.height()) / 2f, paint);
            paint.setColor(ink);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(Math.min(bounds.width(), bounds.height()) * 0.56f);
            Paint.FontMetrics metrics = paint.getFontMetrics();
            canvas.drawText(letter, cx, cy - (metrics.ascent + metrics.descent) / 2f, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
    }

    /** After a result: the owner's page of levels, with cleared levels ticked and the next level marked. */
    private LinearLayout levelStrip(String id, int level, int count) {
        String stored = scorePrefix + id;
        int unlocked = GameResults.unlockedLevel(scores, stored);
        int first = ((level - 1) / 8) * 8 + 1;
        int last = Math.min(count, first + 7);
        int cleared = GameResults.clearedCount(scores, stored, count, false);
        LinearLayout strip = new LinearLayout(activity);
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable fill = shape(PerazimTheme.COLOR_SURFACE_SOLID);
        fill.setCornerRadius(dp(16));
        fill.setStroke(dp(1), PerazimTheme.isLight() ? Color.parseColor("#E7D5EC") : Color.parseColor("#4A3554"));
        strip.setBackground(fill);
        addText(strip, "Levels " + first + " to " + last + " · " + cleared + " of " + count + " cleared", 12, true);
        LinearLayout row = null;
        for (int n = first; n <= last; n++) {
            if ((n - first) % 4 == 0) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
                rowParams.topMargin = dp(8);
                strip.addView(row, rowParams);
            }
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(38), 1f);
            cell.setMargins(dp(3), 0, dp(3), 0);
            row.addView(levelNode(n, GameResults.isCleared(scores, stored, n), n == level,
                    n == level + 1 && n <= unlocked, n > unlocked), cell);
        }
        return strip;
    }

    private TextView levelNode(int n, boolean cleared, boolean now, boolean next, boolean locked) {
        boolean light = PerazimTheme.isLight();
        int fillColor;
        int strokeColor;
        int textColor;
        if (now) {
            fillColor = PerazimTheme.COLOR_SUCCESS; strokeColor = PerazimTheme.COLOR_SUCCESS; textColor = Color.WHITE;
        } else if (cleared) {
            fillColor = light ? Color.parseColor("#F5ECF7") : Color.argb(66, 138, 43, 163);
            strokeColor = PerazimTheme.COLOR_SUCCESS;
            textColor = light ? Color.parseColor("#681A7D") : Color.parseColor("#E2C4F5");
        } else if (next) {
            fillColor = light ? Color.parseColor("#FFF1E5") : Color.argb(51, 225, 125, 47);
            strokeColor = PerazimTheme.COLOR_ORANGE_BRAND;
            textColor = light ? Color.parseColor("#8A4A12") : Color.parseColor("#F8C894");
        } else {
            fillColor = PerazimTheme.COLOR_SURFACE_2_SOLID;
            strokeColor = light ? Color.parseColor("#E7D5EC") : Color.parseColor("#4A3554");
            textColor = PerazimTheme.COLOR_TEXT_SECONDARY;
        }
        TextView node = new TextView(activity);
        node.setText(cleared ? "✓" : String.valueOf(n));
        node.setGravity(Gravity.CENTER);
        node.setTextSize(13);
        node.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        node.setTextColor(textColor);
        GradientDrawable fill = shape(fillColor);
        fill.setStroke(dp(1), strokeColor);
        node.setBackground(fill);
        node.setAlpha(locked ? 0.55f : 1f);
        node.setContentDescription("Level " + n + (cleared ? ", cleared" : locked ? ", locked" : ""));
        return node;
    }

    private void finishRound() {
        finishScored(mode.name(), round.score(), round.size(), null);
    }

    private void questionCard(String label, String prompt) {
        LinearLayout panel = ui.panel();
        addText(panel, label, 12, true);
        TextView title = addText(panel, prompt, 23, true);
        title.setTypeface(Typeface.create("serif", Typeface.BOLD));
    }

    private TextView text(String value, int size, boolean bold) { return ui.text(value, size, bold); }
    private TextView addText(LinearLayout parent, String value, int size, boolean bold) { return ui.addText(parent, value, size, bold); }
    private Button button(String label, boolean primary) { return ui.button(label, primary); }
    private void styleButton(Button button, String label, boolean primary) { ui.styleButton(button, label, primary); }
    private GradientDrawable shape(int color) { return ui.shape(color); }
    private void gap(int height) { ui.gap(height); }
    private int dp(int value) { return ui.dp(value); }
    private void hideKeyboard() {
        InputMethodManager input = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        Window window = getWindow();
        if (input != null && window != null) input.hideSoftInputFromWindow(window.getDecorView().getWindowToken(), 0);
    }
    public static String ownerKey(String owner) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(owner.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte value : bytes) key.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return key + ".";
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
