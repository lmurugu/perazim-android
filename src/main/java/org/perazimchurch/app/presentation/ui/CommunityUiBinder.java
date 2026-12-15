package org.perazimchurch.app.presentation.ui;

import org.perazimchurch.app.ui.theme.AppDialogs;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import org.perazimchurch.app.community.CommunityLocalStore;
import org.perazimchurch.app.community.spaces.CommunitySpaceLabels;
import org.perazimchurch.app.data.local.session.SessionManager;
import org.perazimchurch.app.data.remote.ApiClient;
import org.perazimchurch.app.ui.theme.CommunityPalette;
import org.perazimchurch.app.ui.theme.GlassKit;
import org.perazimchurch.app.ui.theme.PerazimTheme;
import java.text.DateFormat;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Calendar;
import java.util.UUID;

/** Reachable community flows backed by the PC API; cache and drafts never imply delivery. */
public final class CommunityUiBinder {
    private final Activity activity;
    private final Runnable openPrayer;
    private final LinearLayout content;
    private final LinearLayout feed;
    private final TextView status;
    // Spaces (church broadcast, councils, departments). Permissions come from the server only.
    private final LinearLayout pinnedHolder, circlesHolder;
    private LinearLayout spacesSection;
    private String churchRole = "member";
    private LinearLayout myGroups;
    private LinearLayout featuredEvent;
    private JSONObject activeGroup;
    private boolean churchAdmin;
    private String owner;
    private String server;
    private CommunityLocalStore store;
    private String filter = "ALL";
    private static final int PICK_PHOTO = 6701;
    private interface PhotoChoice { void selected(String url); }
    private PhotoChoice pendingPhoto;
    private final java.util.concurrent.ExecutorService images = java.util.concurrent.Executors.newSingleThreadExecutor();

    private interface Result { void success(JSONObject result); }
    private interface Failure { void failure(int code, String message); }

    public CommunityUiBinder(Activity activity, Runnable openPrayer) {
        this.activity = activity; this.openPrayer = openPrayer;
        content = column(); feed = column(); status = text("", 13);
        pinnedHolder = column(); pinnedHolder.setBackground(null);
        circlesHolder = new LinearLayout(activity); circlesHolder.setOrientation(LinearLayout.HORIZONTAL);
        resetScope();
    }
    private void resetScope() {
        owner = session().getActiveUserId(); server = ApiClient.getBaseUrl(activity);
        store = new CommunityLocalStore(activity, server, owner);
    }
    private SessionManager session() { return SessionManager.getInstance(activity); }
    private boolean sameScope() {
        return owner.equals(session().getActiveUserId()) && server.equals(ApiClient.getBaseUrl(activity));
    }
    private boolean signedIn() {
        if (session().isGuest()) {
            alert("Sign in to participate", "You can read public discussions and play games offline. Sign in from Profile to post, use private groups, or message members.");
            return false;
        }
        return true;
    }
    public ScrollView bind() {
        content.setBackground(null);
        content.setPadding(dp(16), dp(8), dp(16), dp(16));
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = GlassKit.text(activity, "Community", 28, true, GlassKit.text());
        title.setTypeface(Typeface.create("serif", Typeface.BOLD));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView inbox = GlassKit.text(activity, "Inbox", 13, true, GlassKit.accent());
        inbox.setGravity(Gravity.CENTER);
        inbox.setPadding(dp(10), 0, dp(10), 0);
        inbox.setBackground(GlassKit.glassControl(activity, 14));
        inbox.setContentDescription("Open Inbox");
        inbox.setOnClickListener(v -> showInbox());
        header.addView(inbox, new LinearLayout.LayoutParams(dp(64), dp(48)));
        Button compose = button("+", this::showComposeChooser);
        compose.setMinWidth(0);
        compose.setMinimumWidth(0);
        compose.setPadding(0, 0, 0, 0);
        compose.setContentDescription("Create a community post");
        LinearLayout.LayoutParams composeSize = new LinearLayout.LayoutParams(dp(48), dp(48));
        composeSize.leftMargin = dp(8);
        header.addView(compose, composeSize);
        content.addView(GlassKit.keep(header));
        featuredEvent = column();
        content.addView(featuredEvent, GlassKit.matchWrap(activity, 12));
        content.addView(pinnedHolder, GlassKit.matchWrap(activity, 4));

        LinearLayout spacesHeader = new LinearLayout(activity);
        spacesHeader.setGravity(Gravity.CENTER_VERTICAL);
        spacesHeader.addView(GlassKit.text(activity, "Spaces", 17, true, GlassKit.text()),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView viewSpaces = GlassKit.text(activity, "View spaces ›", 13, true, GlassKit.accent());
        viewSpaces.setPadding(dp(12), dp(12), 0, dp(12));
        viewSpaces.setContentDescription("Open church announcements, councils and departments");
        viewSpaces.setOnClickListener(v -> showSpaces());
        spacesHeader.addView(viewSpaces);
        content.addView(GlassKit.keep(spacesHeader), GlassKit.matchWrap(activity, 10));
        HorizontalScrollView circlesScroll = new HorizontalScrollView(activity);
        circlesScroll.setHorizontalScrollBarEnabled(false);
        circlesScroll.addView(circlesHolder);
        content.addView(GlassKit.keep(circlesScroll), GlassKit.matchWrap(activity, 4));

        LinearLayout groupsHeader = new LinearLayout(activity);
        groupsHeader.setGravity(Gravity.CENTER_VERTICAL);
        groupsHeader.addView(GlassKit.text(activity, "My groups", 17, true, GlassKit.text()),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView viewGroups = GlassKit.text(activity, "View groups ›", 13, true, GlassKit.accent());
        viewGroups.setPadding(dp(12), dp(12), 0, dp(12));
        viewGroups.setOnClickListener(v -> showGroups());
        groupsHeader.addView(viewGroups);
        content.addView(groupsHeader, GlassKit.matchWrap(activity, 14));
        myGroups = column();
        content.addView(myGroups, GlassKit.matchWrap(activity, 4));

        content.addView(chipRow(new String[]{"Prayer wall", "Classes", "Bible games", "Daily challenge",
                        "Saved drafts", "My profile", "PC connection", "Refresh"},
                new Runnable[]{openPrayer, this::showClasses,
                        () -> org.perazimchurch.app.presentation.ui.games.GamesHubDialog.show(activity),
                        this::showChallenge, this::showDrafts, this::editProfile, this::showConnection, this::refresh}),
                GlassKit.matchWrap(activity, 10));

        LinearLayout postsHeader = new LinearLayout(activity);
        postsHeader.setGravity(Gravity.CENTER_VERTICAL);
        postsHeader.addView(GlassKit.text(activity, "Latest posts", 17, true, GlassKit.text()),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView prayerLink = GlassKit.text(activity, "Prayer wall ›", 13, true, GlassKit.accent());
        prayerLink.setPadding(dp(12), dp(12), 0, dp(12));
        prayerLink.setOnClickListener(v -> openPrayer.run());
        postsHeader.addView(prayerLink);
        content.addView(postsHeader, GlassKit.matchWrap(activity, 8));

        // Discussion filters as chips (was a drop-down)
        final String[] filterLabels = {"All", "Prayer", "Praise", "Discussion", "Events"};
        final String[] filterKeys = {"ALL", "PRAYER", "PRAISE", "GENERAL", "EVENT"};
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout filters = new LinearLayout(activity);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] filterChips = new TextView[filterLabels.length];
        for (int i = 0; i < filterLabels.length; i++) {
            final int index = i;
            TextView chip = GlassKit.chip(activity, filterLabels[i], filterKeys[i].equals(filter));
            chip.setOnClickListener(v -> {
                filter = filterKeys[index];
                for (int k = 0; k < filterChips.length; k++) {
                    boolean on = k == index;
                    filterChips[k].setBackground(on ? GlassKit.purple(activity, 999) : GlassKit.glass(activity, 999));
                    filterChips[k].setTextColor(on ? Color.WHITE : GlassKit.text());
                    filterChips[k].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                }
                refresh();
            });
            filterChips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(8);
            filters.addView(chip, lp);
        }
        hsv.addView(filters);
        content.addView(GlassKit.keep(hsv), GlassKit.matchWrap(activity, 10));

        status.setTextColor(GlassKit.muted());
        status.setTextSize(12);
        status.setPadding(dp(4), dp(10), dp(4), dp(2));
        GlassKit.keep(status);
        content.addView(status);
        content.addView(feed);
        refresh();
        ScrollView sv = scroll(content);
        sv.setBackground(null);
        return sv;
    }

    private void refreshFeaturedEvent() {
        featuredEvent.removeAllViews();
        get("api/community/posts?limit=50&type=EVENT", response -> {
            featuredEvent.removeAllViews();
            JSONArray posts = response.optJSONArray("posts");
            JSONObject selected = null;
            if (posts != null) {
                for (int i = 0; i < posts.length(); i++) {
                    JSONObject candidate = posts.optJSONObject(i);
                    if (candidate != null && candidate.optBoolean("is_pinned")
                            && candidate.optLong("event_date") >= System.currentTimeMillis()) {
                        selected = candidate;
                        break;
                    }
                }
            }
            LinearLayout hero = new LinearLayout(activity);
            hero.setOrientation(LinearLayout.VERTICAL);
            hero.setPadding(dp(18), dp(18), dp(18), dp(18));
            android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    new int[]{0xff1c1021, 0xff4b2453});
            fill.setCornerRadius(dp(20));
            hero.setBackground(fill);
            if (selected == null) {
                hero.addView(GlassKit.text(activity, "CHURCH EVENTS", 11, true, 0xffffd4a6));
                hero.addView(GlassKit.text(activity, "No pinned events yet", 20, true, Color.WHITE),
                        GlassKit.matchWrap(activity, 8));
            } else {
                JSONObject event = selected;
                hero.addView(GlassKit.text(activity, "PINNED · CHURCH EVENT", 11, true, 0xffffd4a6));
                TextView heading = GlassKit.text(activity, event.optString("title"), 24, true, Color.WHITE);
                heading.setTypeface(Typeface.create("serif", Typeface.NORMAL));
                hero.addView(heading, GlassKit.matchWrap(activity, 6));
                hero.addView(GlassKit.text(activity, date(event.optLong("event_date"))
                        + " · " + event.optString("event_location"), 13, false, 0xffeadbea),
                        GlassKit.matchWrap(activity, 6));
                TextView open = GlassKit.orangeButton(activity, "View event", 13);
                open.setOnClickListener(v -> showPost(event, null));
                hero.addView(open, GlassKit.matchWrap(activity, 10));
            }
            featuredEvent.addView(GlassKit.keep(hero));
        }, (code, message) -> {
            featuredEvent.removeAllViews();
            featuredEvent.addView(infoCard("Events are unavailable. Tap Refresh to try again."), GlassKit.matchWrap(activity, 0));
        });
    }

    private void refreshGroupShortcuts() {
        myGroups.removeAllViews();
        if (session().isGuest()) {
            myGroups.addView(infoCard("Sign in to see your groups."), GlassKit.matchWrap(activity, 0));
            return;
        }
        String expectedOwner = owner;
        get("api/community/groups", result -> {
            if (!expectedOwner.equals(owner)) return;
            churchAdmin = result.optBoolean("viewer_is_admin", churchAdmin);
            myGroups.removeAllViews();
            JSONArray groups = result.optJSONArray("groups");
            if (groups == null || groups.length() == 0) {
                myGroups.addView(text("Your groups will appear here when an administrator adds you.", 13));
                return;
            }
            android.widget.HorizontalScrollView scrolling = new android.widget.HorizontalScrollView(activity);
            scrolling.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(activity);
            for (int i = 0; i < groups.length(); i++) {
                JSONObject group = groups.optJSONObject(i);
                if (group == null || !group.optBoolean("is_member")) continue;
                Button shortcut = button(group.optString("name"), () -> showGroup(group));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(48));
                params.rightMargin = dp(8);
                row.addView(shortcut, params);
            }
            if (row.getChildCount() == 0) {
                myGroups.addView(text("Your groups will appear here when an administrator adds you.", 13));
            } else {
                scrolling.addView(row);
                myGroups.addView(scrolling);
            }
        }, (code, message) -> {
            myGroups.removeAllViews();
            myGroups.addView(text(error(code, message), 13));
        });
    }

    private void showInbox() {
        if (!signedIn()) return;
        LinearLayout body = column();
        body.addView(button("Activity", this::showNotifications));
        body.addView(button("Messages", this::showConversations));
        body.addView(button("Scan QR to connect", () -> QrConnectionDialog.show(activity)));
        panel("Inbox", body);
    }

    private LinearLayout tileRow(View a, View b) {
        LinearLayout r = new LinearLayout(activity);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.addView(a, new LinearLayout.LayoutParams(0, dp(84), 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(84), 1f);
        lp.leftMargin = dp(10);
        r.addView(b, lp);
        return GlassKit.keep(r);
    }

    /** Mockup tile: 84dp, 24dp corners, 32dp icon square top-left, 13sp bold label bottom-left. */
    private View tile(String label, int icon, boolean orange, Runnable click) {
        LinearLayout t = new LinearLayout(activity);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), dp(14), dp(14), dp(12));
        if (orange) {
            android.graphics.drawable.GradientDrawable bg = (android.graphics.drawable.GradientDrawable) GlassKit.orange(activity, 24);
            bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#99FFFFFF"));
            t.setBackground(bg);
            GlassKit.glow(t, GlassKit.ORANGE, 8);
        } else {
            t.setBackground(GlassKit.glass(activity, 24));
        }
        android.graphics.drawable.GradientDrawable sq;
        if (orange) {
            sq = new android.graphics.drawable.GradientDrawable();
            sq.setColor(Color.parseColor("#40FFFFFF"));
        } else {
            sq = new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    new int[]{GlassKit.PURPLE_TOP, GlassKit.PURPLE_BOTTOM});
        }
        sq.setCornerRadius(dp(10));
        t.addView(GlassKit.iconBadge(activity, icon, sq, 32, 18), new LinearLayout.LayoutParams(dp(32), dp(32)));
        View spacer = new View(activity);
        t.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));
        t.addView(GlassKit.text(activity, label, 13, true, orange ? Color.WHITE : GlassKit.text()));
        t.setClickable(true);
        t.setOnClickListener(v -> { if (click != null) click.run(); });
        return GlassKit.keep(t);
    }

    /** Small glass chips: 11sp semibold, padding 7/12, as in the mockup. */
    private View chipRow(String[] labels, Runnable[] actions) {
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            final Runnable action = actions[i];
            TextView chip = GlassKit.text(activity, labels[i], 11, true,
                    GlassKit.light() ? Color.parseColor("#3D1749") : GlassKit.text());
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackground(GlassKit.glassControl(activity, 999));
            chip.setClickable(true);
            chip.setOnClickListener(v -> action.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(6);
            row.addView(chip, lp);
        }
        hsv.addView(row);
        return GlassKit.keep(hsv);
    }

    public void refresh() {
        if (!sameScope()) { resetScope(); feed.removeAllViews(); pinnedHolder.removeAllViews(); circlesHolder.removeAllViews(); }
        loadPinned();
        loadSpaces();
        if (myGroups != null) refreshGroupShortcuts();
        if (featuredEvent != null) refreshFeaturedEvent();
        String key = "feed_" + filter;
        renderPosts(feed, store.cached(key).optJSONArray("posts"), null);
        status.setText("Refreshing… Saved drafts remain on this phone until sent.");
        get("api/community/posts?limit=30&type=" + filter, response -> {
            store.cache(key, response); renderPosts(feed, response.optJSONArray("posts"), null);
            status.setText(session().isGuest() ? "Public discussions · Sign in from Profile to join in" : "Connected · " + store.drafts().length() + " saved drafts");
        }, (code, message) -> status.setText(error(code, message) + "\nShowing saved discussions. Tap Refresh to reconnect."));
    }
    private void renderPosts(LinearLayout target, JSONArray posts, String groupId) {
        target.removeAllViews();
        if (posts == null || posts.length() == 0) {
            LinearLayout empty = GlassKit.card(activity, 24, 14);
            empty.addView(GlassKit.text(activity, "No discussions here yet. Share a thought, prayer, or praise.", 13, false, GlassKit.body()));
            target.addView(empty, GlassKit.matchWrap(activity, 10));
            return;
        }
        for (int i = 0; i < posts.length(); i++) {
            JSONObject post = posts.optJSONObject(i); if (post == null) continue;
            boolean event = "EVENT".equals(post.optString("type"));
            // Events are the deep purple card; everything else is a glass card (mockup "Recent activity")
            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), dp(14), dp(14), dp(14));
            if (event) {
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{Color.parseColor("#4A1B59"), Color.parseColor("#2F0D39")});
                bg.setCornerRadius(dp(24));
                bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#26FFFFFF"));
                card.setBackground(bg);
                // Mockup: box-shadow 0 12px 28px rgba(61,23,73,0.3) (deeper on the dark page)
                GlassKit.shadow(card, Color.parseColor(GlassKit.light() ? "#4D3D1749" : "#4D000000"), 12, 28);
            } else {
                card.setBackground(GlassKit.glass(activity, 24));
            }
            GlassKit.keep(card);
            int titleColor = event ? Color.parseColor("#F5F0F7") : GlassKit.text();
            int bodyColor = event ? Color.parseColor("#E6D8EE") : GlassKit.body();
            int labelColor = event ? Color.parseColor("#F8C894") : GlassKit.accent();

            String type = post.optString("type", "GENERAL");
            TextView label = GlassKit.text(activity, ((post.optBoolean("is_pinned") ? "PINNED · " : "") + type + " · "
                    + date(post.optLong("created_at"))).toUpperCase(java.util.Locale.ROOT), 11, true, labelColor);
            label.setLetterSpacing(0.06f);
            card.addView(label);
            card.addView(GlassKit.text(activity, post.optString("title"), 16, true, titleColor), GlassKit.matchWrap(activity, 4));
            TextView body = GlassKit.text(activity, post.optString("content"), 12, false, bodyColor);
            body.setLineSpacing(0f, 1.35f);
            card.addView(body, GlassKit.matchWrap(activity, 4));
            String author = post.optString("author_name");
            if (!author.isEmpty()) {
                card.addView(GlassKit.text(activity, "— " + author, 11, false, event ? Color.parseColor("#CDBBD6") : GlassKit.muted()),
                        GlassKit.matchWrap(activity, 4));
            }
            if (!post.optString("media_url").isEmpty()) addPhoto(card, post.optString("media_url"));
            if (post.optBoolean("is_answered")) card.addView(GlassKit.text(activity, "Prayer answered", 12, true, labelColor), GlassKit.matchWrap(activity, 6));
            if (event) card.addView(GlassKit.text(activity, date(post.optLong("event_date")) + " · " + post.optString("event_location"), 12, false, bodyColor), GlassKit.matchWrap(activity, 6));

            LinearLayout pills = new LinearLayout(activity);
            pills.setOrientation(LinearLayout.HORIZONTAL);
            boolean amened = post.optBoolean("user_has_amened");
            TextView amen = postPill("Amen · " + post.optInt("amen_count"), event, amened);
            amen.setOnClickListener(v -> {
                if (!signedIn()) return;
                post("api/community/posts/" + encode(post.optString("id")) + "/amen", new JSONObject(), r -> {
                    postSafe(post, "amen_count", r.optInt("amenCount")); postSafe(post, "user_has_amened", true);
                    renderPosts(target, posts, groupId);
                }, this::showError);
            });
            pills.addView(amen);
            TextView comments = postPill("Comments · " + post.optInt("comment_count"), event, false);
            comments.setOnClickListener(v -> showPost(post, groupId));
            LinearLayout.LayoutParams lpC = new LinearLayout.LayoutParams(-2, -2);
            lpC.leftMargin = dp(8);
            pills.addView(comments, lpC);
            card.addView(GlassKit.keep(pills), GlassKit.matchWrap(activity, 10));

            card.setClickable(true);
            card.setOnClickListener(v -> showPost(post, groupId));
            target.addView(card, GlassKit.matchWrap(activity, 10));
        }
    }

    /** Amen / Comments pills: 12sp bold, padding 9/16. Filled when the member has said Amen. */
    private TextView postPill(String text, boolean onDark, boolean filled) {
        boolean light = GlassKit.light() && !onDark;
        TextView pill = GlassKit.text(activity, text, 12, true,
                filled ? Color.WHITE : (light ? Color.parseColor("#3D1749") : Color.parseColor("#F5F0F7")));
        pill.setPadding(dp(16), dp(9), dp(16), dp(9));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(999));
        if (filled) {
            bg.setColor(light ? Color.parseColor("#3D1749") : GlassKit.PURPLE_TOP);
            bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#4DFFFFFF"));
        } else if (light) {
            bg.setColor(Color.parseColor("#143D1749"));
            bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#333D1749"));
        } else {
            bg.setColor(Color.parseColor("#24FFFFFF"));
            bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#40FFFFFF"));
        }
        pill.setBackground(bg);
        pill.setClickable(true);
        return pill;
    }

    private void showPost(JSONObject post, String groupId) {
        JSONObject group = groupFor(groupId);
        boolean moderator = group != null && canModerate(group);
        LinearLayout body = column();
        body.addView(text(post.optString("title"), 21)); body.addView(text(post.optString("content"), 16));
        if (!post.optString("media_url").isEmpty()) addPhoto(body, post.optString("media_url"));
        if (owner.equals(post.optString("author_id"))) {
            row(body, button("Edit", () -> editPost(post)), button("Delete", () -> deletePost(post)));
            if ("PRAYER".equals(post.optString("type")) && !post.optBoolean("is_answered")) body.addView(button("Mark prayer answered", () -> {
                JSONObject value = new JSONObject(); postSafe(value, "isAnswered", true);
                request("PUT", "api/community/posts/" + encode(post.optString("id")), value, r -> { toast("Prayer marked answered"); refresh(); }, this::showError);
            }));
        } else {
            row(body, button("Report", () -> reportItem("POST", post.optString("id"), "post")), button("Hide", () -> hidePost(post)));
            if (moderator) body.addView(button("Delete post as leader", () -> deletePost(post)));
        }
        if ("EVENT".equals(post.optString("type"))) {
            body.addView(text("When: " + date(post.optLong("event_date")) + "\nWhere: " + post.optString("event_location"), 15));
            row(body, button("I'm attending", () -> rsvp(post, "ATTENDING")), button("Can't attend", () -> rsvp(post, "DECLINED")));
        }
        LinearLayout comments = column(); body.addView(comments);
        if (group != null && !may(group, "comment_policy")) {
            body.addView(text("Comments in this group are limited to its leaders and officers.", 13));
        } else {
            EditText input = input("Write a thoughtful comment", true); body.addView(input);
            Button send = button("Send comment", () -> {
                if (!signedIn() || !required(input)) return;
                JSONObject value = new JSONObject(); postSafe(value, "id", id("comm")); postSafe(value, "content", input.getText().toString().trim());
                saveAndSend("api/community/posts/" + encode(post.optString("id")) + "/comments", value, "Comment: " + post.optString("title"), r -> {
                    input.setText(""); loadComments(comments, post.optString("id"), moderator); refresh();
                });
            });
            body.addView(send);
        }
        panel("Discussion", body); loadComments(comments, post.optString("id"), moderator);
    }
    private void loadComments(LinearLayout target, String postId, boolean moderator) {
        target.removeAllViews(); target.addView(text("Loading comments…", 14));
        get("api/community/posts/" + encode(postId) + "/comments", r -> {
            target.removeAllViews(); JSONArray rows = r.optJSONArray("comments");
            if (rows == null || rows.length() == 0) target.addView(text("Start the conversation.", 14));
            if (rows != null) for (int i = 0; i < rows.length(); i++) {
                JSONObject c = rows.optJSONObject(i); if (c == null) continue;
                String commentId = c.optString("id");
                boolean mine = owner.equals(c.optString("author_id"));
                LinearLayout card = card(target);
                card.addView(text(c.optString("author_name") + " · " + date(c.optLong("created_at")), 12));
                card.addView(text(c.optString("content"), 16));
                if (mine) card.addView(button("Delete my comment", () -> deleteComment(postId, commentId, target, moderator)));
                else if (moderator) card.addView(button("Delete comment as leader", () -> deleteComment(postId, commentId, target, moderator)));
                else card.addView(button("Report", () -> reportItem("COMMENT", commentId, "comment")));
            }
        }, (c, m) -> { target.removeAllViews(); target.addView(text(error(c, m), 14)); });
    }
    private void deletePost(JSONObject post) {
        AppDialogs.builder(activity).setTitle("Delete this post?").setMessage("Comments and reactions will also be removed.")
                .setNegativeButton("Keep", null)
                .setPositiveButton("Delete", (d, w) -> request("DELETE", "api/community/posts/" + encode(post.optString("id")), null,
                        r -> { toast("Post deleted"); refresh(); }, this::showError))
                .show();
    }
    private void deleteComment(String postId, String commentId, LinearLayout target, boolean moderator) {
        AppDialogs.builder(activity).setTitle("Delete this comment?").setNegativeButton("Keep", null)
                .setPositiveButton("Delete", (d, w) -> request("DELETE", "api/community/posts/" + encode(postId) + "/comments/" + encode(commentId), null,
                        r -> { toast("Comment deleted"); loadComments(target, postId, moderator); }, this::showError))
                .show();
    }
    private void hidePost(JSONObject post) {
        post("api/community/posts/" + encode(post.optString("id")) + "/hide", new JSONObject(), r -> { toast("Hidden from your feed"); refresh(); }, this::showError);
    }
    /** Sends a report to group leaders and the church admin. The reporter's identity is not shown to the author. */
    private void reportItem(String targetType, String targetId, String label) {
        LinearLayout body = column();
        EditText reason = input("Tell leaders briefly why you are reporting this", true);
        body.addView(reason);
        AlertDialog dialog = panel("Report this " + label, body);
        body.addView(button("Send report", () -> {
            if (!required(reason)) return;
            JSONObject value = new JSONObject();
            postSafe(value, "targetType", targetType);
            postSafe(value, "targetId", targetId);
            postSafe(value, "reason", reason.getText().toString().trim());
            post("api/community/reports", value, r -> {
                dialog.dismiss();
                toast(r.optBoolean("duplicate") ? "You already reported this. Leaders will review it." : "Thank you. Leaders will review it.");
            }, this::showError);
        }));
    }
    private void composePost(String groupId, Runnable after) {
        if (!signedIn()) return;
        LinearLayout body=column(); Spinner type=spinner(new String[]{"GENERAL","PRAYER","PRAISE","EVENT"});body.addView(type);
        EditText title=input("Title",false), message=input("Share your thought…",true), location=input("Event location (events only)",false);
        body.addView(title);body.addView(message);body.addView(location);
        String[] photo={""}; TextView photoState=text("No photo attached",13); body.addView(photoState);
        row(body,button("Attach photo",()->pickPhoto(url->{photo[0]=url;photoState.setText("Photo ready to publish");})),button("Remove photo",()->{photo[0]="";photoState.setText("No photo attached");}));
        long[] when={System.currentTimeMillis()+3600000};Button date=button("Event time: "+date(when[0]),()->{});
        date.setOnClickListener(v->chooseDate(when,date));body.addView(date);
        AlertDialog dialog=panel("Share with "+(groupId==null?"the community":"your group"),body);
        body.addView(button("Publish",()->{
            if(!required(title)||!required(message))return;
            JSONObject value=new JSONObject();postSafe(value,"id",id("post"));postSafe(value,"type",type.getSelectedItem().toString());
            postSafe(value,"title",title.getText().toString().trim());postSafe(value,"content",message.getText().toString().trim());postSafe(value,"mediaUrl",photo[0]);
            if(groupId!=null)postSafe(value,"groupId",groupId);
            if("EVENT".equals(type.getSelectedItem())) {postSafe(value,"eventDate",when[0]);postSafe(value,"eventLocation",location.getText().toString().trim());}
            saveAndSend("api/community/posts",value,"Post: "+title.getText(),r->{dialog.dismiss();refresh();if(after!=null)after.run();});
        }));
    }
    private void editPost(JSONObject original) {
        LinearLayout body=column();EditText title=input("Title",false),message=input("Content",true);
        title.setText(original.optString("title"));message.setText(original.optString("content"));body.addView(title);body.addView(message);
        AlertDialog dialog=panel("Edit post",body);body.addView(button("Save changes",()->{
            if(!required(title)||!required(message))return;JSONObject value=new JSONObject();postSafe(value,"title",title.getText().toString().trim());postSafe(value,"content",message.getText().toString().trim());
            request("PUT","api/community/posts/"+encode(original.optString("id")),value,r->{dialog.dismiss();refresh();},this::showError);
        }));
    }
    private void rsvp(JSONObject event,String state) {
        if(!signedIn())return;JSONObject body=new JSONObject();postSafe(body,"status",state);
        post("api/community/posts/"+encode(event.optString("id"))+"/rsvp",body,r->toast("RSVP saved · "+r.optInt("attendingCount")+" attending"),this::showError);
    }
    // Office names as the server stores them (server/src/community/groupPermissions.js).
    private static final String[] FELLOWSHIP_OFFICES = {"CHAIR", "VICE_CHAIR", "SECRETARY", "TREASURER", "MEMBER"};
    private static final String[] DEPARTMENT_OFFICES = {"LEADER", "MEMBER"};

    private static String str(JSONObject object, String key) {
        return object.isNull(key) ? "" : object.optString(key);
    }
    private static String officeLabel(String role) {
        switch (role) {
            case "LEADER": return "Leader";
            case "CHAIR": return "Chair";
            case "VICE_CHAIR": return "Vice chair";
            case "SECRETARY": return "Secretary";
            case "TREASURER": return "Treasurer";
            default: return "Member";
        }
    }
    private static String sentence(String action) {
        String words = action.replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        return words.isEmpty() ? words : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }
    private static boolean isOfficial(JSONObject group) {
        String type = str(group, "group_type");
        return "FELLOWSHIP".equals(type) || "DEPARTMENT".equals(type);
    }
    /** The office that manages members, offices and settings. Mirrors the server. */
    private static boolean leads(JSONObject group) {
        String role = str(group, "my_role");
        return "FELLOWSHIP".equals(str(group, "group_type")) ? "CHAIR".equals(role) : "LEADER".equals(role);
    }
    /** Leader, chair, vice chair and secretary may delete any post or comment. The treasurer may not. Mirrors the server. */
    private static boolean officerModerates(JSONObject group) {
        String role = str(group, "my_role");
        return "LEADER".equals(role) || "CHAIR".equals(role) || "VICE_CHAIR".equals(role) || "SECRETARY".equals(role);
    }
    private boolean manages(JSONObject group) { return churchAdmin || leads(group); }
    private boolean canModerate(JSONObject group) { return churchAdmin || officerModerates(group); }
    /** Posting or commenting: everyone when the policy is MEMBERS, otherwise admin offices and the church admin. */
    private boolean may(JSONObject group, String policyField) {
        if ("MEMBERS".equals(str(group, policyField)) || churchAdmin) return true;
        String role = str(group, "my_role");
        return "LEADER".equals(role) || "CHAIR".equals(role) || "VICE_CHAIR".equals(role) || "SECRETARY".equals(role) || "TREASURER".equals(role);
    }
    private JSONObject groupFor(String groupId) {
        return groupId != null && activeGroup != null && groupId.equals(activeGroup.optString("id")) ? activeGroup : null;
    }

    // ---------------------------------------------------------------------
    // Spaces, councils and departments. The server decides every permission;
    // the app only shows what the server returned.
    // ---------------------------------------------------------------------
    private void loadPinned() {
        if (session().isGuest()) { pinnedHolder.removeAllViews(); return; }
        renderPinned(store.cached("spaces_pinned").optJSONObject("post"));
        get("api/community/spaces/broadcast/pinned", r -> { store.cache("spaces_pinned", r); renderPinned(r.optJSONObject("post")); },
                (code, message) -> { if (code == 401 || code == 403) { store.cache("spaces_pinned", new JSONObject()); pinnedHolder.removeAllViews(); } });
    }
    private void renderPinned(JSONObject post) {
        pinnedHolder.removeAllViews();
        if (post == null) return;
        LinearLayout card = column();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(CommunityPalette.rounded(CommunityPalette.PURPLE, dp(20), 0, 0));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(4), 0, dp(10));
        pinnedHolder.addView(card, params);
        TextView label = text("Pinned · From the Bishop · " + date(post.optLong("created_at")), 12);
        label.setTextColor(CommunityPalette.ORANGE_TINT);
        card.addView(label);
        TextView title = text(post.optString("title"), 19); title.setTextColor(Color.WHITE);
        if (!post.optString("title").isEmpty()) card.addView(title);
        TextView body = text(post.optString("body"), 16); body.setTextColor(Color.WHITE);
        card.addView(body);
        JSONObject stats = post.optJSONObject("read_stats");
        if (stats != null) {
            TextView read = text(CommunitySpaceLabels.readBy(stats.optInt("readBy"), stats.optInt("audience")), 13);
            read.setTextColor(CommunityPalette.ORANGE_TINT);
            card.addView(read);
        }
        if (post.optBoolean("confirmed_read")) {
            TextView done = text("You marked this as read ✓", 14); done.setTextColor(Color.WHITE); card.addView(done);
        } else {
            card.addView(button("Mark as read", () -> confirmRead(post.optString("id"), this::loadPinned)));
        }
    }
    private void confirmRead(String postId, Runnable after) {
        if (!signedIn()) return;
        JSONObject body = new JSONObject(); postSafe(body, "seen", true); postSafe(body, "confirmRead", true);
        post("api/community/spaces/posts/" + encode(postId) + "/receipt", body, r -> { toast("Marked as read"); after.run(); }, this::showError);
    }

    private void loadSpaces() {
        if (session().isGuest()) {
            circlesHolder.removeAllViews();
            if (spacesSection != null) { spacesSection.removeAllViews(); spacesSection.addView(text("Sign in from Profile to see church announcements and your departments.", 15)); }
            return;
        }
        JSONObject cached = store.cached("spaces_list");
        if (cached.length() > 0) renderSpaces(cached);
        get("api/community/spaces", r -> { store.cache("spaces_list", r); renderSpaces(r); }, (code, message) -> {
            if (code == 401 || code == 403) { store.cache("spaces_list", new JSONObject()); renderSpaces(new JSONObject()); }
            else if (spacesSection != null) toast(error(code, message) + (cached.length() > 0 ? " · Showing saved list" : ""));
        });
    }
    private void renderSpaces(JSONObject response) {
        churchRole = response.optString("churchRole", "member");
        JSONObject sections = response.optJSONObject("sections");
        renderCircles(sections == null ? null : sections.optJSONArray("myDepartments"));
        if (spacesSection == null) return;
        spacesSection.removeAllViews();
        if (sections == null) { spacesSection.addView(text("Spaces could not load. Pull up Community again when connected.", 15)); return; }
        boolean any = false;
        for (String key : new String[]{"church", "leadership", "myDepartments", "discover"}) {
            JSONArray items = sections.optJSONArray(key);
            if (items == null || items.length() == 0) continue;
            any = true;
            spacesSection.addView(sectionLabel(CommunitySpaceLabels.sectionTitle(key)));
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item != null) spaceRow(item, "discover".equals(key));
            }
        }
        if (!response.optBoolean("verified") && !any) {
            spacesSection.addView(text("Announcements and departments open once the church office confirms your membership. Ask at the church office.", 15));
        } else if (!any) {
            spacesSection.addView(text("No spaces yet.", 15));
        }
    }
    private void renderCircles(JSONArray departments) {
        circlesHolder.removeAllViews();
        if (departments == null) return;
        for (int i = 0; i < departments.length(); i++) {
            JSONObject item = departments.optJSONObject(i);
            if (item == null) continue;
            LinearLayout cell = new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(4), dp(4), dp(8), dp(4));
            int unread = item.optInt("unread");
            FrameLayout ring = new FrameLayout(activity);
            TextView circle = new TextView(activity);
            circle.setText(CommunitySpaceLabels.initials(item.optString("name")));
            circle.setTextSize(17); circle.setTypeface(Typeface.DEFAULT_BOLD);
            circle.setGravity(Gravity.CENTER); circle.setTextColor(CommunityPalette.PURPLE_TEXT);
            circle.setBackground(CommunityPalette.circle(CommunityPalette.PURPLE_TINT, unread > 0 ? CommunityPalette.ORANGE : CommunityPalette.STROKE, dp(unread > 0 ? 3 : 1)));
            ring.addView(circle, new FrameLayout.LayoutParams(dp(56), dp(56)));
            if (unread > 0) ring.addView(badge(CommunitySpaceLabels.unreadBadge(unread)), new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
            cell.addView(ring);
            TextView name = new TextView(activity);
            name.setText(item.optString("name")); name.setTextSize(12); name.setTextColor(CommunityPalette.TEXT);
            name.setMaxWidth(dp(72)); name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(name);
            cell.setContentDescription(item.optString("name") + (unread > 0 ? ", " + unread + " new updates" : ""));
            cell.setOnClickListener(v -> openSpace(item));
            circlesHolder.addView(cell);
        }
    }
    private TextView badge(String value) {
        TextView badge = new TextView(activity);
        badge.setText(value); badge.setTextSize(11); badge.setTextColor(Color.WHITE); badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER); badge.setMinWidth(dp(20)); badge.setPadding(dp(5), dp(1), dp(5), dp(1));
        badge.setBackground(CommunityPalette.rounded(CommunityPalette.ORANGE, dp(10), 0, 0));
        return badge;
    }
    private TextView chip(String value) {
        TextView chip = new TextView(activity);
        chip.setText(value); chip.setTextSize(12); chip.setTextColor(CommunityPalette.PURPLE_TEXT); chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setPadding(dp(8), dp(2), dp(8), dp(2));
        chip.setBackground(CommunityPalette.rounded(CommunityPalette.PURPLE_TINT, dp(10), 0, 0));
        return chip;
    }
    private TextView sectionLabel(String value) {
        TextView label = text(value, 12);
        label.setTextColor(CommunityPalette.MUTED); label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(dp(4), dp(14), 0, dp(4));
        return label;
    }
    private void spaceRow(JSONObject item, boolean discover) {
        LinearLayout card = card(spacesSection);
        LinearLayout head = new LinearLayout(activity);
        head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(item.optString("name"), 17); name.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        String role = CommunitySpaceLabels.roleBadge(item.optString("role", null));
        if (!role.isEmpty()) head.addView(chip(role));
        if (item.optBoolean("muted")) head.addView(chip("Muted"));
        String unread = CommunitySpaceLabels.unreadBadge(item.optInt("unread"));
        if (!unread.isEmpty()) { TextView b = badge(unread); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.setMargins(dp(6), 0, 0, 0); head.addView(b, p); }
        card.addView(head);
        if (!item.optString("description").isEmpty()) { TextView d = text(item.optString("description"), 14); d.setTextColor(CommunityPalette.MUTED); card.addView(d); }
        if (discover) {
            card.addView(button("Join", () -> joinSpace(item)));
        } else {
            card.setMinimumHeight(dp(44));
            card.setOnClickListener(v -> openSpace(item));
            card.setContentDescription("Open " + item.optString("name"));
        }
    }
    private void joinSpace(JSONObject item) {
        if (!signedIn()) return;
        post("api/community/spaces/" + encode(item.optString("id")) + "/join", new JSONObject(), r -> { toast("You joined " + item.optString("name")); loadSpaces(); }, this::showError);
    }
    private void openSpace(JSONObject item) {
        if (!signedIn()) return;
        switch (item.optString("type")) {
            case "church": openAnnouncements(item); break;
            case "council": openCouncil(item); break;
            default: openDepartment(item); break;
        }
        post("api/community/spaces/" + encode(item.optString("id")) + "/read", new JSONObject(), r -> loadSpaces(), (c, m) -> { });
    }

    /** Tab strip inside a space screen; each tab renders into the shared body. */
    private interface TabRender { void render(LinearLayout target); }
    private void tabbedSpace(String title, String[] names, TabRender[] renders, LinearLayout header) {
        LinearLayout body = column();
        if (header != null) body.addView(header);
        LinearLayout strip = new LinearLayout(activity);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(strip);
        LinearLayout target = column();
        body.addView(target);
        TextView[] tabs = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            TextView tab = new TextView(activity);
            tab.setText(names[i]); tab.setTextSize(14); tab.setGravity(Gravity.CENTER); tab.setMinHeight(dp(44));
            tab.setTypeface(Typeface.DEFAULT_BOLD);
            tab.setOnClickListener(v -> {
                for (int j = 0; j < tabs.length; j++) {
                    tabs[j].setTextColor(j == index ? CommunityPalette.PURPLE_TEXT : CommunityPalette.MUTED);
                    tabs[j].setBackground(j == index ? CommunityPalette.rounded(CommunityPalette.PURPLE_TINT, dp(18), 0, 0) : null);
                }
                target.removeAllViews();
                renders[index].render(target);
            });
            tabs[i] = tab;
            strip.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        panel(title, body);
        tabs[0].performClick();
    }

    // L1: the church Announcements space. Bishop approves leaders' broadcasts here.
    private void openAnnouncements(JSONObject space) {
        LinearLayout body = column();
        if (space.optJSONArray("postKinds") != null && space.optJSONArray("postKinds").length() > 0) {
            body.addView(button(space.optBoolean("needsApproval") ? "New broadcast (the Bishop approves it)" : "New broadcast", () -> openComposer(space)));
        }
        LinearLayout list = column(); body.addView(list);
        panel(space.optString("name", "Announcements"), body);
        loadSpacePosts(space, null, list);
    }

    // L2 and L3: councils. Chat, plus pinned messages and events (the council calendar).
    private void openCouncil(JSONObject space) {
        LinearLayout header = column();
        TextView note = text("Private · only council members can see this.", 13); note.setTextColor(CommunityPalette.MUTED); header.addView(note);
        tabbedSpace(space.optString("name"), new String[]{"Chat", "Pinned", "Calendar"}, new TabRender[]{
                target -> renderChat(space, target),
                target -> { addComposeButton(space, target, "announcement"); LinearLayout list = column(); target.addView(list); loadSpacePosts(space, "announcement", list); },
                target -> { addComposeButton(space, target, "event"); LinearLayout list = column(); target.addView(list); loadSpacePosts(space, "event", list); }
        }, header);
    }

    // L4: department spaces. Announcements are HOD-only; members chat.
    private void openDepartment(JSONObject space) {
        LinearLayout header = column();
        String role = CommunitySpaceLabels.roleBadge(space.optString("role", null));
        if (!role.isEmpty()) header.addView(chip("You: " + role));
        boolean muted = space.optBoolean("muted");
        Button mute = quietButton(muted ? "Unmute chat" : "Mute chat", () -> {
            JSONObject data = new JSONObject(); postSafe(data, "muted", !muted);
            post("api/community/spaces/" + encode(space.optString("id")) + "/mute", data, r -> { toast(r.optBoolean("muted") ? "Chat muted. Church broadcasts still reach you." : "Chat unmuted"); loadSpaces(); }, this::showError);
        });
        if ("member".equals(space.optString("role"))) {
            row(header, mute, quietButton("Leave department", () -> AppDialogs.builder(activity)
                    .setTitle("Leave " + space.optString("name") + "?").setMessage("You can join again from Discover.")
                    .setNegativeButton("Stay", null).setPositiveButton("Leave", (d, w) ->
                            post("api/community/spaces/" + encode(space.optString("id")) + "/leave", new JSONObject(), r -> { toast("You left " + space.optString("name")); loadSpaces(); }, this::showError)).show()));
        } else {
            header.addView(mute);
        }
        tabbedSpace(space.optString("name"), new String[]{"Announcements", "Chat", "Events", "Members"}, new TabRender[]{
                target -> { addComposeButton(space, target, "announcement"); LinearLayout list = column(); target.addView(list); loadSpacePosts(space, "announcement", list); },
                target -> renderChat(space, target),
                target -> { addComposeButton(space, target, "event"); LinearLayout list = column(); target.addView(list); loadSpacePosts(space, "event", list); },
                target -> renderMembers(space, target)
        }, header);
    }
    private void addComposeButton(JSONObject space, LinearLayout target, String kind) {
        JSONArray kinds = space.optJSONArray("postKinds");
        boolean allowed = false;
        if (kinds != null) for (int i = 0; i < kinds.length(); i++) if (kind.equals(kinds.optString(i))) allowed = true;
        if (allowed) target.addView(button("+ " + CommunitySpaceLabels.kindLabel(kind), () -> openComposer(space, kind)));
    }

    private void loadSpacePosts(JSONObject space, String kind, LinearLayout list) {
        list.removeAllViews(); list.addView(text("Loading…", 14));
        String endpoint = "api/community/spaces/" + encode(space.optString("id")) + "/posts" + (kind == null ? "" : "?kind=" + encode(kind));
        // Council and department content is not cached on the phone.
        get(endpoint, r -> {
            list.removeAllViews();
            JSONArray posts = r.optJSONArray("posts");
            if (posts == null || posts.length() == 0) { list.addView(text("Nothing here yet.", 15)); return; }
            for (int i = 0; i < posts.length(); i++) {
                JSONObject p = posts.optJSONObject(i);
                if (p != null) spacePostCard(space, p, list, () -> loadSpacePosts(space, kind, list));
            }
        }, (code, message) -> { list.removeAllViews(); list.addView(text(error(code, message), 14)); });
    }
    private void spacePostCard(JSONObject space, JSONObject p, LinearLayout list, Runnable reload) {
        LinearLayout card = card(list);
        boolean high = "high".equals(p.optString("priority"));
        if (high) card.setBackground(CommunityPalette.rounded(CommunityPalette.CARD, dp(18), CommunityPalette.PURPLE, dp(2)));
        String state = "pending_approval".equals(p.optString("status")) ? "Waiting for the Bishop · " : ("rejected".equals(p.optString("status")) ? "Not approved · " : "");
        TextView meta = text(state + (p.optBoolean("pinned") ? "Pinned · " : "") + CommunitySpaceLabels.kindLabel(p.optString("kind")) + " · " + p.optString("author_name") + " · " + date(p.optLong("created_at")), 12);
        meta.setTextColor(high ? CommunityPalette.PURPLE_TEXT : CommunityPalette.MUTED);
        card.addView(meta);
        if (!p.optString("title").isEmpty()) card.addView(text(p.optString("title"), 18));
        card.addView(text(p.optString("body"), 16));
        if ("event".equals(p.optString("kind")) && p.optLong("event_at") > 0) card.addView(chip("When: " + date(p.optLong("event_at"))));
        JSONObject stats = p.optJSONObject("read_stats");
        if (stats != null) { TextView read = text(CommunitySpaceLabels.readBy(stats.optInt("readBy"), stats.optInt("audience")), 13); read.setTextColor(CommunityPalette.MUTED); card.addView(read); }
        if ("published".equals(p.optString("status"))) {
            if (p.optBoolean("confirmed_read")) { TextView done = text("You marked this as read ✓", 13); done.setTextColor(CommunityPalette.MUTED); card.addView(done); }
            else if (high || "announcement".equals(p.optString("kind"))) card.addView(button("Mark as read", () -> confirmRead(p.optString("id"), reload)));
        }
        if ("pending_approval".equals(p.optString("status")) && "church".equals(space.optString("type")) && "bishop".equals(churchRole)) {
            row(card, button("Approve and send", () -> approve(p, true, reload)), quietButton("Decline", () -> approve(p, false, reload)));
        }
        if (p.optBoolean("mine") || space.optBoolean("canModerate")) {
            card.addView(quietButton("Remove", () -> AppDialogs.builder(activity).setTitle("Remove this post?")
                    .setNegativeButton("Keep", null).setPositiveButton("Remove", (d, w) ->
                            request("DELETE", "api/community/spaces/posts/" + encode(p.optString("id")), null, r -> { toast("Removed"); reload.run(); }, this::showError)).show()));
        }
    }
    private void approve(JSONObject p, boolean yes, Runnable reload) {
        JSONObject data = new JSONObject(); postSafe(data, "approve", yes);
        post("api/community/spaces/posts/" + encode(p.optString("id")) + "/approve", data, r -> { toast(yes ? "Approved. Members now see it." : "Declined"); reload.run(); loadPinned(); }, this::showError);
    }

    private void renderChat(JSONObject space, LinearLayout target) {
        if (!space.optBoolean("canChat")) { target.addView(text("This space has no chat.", 15)); return; }
        LinearLayout messages = column(); target.addView(messages);
        EditText input = input("Message " + space.optString("name"), true); input.setMinLines(1); target.addView(input);
        Runnable load = () -> get("api/community/spaces/" + encode(space.optString("id")) + "/messages", r -> {
            messages.removeAllViews();
            JSONArray rows = r.optJSONArray("messages");
            if (rows == null || rows.length() == 0) { messages.addView(text("No messages yet. Say hello.", 15)); return; }
            for (int i = 0; i < rows.length(); i++) { JSONObject m = rows.optJSONObject(i); if (m != null) bubble(messages, space, m); }
        }, (code, message) -> { messages.removeAllViews(); messages.addView(text(error(code, message), 14)); });
        String[] pendingId = {id("sm")};
        row(target, button("Send", () -> {
            if (!required(input)) return;
            JSONObject value = new JSONObject(); postSafe(value, "id", pendingId[0]); postSafe(value, "body", input.getText().toString().trim());
            post("api/community/spaces/" + encode(space.optString("id")) + "/messages", value, r -> {
                input.setText(""); pendingId[0] = id("sm"); load.run();
            }, (code, message) -> alert("Not sent", error(code, message) + "\nYour text is still in the box. Tap Send to try again."));
        }), quietButton("Refresh", load));
        load.run();
    }
    private void bubble(LinearLayout parent, JSONObject space, JSONObject m) {
        boolean mine = m.optBoolean("mine");
        LinearLayout holder = new LinearLayout(activity);
        holder.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.setBackground(CommunityPalette.rounded(mine ? CommunityPalette.PURPLE : CommunityPalette.CARD, dp(18), CommunityPalette.STROKE, mine ? 0 : dp(1)));
        TextView who = text((mine ? "You" : m.optString("sender_name")) + " · " + date(m.optLong("sent_at")), 11);
        who.setTextColor(mine ? CommunityPalette.ORANGE_TINT : CommunityPalette.MUTED);
        TextView body = text(m.optString("body"), 16); body.setTextColor(mine ? Color.WHITE : CommunityPalette.TEXT);
        box.addView(who); box.addView(body);
        body.setMaxWidth(dp(280)); who.setMaxWidth(dp(280));
        if (mine || space.optBoolean("canModerate")) {
            box.setOnLongClickListener(v -> {
                AppDialogs.builder(activity).setTitle("Remove this message?").setNegativeButton("Keep", null)
                        .setPositiveButton("Remove", (d, w) -> request("DELETE", "api/community/spaces/messages/" + encode(m.optString("id")), null,
                                r -> { toast("Removed"); parent.removeView(holder); }, this::showError)).show();
                return true;
            });
        }
        holder.addView(box, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(3), 0, dp(3));
        parent.addView(holder, params);
    }
    private void renderMembers(JSONObject space, LinearLayout target) {
        LinearLayout list = column(); target.addView(list); list.addView(text("Loading…", 14));
        get("api/community/spaces/" + encode(space.optString("id")) + "/members", r -> {
            list.removeAllViews();
            JSONArray rows = r.optJSONArray("members");
            if (rows == null || rows.length() == 0) { list.addView(text("No members yet.", 15)); return; }
            for (int i = 0; i < rows.length(); i++) {
                JSONObject m = rows.optJSONObject(i); if (m == null) continue;
                LinearLayout line = new LinearLayout(activity); line.setGravity(Gravity.CENTER_VERTICAL); line.setMinimumHeight(dp(44));
                line.addView(text(m.optString("name"), 16), new LinearLayout.LayoutParams(0, -2, 1));
                String role = CommunitySpaceLabels.roleBadge(m.optString("role"));
                if (!role.isEmpty() && !"Member".equals(role)) line.addView(chip(role));
                list.addView(line);
            }
        }, (code, message) -> { list.removeAllViews(); list.addView(text(error(code, message), 14)); });
    }

    // Floating "+": feed post, prayer request, and only the spaces the server says this member may post to.
    private void showComposeChooser() {
        if (!signedIn()) return;
        LinearLayout body = column();
        AlertDialog dialog = panel("Share", body);
        body.addView(button("Feed post: testimony, photo or event", () -> { dialog.dismiss(); composePost(null, null); }));
        body.addView(quietButton("Prayer request (Prayer Wall)", () -> { dialog.dismiss(); openPrayer.run(); }));
        LinearLayout targets = column(); body.addView(targets);
        get("api/community/spaces/composer", r -> {
            JSONArray rows = r.optJSONArray("targets");
            if (rows == null || rows.length() == 0) return;
            targets.addView(sectionLabel("POST TO A SPACE"));
            for (int i = 0; i < rows.length(); i++) {
                JSONObject t = rows.optJSONObject(i); if (t == null) continue;
                JSONObject space = new JSONObject();
                postSafe(space, "id", t.optString("id")); postSafe(space, "name", t.optString("name")); postSafe(space, "type", t.optString("type"));
                postSafe(space, "postKinds", t.optJSONArray("kinds")); postSafe(space, "needsApproval", t.optBoolean("needsApproval"));
                targets.addView(quietButton(CommunitySpaceLabels.composerTarget(t.optString("name"), t.optBoolean("needsApproval")), () -> { dialog.dismiss(); openComposer(space); }));
            }
        }, (code, message) -> { });
    }
    private void openComposer(JSONObject space) {
        JSONArray kinds = space.optJSONArray("postKinds");
        openComposer(space, kinds != null && kinds.length() > 0 ? kinds.optString(0) : "announcement");
    }
    // Bishop broadcast composer, and the announcement/event composer for councils and departments.
    private void openComposer(JSONObject space, String initialKind) {
        if (!signedIn()) return;
        JSONArray allowed = space.optJSONArray("postKinds");
        java.util.List<String> kinds = new java.util.ArrayList<>();
        if (allowed != null) for (int i = 0; i < allowed.length(); i++) if (!"poll".equals(allowed.optString(i))) kinds.add(allowed.optString(i));
        if (kinds.isEmpty()) { alert("Not available", "You can't post in " + space.optString("name") + "."); return; }
        LinearLayout body = column();
        boolean church = "church".equals(space.optString("type"));
        if (church) {
            TextView info = text("High priority: reaches every confirmed member, is pinned at the top of the Feed, has comments off, and asks each member to mark it as read.", 14);
            info.setTextColor(CommunityPalette.PURPLE_TEXT); body.addView(info);
        }
        if (space.optBoolean("needsApproval")) {
            TextView approval = text("The Bishop approves this before members see it.", 14);
            approval.setTextColor(CommunityPalette.ORANGE); body.addView(approval);
        }
        String[] labels = new String[kinds.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = CommunitySpaceLabels.kindLabel(kinds.get(i));
        Spinner kind = spinner(labels);
        int start = kinds.indexOf(initialKind); if (start >= 0) kind.setSelection(start);
        if (labels.length > 1) body.addView(kind);
        EditText title = input("Title", false), message = input("Message", true);
        body.addView(title); body.addView(message);
        long[] when = {System.currentTimeMillis() + 86400000L};
        Button date = button("Event time: " + date(when[0]), () -> { });
        date.setOnClickListener(v -> chooseDate(when, date));
        body.addView(date);
        date.setVisibility("event".equals(kinds.get(Math.max(0, kind.getSelectedItemPosition()))) ? View.VISIBLE : View.GONE);
        kind.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> p, View v, int n, long rowId) {
                date.setVisibility("event".equals(kinds.get(n)) ? View.VISIBLE : View.GONE);
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        String postId = id("sp");
        AlertDialog dialog = panel((church ? "Broadcast · " : "Post · ") + space.optString("name"), body);
        body.addView(button(church ? "Send broadcast" : "Post", () -> {
            if (!required(message)) return;
            String chosen = kinds.get(Math.max(0, kind.getSelectedItemPosition()));
            JSONObject value = new JSONObject();
            postSafe(value, "id", postId); postSafe(value, "kind", chosen);
            postSafe(value, "title", title.getText().toString().trim()); postSafe(value, "body", message.getText().toString().trim());
            if ("event".equals(chosen)) postSafe(value, "eventAt", when[0]);
            post("api/community/spaces/" + encode(space.optString("id")) + "/posts", value, r -> {
                dialog.dismiss();
                JSONObject saved = r.optJSONObject("post");
                toast(saved != null && "pending_approval".equals(saved.optString("status")) ? "Sent to the Bishop for approval" : "Posted");
                loadPinned(); loadSpaces();
            }, (code, msg) -> alert("Not posted", error(code, msg) + "\nYour text is still here. Tap the button to try again."));
        }));
    }

    /** The grouped Spaces list: church-wide, leadership, my departments, discover. */
    private void showSpaces() {
        if (!signedIn()) return;
        LinearLayout body = column();
        AlertDialog dialog = panel("Spaces", body);
        spacesSection = body;
        dialog.setOnDismissListener(d -> { if (spacesSection == body) spacesSection = null; });
        body.addView(text("Loading…", 14));
        loadSpaces();
    }
    private Button quietButton(String title, Runnable click) {
        Button b = button(title, click);
        b.setTextColor(CommunityPalette.PURPLE_TEXT);
        b.setBackground(CommunityPalette.rounded(CommunityPalette.PURPLE_TINT, dp(20), 0, 0));
        return b;
    }

    public void showGroups() {
        if (!signedIn()) return;
        LinearLayout body = column();
        body.addView(text("Fellowships and departments are church groups. The chair or leader adds members. Private groups are yours to run.", 14));
        body.addView(button("+ Create a private group", this::createGroup));
        body.addView(button("My profile and friends", () -> showProfile(owner, "My profile")));
        body.addView(button("Friends", this::showFriends));
        LinearLayout list = column(); body.addView(list); panel("Groups", body);
        getCached("groups", "api/community/groups", response -> {
            churchAdmin = response.optBoolean("viewer_is_admin", churchAdmin);
            JSONArray mine = response.optJSONArray("groups");
            get("api/community/discover", discovered -> renderGroupList(list, mine, discovered.optJSONArray("groups")), (c, m) -> renderGroupList(list, mine, null));
        });
    }
    /** Fellowships, departments and private groups. Official groups the viewer is not in are listed by name only. */
    private void renderGroupList(LinearLayout list, JSONArray mine, JSONArray official) {
        list.removeAllViews();
        java.util.Set<String> joined = new java.util.HashSet<>();
        if (mine != null) for (int i = 0; i < mine.length(); i++) { JSONObject g = mine.optJSONObject(i); if (g != null) joined.add(g.optString("id")); }
        String[] types = {"FELLOWSHIP", "DEPARTMENT", "PRIVATE"};
        String[] headings = {"Fellowships", "Departments", "Private groups"};
        for (int section = 0; section < types.length; section++) {
            list.addView(text(headings[section], 18));
            int shown = 0;
            if (mine != null) for (int i = 0; i < mine.length(); i++) {
                JSONObject g = mine.optJSONObject(i);
                if (g == null || !types[section].equals(str(g, "group_type"))) continue;
                shown++;
                LinearLayout card = card(list);
                card.addView(text(g.optString("name"), 17));
                String office = str(g, "my_role");
                if (!office.isEmpty()) card.addView(text(officeLabel(office) + " · " + g.optInt("member_count") + " members", 13));
                card.addView(text(g.optString("description"), 14));
                card.addView(button("Open", () -> showGroup(g)));
            }
            if (official != null && !"PRIVATE".equals(types[section])) for (int i = 0; i < official.length(); i++) {
                JSONObject g = official.optJSONObject(i);
                if (g == null || !types[section].equals(str(g, "group_type")) || joined.contains(g.optString("id"))) continue;
                shown++;
                LinearLayout card = card(list);
                card.addView(text(g.optString("name"), 17));
                card.addView(text(g.optString("description"), 14));
                card.addView(text("You are not in this group yet. The chair or leader adds members.", 13));
            }
            if (shown == 0) list.addView(text("None yet.", 13));
        }
    }
    private void createGroup() {
        LinearLayout body=column();EditText name=input("Group name",false),description=input("What is this group for?",true);body.addView(name);body.addView(description);
        AlertDialog dialog=panel("Create a private group",body);body.addView(button("Create group",()->{
            if(!required(name))return;JSONObject data=new JSONObject();postSafe(data,"id",id("group"));postSafe(data,"name",name.getText().toString().trim());postSafe(data,"description",description.getText().toString().trim());
            post("api/community/groups",data,r->{dialog.dismiss();JSONObject created=r.optJSONObject("group");if(created!=null)postSafe(created,"my_role","LEADER");showGroup(created);},this::showError);
        }));
    }
    private void showGroup(JSONObject group) {
        if (group == null) return;
        activeGroup = group;
        String groupId = group.optString("id");
        String office = str(group, "my_role");
        LinearLayout body = column();
        if (!office.isEmpty()) body.addView(text("Your office: " + officeLabel(office), 14));
        body.addView(text(group.optString("description"), 16));
        LinearLayout list = column();
        Runnable load = () -> getCached("group_" + groupId, "api/community/posts?groupId=" + encode(groupId), r -> renderPosts(list, r.optJSONArray("posts"), groupId));
        row(body, button("Members", () -> showMembers(group)), button("Schedule class", () -> scheduleClass(group)));
        if (may(group, "post_policy")) row(body, button("+ Group post", () -> composePost(groupId, load)), button("Refresh", load));
        else {
            body.addView(text("Only the group's leaders and officers can post here.", 13));
            body.addView(button("Refresh", load));
        }
        LinearLayout tools = column();
        if (manages(group)) tools.addView(button("Group settings", () -> showSettings(group)));
        if (canModerate(group)) tools.addView(button("Activity log", () -> showAudit(group)));
        boolean ownsPrivate = "PRIVATE".equals(str(group, "group_type")) && owner.equals(group.optString("created_by"));
        if (!office.isEmpty() && !ownsPrivate) tools.addView(button("Leave group", () -> leaveGroup(group)));
        body.addView(tools);
        body.addView(list);
        panel(group.optString("name"), body);
        load.run();
    }
    private void showMembers(JSONObject group) {
        String groupId = group.optString("id");
        boolean lead = manages(group);
        boolean official = isOfficial(group);
        LinearLayout body = column();
        if (lead) body.addView(button("Add a member", () -> chooseMember(member -> {
            JSONObject data = new JSONObject(); postSafe(data, "userId", member.optString("id"));
            post("api/community/groups/" + encode(groupId) + "/members", data, r -> toast("Member added. Reopen the roster to see them."), this::showError);
        })));
        LinearLayout list = column(); body.addView(list); panel("Group members", body);
        get("api/community/groups/" + encode(groupId) + "/members", r -> {
            list.removeAllViews();
            JSONArray rows = r.optJSONArray("members");
            if (rows != null) for (int i = 0; i < rows.length(); i++) {
                JSONObject m = rows.optJSONObject(i); if (m == null) continue;
                String memberId = m.optString("user_id");
                String memberName = m.optString("name");
                boolean isMe = owner.equals(memberId);
                boolean ownerRow = "PRIVATE".equals(str(group, "group_type")) && memberId.equals(group.optString("created_by"));
                LinearLayout card = card(list);
                LinearLayout memberHead = new LinearLayout(activity); memberHead.setGravity(Gravity.CENTER_VERTICAL);
                memberHead.addView(memberAvatar(m.optString("avatar_url"), memberId), new LinearLayout.LayoutParams(dp(44), dp(44)));
                memberHead.addView(text(memberName + " · " + officeLabel(m.optString("role")), 16), new LinearLayout.LayoutParams(0, -2, 1));
                card.addView(memberHead);
                card.addView(button("View profile", () -> showProfile(memberId, memberName)));
                if (!isMe) card.addView(button("Message", () -> showConversation(memberId, memberName)));
                if (!isMe) card.addView(button("Block", () -> blockMember(memberId, memberName)));
                if (lead && official && !isMe) card.addView(button("Change office", () -> chooseOffice(group, memberId, memberName)));
                if (lead && !ownerRow && !isMe) card.addView(button("Remove from group", () -> AppDialogs.builder(activity)
                        .setTitle("Remove " + memberName + "?").setNegativeButton("Keep", null)
                        .setPositiveButton("Remove", (d, w) -> request("DELETE", "api/community/groups/" + encode(groupId) + "/members/" + encode(memberId), null,
                                x -> toast("Member removed. Reopen the roster to refresh."), this::showError))
                        .show()));
            }
        }, this::showError);
    }
    /** Member profile, as design artboard 03. Name, photo and campus show to members; bio, offices and groups, and the friend count show to friends only (approved 2026-12-04). */
    private void showProfile(String memberId, String fallbackName) {
        if (!signedIn()) return;
        LinearLayout body = column();
        LinearLayout content = column();
        body.addView(content);
        AlertDialog dialog = panel(fallbackName, body);
        loadProfile(memberId, fallbackName, dialog, content);
    }
    private void loadProfile(String memberId, String fallbackName, AlertDialog dialog, LinearLayout content) {
        get("api/community/members/" + encode(memberId), r -> {
            JSONObject profile = r.optJSONObject("profile");
            if (profile == null) return;
            content.removeAllViews();
            Runnable reload = () -> loadProfile(memberId, fallbackName, dialog, content);
            String profileName = profile.optString("name", fallbackName);
            String status = profile.optString("friend_status");
            boolean self = "SELF".equals(status);
            String connectionId = profile.isNull("connection_id") ? "" : profile.optString("connection_id");

            LinearLayout head = column();
            head.setGravity(Gravity.CENTER_HORIZONTAL);
            head.addView(memberAvatar(profile.optString("avatar_url"), memberId), new LinearLayout.LayoutParams(dp(88), dp(88)));
            TextView title = text(profileName, 20);
            title.setGravity(Gravity.CENTER);
            head.addView(title);
            String campus = profile.isNull("campus_name") ? "" : profile.optString("campus_name");
            String since = profile.isNull("member_since") ? "" : "member since " + year(profile.optLong("member_since"));
            TextView subtitle = text(joinNonEmpty(" · ", campus, since), 13);
            subtitle.setGravity(Gravity.CENTER);
            head.addView(subtitle);
            content.addView(head);

            if (!self) {
                LinearLayout actions = column();
                actions.addView(button("Message", () -> { dialog.dismiss(); showConversation(memberId, profileName); }));
                if ("FRIEND".equals(status)) {
                    actions.addView(button("Remove friend", () -> AppDialogs.builder(activity)
                            .setTitle("Remove " + profileName + " as a friend?")
                            .setMessage("Neither of you will be told. You will no longer see their bio or friends list.")
                            .setNegativeButton("Keep", null)
                            .setPositiveButton("Remove", (d, w) -> request("DELETE", "api/community/connections/" + encode(connectionId), null,
                                    x -> { toast("Friend removed"); reload.run(); }, this::showError))
                            .show()));
                } else if ("REQUEST_RECEIVED".equals(status)) {
                    row(actions, button("Accept", () -> respondToRequest(connectionId, "ACCEPT", reload)),
                            button("Decline", () -> respondToRequest(connectionId, "REJECT", reload)));
                } else if ("REQUEST_SENT".equals(status)) {
                    actions.addView(button("Withdraw request", () -> request("DELETE", "api/community/connections/" + encode(connectionId), null,
                            x -> { toast("Request withdrawn"); reload.run(); }, this::showError)));
                } else {
                    actions.addView(button("Add friend", () -> {
                        JSONObject value = new JSONObject(); postSafe(value, "peer_id", memberId);
                        post("api/community/connections", value, x -> { toast("Friend request sent"); reload.run(); }, this::showError);
                    }));
                }
                content.addView(actions);
            }

            LinearLayout bioCard = card(content);
            bioCard.addView(text("BIO", 11));
            if (profile.isNull("bio")) bioCard.addView(text("Friends see the bio. Send a friend request to connect.", 14));
            else {
                String bio = profile.optString("bio");
                bioCard.addView(text(bio.isEmpty() ? "No bio yet." : bio, 15));
            }

            if (!profile.isNull("groups")) {
                JSONArray groups = profile.optJSONArray("groups");
                content.addView(text("Offices and groups", 16));
                LinearLayout groupCard = card(content);
                if (groups == null || groups.length() == 0) groupCard.addView(text("Not in any group yet.", 14));
                if (groups != null) for (int i = 0; i < groups.length(); i++) {
                    JSONObject group = groups.optJSONObject(i);
                    if (group != null) groupCard.addView(text(officeLabel(group.optString("role")) + " · " + group.optString("name"), 14));
                }
            } else {
                content.addView(text("Offices and groups are shown to friends only.", 13));
            }

            LinearLayout counts = card(content);
            LinearLayout stats = new LinearLayout(activity);
            stats.setOrientation(LinearLayout.HORIZONTAL);
            stats.addView(stat(countText(profile, "friend_count"), "Friends"), new LinearLayout.LayoutParams(0, -2, 1));
            stats.addView(stat(countText(profile, "group_count"), "Groups"), new LinearLayout.LayoutParams(0, -2, 1));
            stats.addView(stat(String.valueOf(profile.optInt("post_count")), "Posts"), new LinearLayout.LayoutParams(0, -2, 1));
            counts.addView(stats);

            LinearLayout friendsCard = card(content);
            if (profile.isNull("friends")) {
                friendsCard.addView(text("FRIENDS", 11));
                friendsCard.addView(text("Friends are shown to friends only.", 14));
            } else {
                JSONArray friends = profile.optJSONArray("friends");
                int count = friends == null ? 0 : friends.length();
                friendsCard.addView(text("FRIENDS · " + count, 11));
                if (count == 0) friendsCard.addView(text("No friends yet.", 14));
                for (int i = 0; i < Math.min(count, 3); i++) {
                    JSONObject friend = friends.optJSONObject(i);
                    if (friend != null) personRow(friendsCard, friend.optString("id"), friend.optString("name"), friend.optString("avatar_url"));
                }
                if (self) friendsCard.addView(button("See all friends", this::showFriends));
            }

            if (self) {
                LinearLayout privacy = card(content);
                privacy.addView(text("PRIVACY", 11));
                privacy.addView(text("Bio and friends list: friends only. Name and photo: members.", 14));
                content.addView(button("Edit my profile", this::editProfile));
            } else {
                content.addView(button("Block", () -> { dialog.dismiss(); blockMember(memberId, profileName); }));
            }
        }, this::showError);
    }
    private void respondToRequest(String connectionId, String decision, Runnable reload) {
        JSONObject value = new JSONObject(); postSafe(value, "decision", decision);
        post("api/community/connections/" + encode(connectionId) + "/respond", value,
                x -> { toast("ACCEPT".equals(decision) ? "Friend added" : "Request declined"); reload.run(); }, this::showError);
    }
    /** Friends, requests and find, as design artboard 04. */
    private void showFriends() {
        if (!signedIn()) return;
        LinearLayout body = column();
        LinearLayout content = column();
        body.addView(chipRow(new String[]{"Friends", "Requests", "Find"}, new Runnable[]{
                () -> friendsTab(content, "FRIENDS"), () -> friendsTab(content, "REQUESTS"), () -> friendsTab(content, "FIND")}));
        body.addView(content);
        panel("Friends", body);
        friendsTab(content, "FRIENDS");
    }
    private void friendsTab(LinearLayout content, String tab) {
        content.removeAllViews();
        if ("REQUESTS".equals(tab)) {
            get("api/community/connections/pending", r -> {
                content.removeAllViews();
                JSONArray rows = r.optJSONArray("requests");
                int count = rows == null ? 0 : rows.length();
                content.addView(text("Requests · " + count, 18));
                if (count == 0) content.addView(text("No pending requests.", 14));
                for (int i = 0; i < count; i++) {
                    JSONObject request = rows.optJSONObject(i);
                    if (request == null) continue;
                    String requestId = request.optString("id");
                    LinearLayout card = card(content);
                    personRow(card, request.optString("peer_id"), request.optString("peer_name"), request.optString("peer_avatar"));
                    row(card, button("Accept", () -> respondToRequest(requestId, "ACCEPT", () -> friendsTab(content, "REQUESTS"))),
                            button("Decline", () -> respondToRequest(requestId, "REJECT", () -> friendsTab(content, "REQUESTS"))));
                }
            }, this::showError);
        } else if ("FIND".equals(tab)) {
            EditText search = input("Search members by name", false);
            LinearLayout list = column();
            Runnable find = () -> get("api/community/members?search=" + encode(search.getText().toString()), r -> {
                list.removeAllViews();
                JSONArray rows = r.optJSONArray("members");
                if (rows == null || rows.length() == 0) list.addView(text("No members found.", 15));
                if (rows != null) for (int i = 0; i < rows.length(); i++) {
                    JSONObject member = rows.optJSONObject(i);
                    if (member != null) personRow(list, member.optString("id"), member.optString("name"), member.optString("avatar_url"));
                }
            }, this::showError);
            content.addView(search);
            content.addView(button("Search", find));
            content.addView(list);
            find.run();
        } else {
            get("api/community/connections", r -> {
                content.removeAllViews();
                JSONArray rows = r.optJSONArray("connections");
                int total = rows == null ? 0 : rows.length();
                content.addView(text("Friends · " + total, 18));
                EditText search = input("Search by name", false);
                LinearLayout list = column();
                content.addView(search);
                content.addView(list);
                Runnable draw = () -> {
                    list.removeAllViews();
                    String needle = search.getText().toString().trim().toLowerCase();
                    int shown = 0;
                    if (rows != null) for (int i = 0; i < rows.length(); i++) {
                        JSONObject friend = rows.optJSONObject(i);
                        if (friend == null) continue;
                        String friendName = friend.optString("peer_name");
                        if (!needle.isEmpty() && !friendName.toLowerCase().contains(needle)) continue;
                        shown++;
                        personRow(list, friend.optString("peer_id"), friendName, friend.optString("peer_avatar"));
                    }
                    if (shown == 0) list.addView(text(total == 0
                            ? "No friends yet. Find members on the Find tab and send a request."
                            : "No friend matches that name.", 14));
                };
                search.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) { draw.run(); }
                    @Override public void afterTextChanged(android.text.Editable s) { }
                });
                draw.run();
            }, this::showError);
        }
    }
    private void personRow(LinearLayout parent, String userId, String name, String avatarRef) {
        LinearLayout item = new LinearLayout(activity);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.addView(memberAvatar(avatarRef, userId), new LinearLayout.LayoutParams(dp(40), dp(40)));
        item.addView(text(name, 16), new LinearLayout.LayoutParams(0, -2, 1));
        item.setClickable(true);
        item.setContentDescription("Open profile of " + name);
        item.setOnClickListener(v -> showProfile(userId, name));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(4), 0, dp(4));
        parent.addView(item, params);
    }
    private LinearLayout stat(String value, String label) {
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView number = text(value, 18);
        number.setGravity(Gravity.CENTER);
        box.addView(number);
        TextView caption = text(label, 13);
        caption.setGravity(Gravity.CENTER);
        box.addView(caption);
        return box;
    }
    private static String countText(JSONObject profile, String key) {
        return profile.isNull(key) ? "-" : String.valueOf(profile.optInt(key));
    }
    private static String joinNonEmpty(String separator, String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            if (out.length() > 0) out.append(separator);
            out.append(part);
        }
        return out.toString();
    }
    private static String year(long millis) {
        return new java.text.SimpleDateFormat("yyyy", java.util.Locale.getDefault()).format(new java.util.Date(millis));
    }
    private void chooseOffice(JSONObject group, String memberId, String memberName) {
        String[] offices = "FELLOWSHIP".equals(str(group, "group_type")) ? FELLOWSHIP_OFFICES : DEPARTMENT_OFFICES;
        String[] labels = new String[offices.length];
        for (int i = 0; i < offices.length; i++) labels[i] = officeLabel(offices[i]);
        AppDialogs.builder(activity).setTitle("Office for " + memberName).setItems(labels, (d, which) -> {
            JSONObject value = new JSONObject(); postSafe(value, "role", offices[which]);
            request("PUT", "api/community/groups/" + encode(group.optString("id")) + "/members/" + encode(memberId) + "/role", value,
                    r -> toast("Office updated. Reopen the roster to see it."), this::showError);
        }).setNegativeButton("Cancel", null).show();
    }
    private void leaveGroup(JSONObject group) {
        AppDialogs.builder(activity).setTitle("Leave " + group.optString("name") + "?")
                .setNegativeButton("Stay", null)
                .setPositiveButton("Leave", (d, w) -> request("DELETE", "api/community/groups/" + encode(group.optString("id")) + "/members/" + encode(owner), null,
                        r -> { toast("You left the group"); refreshGroupShortcuts(); }, this::showError))
                .show();
    }
    private void blockMember(String memberId, String memberName) {
        AppDialogs.builder(activity).setTitle("Block " + memberName + "?")
                .setMessage("You will no longer see their posts or comments, and they cannot message you.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Block", (d, w) -> {
                    JSONObject value = new JSONObject(); postSafe(value, "userId", memberId);
                    post("api/community/blocks", value, r -> { toast("Blocked"); refresh(); }, this::showError);
                }).show();
    }
    private void showSettings(JSONObject group) {
        String groupId = group.optString("id");
        LinearLayout body = column();
        EditText name = input("Group name", false), description = input("What is this group for?", true);
        name.setText(group.optString("name")); description.setText(group.optString("description"));
        body.addView(name); body.addView(description);
        String[] choices = {"Everyone in the group", "Leaders and officers only"};
        Spinner posting = spinner(choices), commenting = spinner(choices);
        posting.setSelection("ADMINS".equals(str(group, "post_policy")) ? 1 : 0);
        commenting.setSelection("ADMINS".equals(str(group, "comment_policy")) ? 1 : 0);
        body.addView(text("Who can post", 14)); body.addView(posting);
        body.addView(text("Who can comment", 14)); body.addView(commenting);
        AlertDialog dialog = panel("Group settings", body);
        body.addView(button("Save settings", () -> {
            if (!required(name)) return;
            JSONObject value = new JSONObject();
            postSafe(value, "name", name.getText().toString().trim());
            postSafe(value, "description", description.getText().toString().trim());
            postSafe(value, "postPolicy", posting.getSelectedItemPosition() == 1 ? "ADMINS" : "MEMBERS");
            postSafe(value, "commentPolicy", commenting.getSelectedItemPosition() == 1 ? "ADMINS" : "MEMBERS");
            request("PUT", "api/community/groups/" + encode(groupId) + "/settings", value, r -> {
                dialog.dismiss(); toast("Settings saved. Reopen the group to see them.");
            }, this::showError);
        }));
    }
    private void showAudit(JSONObject group) {
        LinearLayout body = column(); LinearLayout list = column();
        body.addView(text("Who changed what in this group. Only leaders and officers can see this log.", 13));
        body.addView(list);
        panel("Activity log", body);
        list.addView(text("Loading…", 14));
        get("api/community/groups/" + encode(group.optString("id")) + "/audit", r -> {
            list.removeAllViews();
            JSONArray rows = r.optJSONArray("entries");
            if (rows == null || rows.length() == 0) list.addView(text("Nothing has been recorded yet.", 14));
            if (rows != null) for (int i = 0; i < rows.length(); i++) {
                JSONObject e = rows.optJSONObject(i); if (e == null) continue;
                String who = str(e, "actor_name").isEmpty() ? "Former member" : str(e, "actor_name");
                String detail = str(e, "detail");
                LinearLayout card = card(list);
                card.addView(text(date(e.optLong("created_at")) + " · " + who, 12));
                card.addView(text(sentence(str(e, "action")) + (detail.isEmpty() ? "" : " · " + detail), 14));
            }
        }, this::showError);
    }
    public void showClasses() {
        if(!signedIn())return;LinearLayout body=column();body.addView(text("Schedule teaching inside a group you own. Members see their group's classes here.",14));
        body.addView(button("Choose a group to schedule",this::showGroups));LinearLayout list=column();body.addView(list);panel("Classes",body);
        getCached("classes","api/community/classes",r->{list.removeAllViews();JSONArray rows=r.optJSONArray("classes");
            if(rows==null||rows.length()==0)list.addView(text("No classes scheduled yet.",16));
            if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject c=rows.optJSONObject(i);if(c==null)continue;LinearLayout card=card(list);
                card.addView(text((c.optBoolean("is_cancelled")?"Cancelled · ":"")+c.optString("title"),20));card.addView(text(c.optString("group_name")+" · "+c.optString("teacher_name")+"\n"+date(c.optLong("starts_at"))+" · "+c.optInt("duration_minutes")+" minutes",14));card.addView(text(c.optString("description"),16));
                if(owner.equals(c.optString("created_by"))&&!c.optBoolean("is_cancelled"))card.addView(button("Cancel class",()->AppDialogs.builder(activity).setTitle("Cancel this class?").setNegativeButton("Keep",null).setPositiveButton("Cancel class",(d,w)->request("DELETE","api/community/classes/"+encode(c.optString("id")),null,x->toast("Class cancelled; reopen Classes to refresh"),this::showError)).show()));
            }});
    }
    private void scheduleClass(JSONObject group) {
        if(!owner.equals(group.optString("created_by"))){alert("Group owner schedules classes","Ask this group's owner to schedule a class, or create your own group.");return;}
        LinearLayout body=column();EditText title=input("Class title",false),description=input("Topic, preparation and resources",true),duration=input("Duration in minutes (5–480)",false);duration.setInputType(InputType.TYPE_CLASS_NUMBER);duration.setText("60");
        body.addView(title);body.addView(description);body.addView(duration);long[] when={System.currentTimeMillis()+3600000};Button date=button("Starts: "+date(when[0]),()->{});date.setOnClickListener(v->chooseDate(when,date));body.addView(date);
        AlertDialog dialog=panel("Schedule · "+group.optString("name"),body);body.addView(button("Schedule class",()->{
            if(!required(title))return;int minutes;try{minutes=Integer.parseInt(duration.getText().toString());}catch(Exception e){duration.setError("Enter minutes");return;}if(minutes<5||minutes>480){duration.setError("Use 5–480 minutes");return;}
            JSONObject data=new JSONObject();postSafe(data,"id",id("class"));postSafe(data,"groupId",group.optString("id"));postSafe(data,"title",title.getText().toString().trim());postSafe(data,"description",description.getText().toString().trim());postSafe(data,"startsAt",when[0]);postSafe(data,"durationMinutes",minutes);
            post("api/community/classes",data,r->{dialog.dismiss();showClasses();},this::showError);
        }));
    }
    public void showConversations() {
        if(!signedIn())return;LinearLayout body=column();body.addView(button("+ New private message",()->chooseMember(m->showConversation(m.optString("id"),m.optString("name")))));
        body.addView(text("Sent means stored on the PC server. Read appears only after the recipient opens the chat.",13));LinearLayout list=column();body.addView(list);panel("Private messages",body);
        getCached("conversations","api/community/conversations",r->{list.removeAllViews();JSONArray rows=r.optJSONArray("conversations");if(rows==null||rows.length()==0)list.addView(text("No conversations yet. Start one with a member.",15));
            if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject c=rows.optJSONObject(i);if(c==null)continue;LinearLayout card=card(list);card.addView(text(c.optString("partner_name")+(c.optInt("unread_count")>0?" · "+c.optInt("unread_count")+" unread":""),18));card.addView(text(c.optString("last_message_content"),15));card.addView(button("Open chat",()->showConversation(c.optString("partner_id"),c.optString("partner_name"))));}
        });
    }
    private interface MemberChoice { void selected(JSONObject member); }
    private void chooseMember(MemberChoice choice) {
        LinearLayout body=column();EditText search=input("Search members by name",false);body.addView(search);LinearLayout list=column();body.addView(list);AlertDialog dialog=panel("Choose a member",body);
        Runnable load=()->get("api/community/members?search="+encode(search.getText().toString()),r->{list.removeAllViews();JSONArray rows=r.optJSONArray("members");if(rows==null||rows.length()==0)list.addView(text("No members found.",15));if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject m=rows.optJSONObject(i);if(m!=null)addMemberChoice(list,m,()->{dialog.dismiss();choice.selected(m);});}},this::showError);
        body.addView(button("Search",load),1);load.run();
    }
    private void addMemberChoice(LinearLayout parent,JSONObject member,Runnable selected) {
        LinearLayout item=new LinearLayout(activity);item.setOrientation(LinearLayout.HORIZONTAL);item.setGravity(Gravity.CENTER_VERTICAL);
        ImageView avatar=memberAvatar(member.optString("avatar_url"),member.optString("id"));
        item.addView(avatar,new LinearLayout.LayoutParams(dp(44),dp(44)));
        TextView name=text(member.optString("name"),16);item.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        item.setFocusable(true);item.setContentDescription("Choose member "+member.optString("name"));item.setOnClickListener(v->selected.run());
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.setMargins(0,dp(4),0,dp(4));parent.addView(item,params);
    }
    private ImageView memberAvatar(String avatarRef,String userId) {
        ImageView image=new ImageView(activity);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setContentDescription("Profile picture for "+userId);
        int drawable=ProfileAvatarHelper.drawableId(activity,ProfileAvatarHelper.numberFor(avatarRef,userId));
        image.setImageResource(drawable!=0?drawable:org.perazimchurch.app.R.drawable.ic_perazim_logo);
        Object tag=userId+"|"+avatarRef;image.setTag(tag);
        if(!avatarRef.startsWith("/uploads/"))return image;
        String token=session().getAuthToken(),base=ApiClient.getBaseUrl(activity).replaceAll("/+$","");
        if(token==null||token.trim().isEmpty())return image;
        images.execute(()->{Bitmap bitmap=null;HttpURLConnection connection=null;try{
            URL url=new URL(base+avatarRef);if(!ApiClient.allowsProtectedTransport(url))return;
            connection=(HttpURLConnection)url.openConnection();connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(8000);connection.setReadTimeout(8000);
            connection.setRequestProperty("Authorization","Bearer "+token.trim());connection.setRequestProperty("Accept","image/*");
            int length=connection.getContentLength();if(connection.getResponseCode()==200&&(length<=0||length<=1024*1024)){try(InputStream stream=connection.getInputStream()){BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=4;bitmap=BitmapFactory.decodeStream(stream,null,options);}}
        }catch(Exception ignored){}finally{if(connection!=null)connection.disconnect();}
            Bitmap loaded=bitmap;if(loaded!=null)activity.runOnUiThread(()->{if(!activity.isFinishing()&&sameScope()&&tag.equals(image.getTag()))image.setImageBitmap(loaded);});
        });
        return image;
    }
    public void showConversation(String partnerId,String name) {
        if(!signedIn())return;LinearLayout body=column();LinearLayout messages=column();body.addView(messages);EditText input=input("Private message",true);body.addView(input);
        String[] photo={""};TextView photoState=text("",13);body.addView(photoState);
        row(body,button("Attach photo",()->pickPhoto(url->{photo[0]=url;photoState.setText("Photo ready to send");})),button("Remove photo",()->{photo[0]="";photoState.setText("");}));
        Runnable load=()->getCached("chat_"+partnerId,"api/community/messages/"+encode(partnerId),r->{messages.removeAllViews();JSONArray rows=r.optJSONArray("messages"),read=new JSONArray();
            if(rows==null||rows.length()==0)messages.addView(text("Say hello. Your conversation is private between you and this member.",15));
            if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject m=rows.optJSONObject(i);if(m==null)continue;boolean mine=owner.equals(m.optString("sender_id"));LinearLayout card=card(messages);card.addView(text(mine?"You":m.optString("sender_name",name),12));card.addView(text(m.optString("content"),17));if(!m.optString("media_url").isEmpty())addPhoto(card,m.optString("media_url"));card.addView(text(date(m.optLong("created_at"))+(mine?" · "+m.optString("delivery_status"):""),12));
                if(!mine&&!"READ".equals(m.optString("delivery_status")))read.put(m.optString("id"));
            }
            // A cached render never acknowledges read; only a successful live fetch may.
        });
        row(body,button("Send",()->{
            if(photo[0].isEmpty()&&!required(input))return;JSONObject value=new JSONObject();postSafe(value,"id",id("msg"));postSafe(value,"receiverId",partnerId);postSafe(value,"content",input.getText().toString().trim());postSafe(value,"mediaUrl",photo[0]);
            saveAndSend("api/community/messages",value,"Message to "+name,r->{input.setText("");photo[0]="";photoState.setText("");load.run();});
        }),button("Refresh",()->{load.run();acknowledgeConversation(partnerId);}));
        panel(name,body);load.run();acknowledgeConversation(partnerId);
    }
    private void acknowledgeConversation(String partnerId) {
        get("api/community/messages/"+encode(partnerId),r->{JSONArray rows=r.optJSONArray("messages"),ids=new JSONArray();if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject m=rows.optJSONObject(i);if(m!=null&&owner.equals(m.optString("receiver_id"))&&!"READ".equals(m.optString("delivery_status")))ids.put(m.optString("id"));}
            if(ids.length()>0){JSONObject data=new JSONObject();postSafe(data,"messageIds",ids);postSafe(data,"status","READ");post("api/community/messages/ack",data,x->{},(c,m)->{});}},(c,m)->{});
    }
    private void showDrafts() {
        if(!signedIn())return;LinearLayout body=column();JSONArray drafts=store.drafts();
        if(drafts.length()==0)body.addView(text("No saved drafts. Posts, comments and messages that could not send will be kept here for this account and server.",16));
        for(int i=0;i<drafts.length();i++){JSONObject draft=drafts.optJSONObject(i);if(draft==null)continue;JSONObject value=draft.optJSONObject("body");if(value==null)continue;LinearLayout card=card(body);card.addView(text(draft.optString("label"),17));card.addView(text(value.optString("content"),16));
            row(card,button("Retry sending",()->saveAndSend(draft.optString("endpoint"),value,draft.optString("label"),r->{toast("Sent successfully");refresh();card.setVisibility(View.GONE);})),button("Delete draft",()->AppDialogs.builder(activity).setTitle("Delete saved draft?").setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->{store.removeDraft(value.optString("id"));card.setVisibility(View.GONE);}).show()));}
        panel("Saved drafts · this account",body);
    }
    public void showNotifications() {
        if(!signedIn())return;LinearLayout body=column();panel("Notifications",body);getCached("notifications","api/community/notifications",r->{body.removeAllViews();JSONArray rows=r.optJSONArray("notifications");
            if(rows==null||rows.length()==0)body.addView(text("You're all caught up.",16));if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject n=rows.optJSONObject(i);if(n==null)continue;LinearLayout card=card(body);card.addView(text((n.optBoolean("is_read")?"":"New · ")+n.optString("title"),18));card.addView(text(n.optString("body"),15));
                if("MESSAGE".equals(n.optString("type")))card.addView(button("Open chat",()->showConversation(n.optString("actor_id"),n.optString("actor_name"))));}
            body.addView(button("Mark all as read",()->post("api/community/notifications/read",new JSONObject(),x->toast("Notifications marked read"),this::showError)));
        });
    }
    private void showChallenge() {
        LinearLayout body=column();panel("Daily Bible challenge",body);getCached("challenge","api/community/challenge/today",r->{body.removeAllViews();JSONObject c=r.optJSONObject("challenge");if(c==null)c=r;
            body.addView(text(c.optString("question","Today's challenge is unavailable. Try again when connected."),20));body.addView(text(c.optString("hint"),14));EditText answer=input("Your answer",false);body.addView(answer);body.addView(button("Check answer",()->{
                if(!signedIn()||!required(answer))return;JSONObject data=new JSONObject();postSafe(data,"answer",answer.getText().toString());post("api/community/challenge/submit",data,x->alert("Daily challenge",x.optString("message")),this::showError);
            }));});
    }
    private void editProfile() {
        if(!signedIn())return;LinearLayout body=column();EditText name=input("Display name",false),bio=input("A little about you",true);
        org.perazimchurch.app.data.local.entity.UserEntity u=session().getCurrentUser();if(u!=null){name.setText(u.getName());bio.setText(u.getBio());}body.addView(name);body.addView(bio);AlertDialog dialog=panel("Community profile",body);
        body.addView(button("Save profile",()->{if(!required(name))return;JSONObject data=new JSONObject();postSafe(data,"name",name.getText().toString().trim());postSafe(data,"bio",bio.getText().toString().trim());
            request("PUT","api/community/profile",data,r->{dialog.dismiss();toast("Profile saved on the server");},this::showError);
        }));
    }
    public void showConnection() {
        LinearLayout body=column();body.addView(text("For a PC-hosted pilot, connect the phone and PC to the same Wi-Fi or hotspot. Enter the PC's address including port 3000. Bluetooth sharing installs the app; it does not connect members to the server.",15));
        EditText address=input("https://your-approved-api-host",false);address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);address.setText(ApiClient.getBaseUrl(activity));body.addView(address);TextView result=text("",14);body.addView(result);AlertDialog dialog=panel("PC connection",body);
        body.addView(button("Test current connection",()->get("api/health",r->result.setText("Current server is healthy. Changing the address requires a separate confirmation below."),(c,m)->result.setText(error(c,m)))));
        body.addView(button("Save server address",()->{
            String value=address.getText().toString().trim();try{java.net.URI uri=new java.net.URI(value);if(!("http".equals(uri.getScheme())||"https".equals(uri.getScheme()))||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null||!(uri.getPath()==null||uri.getPath().isEmpty()||"/".equals(uri.getPath())))throw new IllegalArgumentException();}catch(Exception e){address.setError("Enter a server origin, for example http://192.168.1.10:3000");return;}
            while(value.endsWith("/"))value=value.substring(0,value.length()-1);final String selected=value;if(selected.equals(ApiClient.getBaseUrl(activity))){dialog.dismiss();return;}
            AppDialogs.builder(activity).setTitle("Switch to this server?").setMessage("You will be signed out. Existing local data and drafts are preserved for their original account and server. Sign in again from Profile; accounts belong to each server. Local HTTP is only for your trusted Wi-Fi pilot.").setNegativeButton("Keep current server",null).setPositiveButton("Switch and sign out",(d,w)->{
                session().logout();ApiClient.setBaseUrl(activity,selected);dialog.dismiss();resetScope();refresh();toast("Server changed. Sign in from Profile.");
            }).show();
        }));
    }
    private void pickPhoto(PhotoChoice choice) {
        if(!signedIn())return;
        pendingPhoto=choice;
        Intent intent=new Intent(Intent.ACTION_GET_CONTENT);intent.setType("image/*");intent.addCategory(Intent.CATEGORY_OPENABLE);
        try{activity.startActivityForResult(intent,PICK_PHOTO);}catch(android.content.ActivityNotFoundException e){pendingPhoto=null;alert("Photo picker unavailable","Install or enable a photo picker to attach an image.");}
    }
    public boolean onActivityResult(int requestCode,int resultCode,Intent data) {
        if(requestCode!=PICK_PHOTO)return false;
        PhotoChoice choice=pendingPhoto;pendingPhoto=null;
        if(resultCode!=Activity.RESULT_OK||data==null||data.getData()==null||choice==null||!sameScope())return true;
        Uri uri=data.getData();String expectedOwner=owner,expectedServer=server;
        toast("Preparing photo…");
        images.execute(()->{
            try {
                android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inJustDecodeBounds=true;
                try(java.io.InputStream in=activity.getContentResolver().openInputStream(uri)){android.graphics.BitmapFactory.decodeStream(in,null,options);}
                if(options.outWidth<=0||options.outHeight<=0)throw new java.io.IOException("Choose a readable photo");
                options.inSampleSize=1;while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>1600)options.inSampleSize*=2;options.inJustDecodeBounds=false;
                android.graphics.Bitmap bitmap;try(java.io.InputStream in=activity.getContentResolver().openInputStream(uri)){bitmap=android.graphics.BitmapFactory.decodeStream(in,null,options);}
                if(bitmap==null)throw new java.io.IOException("Choose a readable photo");
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();int quality=85;
                do{bytes.reset();bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,quality,bytes);quality-=10;}while(bytes.size()>1024*1024&&quality>=25);
                bitmap.recycle();if(bytes.size()>1024*1024)throw new java.io.IOException("This photo is too large. Choose a smaller one.");
                JSONObject payload=new JSONObject();payload.put("base64Data",android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP));
                activity.runOnUiThread(()->{if(!expectedOwner.equals(owner)||!expectedServer.equals(server)||!sameScope()||activity.isFinishing())return;
                    post("api/community/media/upload",payload,r->{choice.selected(r.optString("mediaUrl"));toast("Photo attached");},this::showError);});
            }catch(Exception e){activity.runOnUiThread(()->{if(sameScope()&&!activity.isFinishing())alert("Photo not attached","Choose a readable photo under the upload limit, then try again.");});}
        });return true;
    }
    private void addPhoto(LinearLayout target,String url) {
        if(!url.matches("/uploads/att_[a-zA-Z0-9_.-]+"))return;
        android.widget.ImageView view=new android.widget.ImageView(activity);view.setAdjustViewBounds(true);view.setMaxHeight(dp(280));view.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);view.setContentDescription("Community photo");android.graphics.drawable.GradientDrawable photoShape=new android.graphics.drawable.GradientDrawable();photoShape.setCornerRadius(dp(18));photoShape.setColor(0x14FFFFFF);view.setBackground(photoShape);view.setClipToOutline(true);GlassKit.keep(view);LinearLayout.LayoutParams photoLp=new LinearLayout.LayoutParams(-1,dp(200));photoLp.topMargin=dp(10);target.addView(view,photoLp);
        String expectedOwner=owner,expectedServer=server,token=session().getAuthToken();
        images.execute(()->{android.graphics.Bitmap[] loaded={null};java.net.HttpURLConnection connection=null;try{
            java.net.URL photoUrl=new java.net.URL(expectedServer+url);if(!ApiClient.allowsProtectedTransport(photoUrl))return;
            connection=(java.net.HttpURLConnection)photoUrl.openConnection();connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(10000);connection.setReadTimeout(10000);
            if(token!=null&&!token.isEmpty())connection.setRequestProperty("Authorization","Bearer "+token);
            if(connection.getResponseCode()!=200)return;
            try(java.io.InputStream in=connection.getInputStream()){loaded[0]=android.graphics.BitmapFactory.decodeStream(in);}
        }catch(Exception ignored){}finally{if(connection!=null)connection.disconnect();
            // A photo that could not be loaded leaves no empty box behind.
            activity.runOnUiThread(()->{if(!expectedOwner.equals(owner)||!expectedServer.equals(server)||!sameScope()||activity.isFinishing())return;
                if(loaded[0]!=null)view.setImageBitmap(loaded[0]);else if(view.getParent()==target)target.removeView(view);});}});
    }
    private void saveAndSend(String endpoint,JSONObject value,String label,Result after) {
        if(!signedIn()||!sameScope())return;store.saveDraft(endpoint,value,label);
        post(endpoint,value,r->{store.removeDraft(value.optString("id"));after.success(r);},(code,message)->{
            alert("Not sent — draft saved",error(code,message)+"\nYour text is saved in Saved drafts. Retry there after reconnecting; it keeps the same identifier to avoid duplicates.");
        });
    }
    private void getCached(String key,String endpoint,Result result) {
        boolean privateGroup=key.startsWith("group_")||"groups".equals(key)||"classes".equals(key);
        JSONObject cached=privateGroup?new JSONObject():store.cached(key);if(cached.length()>0)result.success(cached);
        get(endpoint,r->{store.cache(key,r);result.success(r);},(c,m)->{
            if(c==401||c==403){store.cache(key,new JSONObject());result.success(new JSONObject());}
            toast(error(c,m)+(cached.length()>0?" · Showing saved copy":""));
        });
    }
    private void get(String endpoint,Result result,Failure failure) { request("GET",endpoint,null,result,failure); }
    private void post(String endpoint,JSONObject body,Result result,Failure failure) { request("POST",endpoint,body,result,failure); }
    private void request(String method,String endpoint,JSONObject body,Result result,Failure failure) {
        if(!sameScope()){feed.removeAllViews();status.setText("Account or server changed. Reopen Community.");return;}
        final String expectedOwner=owner,expectedServer=server;
        ApiClient.ApiCallback callback=new ApiClient.ApiCallback(){
            public void onSuccess(int code,JSONObject response){if(expectedOwner.equals(session().getActiveUserId())&&expectedServer.equals(ApiClient.getBaseUrl(activity))&&!activity.isFinishing())result.success(response);}
            public void onError(int code,String message){if(expectedOwner.equals(session().getActiveUserId())&&expectedServer.equals(ApiClient.getBaseUrl(activity))&&!activity.isFinishing())failure.failure(code,message);}
        };
        String token=session().getAuthToken();
        if("GET".equals(method))ApiClient.get(activity,endpoint,token,callback);
        else if("PUT".equals(method))ApiClient.put(activity,endpoint,body,token,callback);
        else if("DELETE".equals(method))ApiClient.delete(activity,endpoint,token,callback);
        else ApiClient.post(activity,endpoint,body,token,callback);
    }
    private String error(int code,String message) {
        if(code==401)return "Your session has expired or belongs to another server. Sign in again from Profile.";
        if(code==403)return "You don't have access to this space. Ask its owner.";
        if(code<=0)return "The PC server could not be reached.";
        return message==null||message.trim().isEmpty()?"Request failed ("+code+")":message;
    }
    private void showError(int code,String message){alert("Couldn't complete the request",error(code,message));}
    private void alert(String title,String message){AppDialogs.builder(activity).setTitle(title).setMessage(message).setPositiveButton("OK",null).show();}
    private void toast(String message){Toast.makeText(activity,message,Toast.LENGTH_LONG).show();}
    private void chooseDate(long[] target,Button button){Calendar c=Calendar.getInstance();c.setTimeInMillis(target[0]);new DatePickerDialog(activity,(picker,y,m,d)->{
        c.set(y,m,d);new TimePickerDialog(activity,(time,h,min)->{c.set(Calendar.HOUR_OF_DAY,h);c.set(Calendar.MINUTE,min);c.set(Calendar.SECOND,0);target[0]=c.getTimeInMillis();button.setText("Starts: "+date(target[0]));},c.get(Calendar.HOUR_OF_DAY),c.get(Calendar.MINUTE),true).show();
    },c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH)).show();}
    /** One dialog look for both modes: title, panel and Close button use the same tokens; height fits the content. */
    private AlertDialog panel(String title,LinearLayout body){
        body.setPadding(dp(16),dp(12),dp(16),dp(24));
        boolean light=PerazimTheme.isLight();
        TextView head=new TextView(activity);head.setText(title);head.setTextSize(18);head.setTypeface(Typeface.DEFAULT_BOLD);head.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);head.setPadding(dp(20),dp(18),dp(20),dp(6));
        AlertDialog d=AppDialogs.builder(activity).setCustomTitle(head).setView(scroll(body)).setNegativeButton("Close",null).create();
        d.show();
        if(d.getWindow()!=null){
            if(light){android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(PerazimTheme.COLOR_BG_DEEP);g.setCornerRadius(dp(18));g.setStroke(dp(1),PerazimTheme.COLOR_STROKE);d.getWindow().setBackgroundDrawable(g);}
            else d.getWindow().setBackgroundDrawable(PerazimTheme.createDialogGradient(dp(18),dp(1)));
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        android.widget.Button close=d.getButton(AlertDialog.BUTTON_NEGATIVE);
        if(close!=null){close.setAllCaps(false);close.setTextColor(light?0xFF681A7D:PerazimTheme.COLOR_PURPLE_SOFT);}
        return d;
    }
    /** A status line in a rounded glass card, so it matches the other cards on the screen. */
    private LinearLayout infoCard(String message){
        LinearLayout card=GlassKit.card(activity,14,12);
        card.addView(GlassKit.text(activity,message,13,false,GlassKit.body()));
        return card;
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(activity);l.setOrientation(LinearLayout.VERTICAL);l.setBackgroundColor(PerazimTheme.COLOR_BG_DEEP);return l;}
    private ScrollView scroll(LinearLayout body){ScrollView s=new ScrollView(activity);s.setFillViewport(true);s.setBackgroundColor(PerazimTheme.COLOR_BG_DEEP);s.addView(body);return s;}
    private LinearLayout card(LinearLayout parent){LinearLayout c=column();c.setPadding(dp(14),dp(12),dp(14),dp(12));c.setBackground(PerazimTheme.createCardGradient(dp(14),dp(1)));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(8),0,dp(8));parent.addView(c,p);return c;}
    private TextView text(String value,int size){TextView t=new TextView(activity);t.setText(value);t.setTextSize(size);t.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);t.setPadding(0,dp(5),0,dp(7));t.setLineSpacing(dp(2),1.1f);if(size>=19)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    private EditText input(String hint,boolean multiline){EditText e=new EditText(activity);e.setHint(hint);e.setTextColor(PerazimTheme.COLOR_TEXT_PRIMARY);e.setHintTextColor(PerazimTheme.COLOR_TEXT_SECONDARY);e.setTextSize(16);e.setPadding(dp(10),dp(10),dp(10),dp(10));e.setBackgroundColor(PerazimTheme.COLOR_SURFACE_2);e.setInputType(InputType.TYPE_CLASS_TEXT|(multiline?InputType.TYPE_TEXT_FLAG_MULTI_LINE:InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));if(multiline){e.setMinLines(3);e.setGravity(Gravity.TOP);}LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(6),0,dp(6));e.setLayoutParams(p);return e;}
    private Button button(String title,Runnable click){Button b=new Button(activity);b.setText(title);b.setAllCaps(false);b.setTextSize(14);b.setMinHeight(dp(44));b.setMinimumWidth(0);b.setTextColor(Color.WHITE);b.setBackground(PerazimTheme.createActivePillGradient(dp(10)));b.setPadding(dp(10),dp(8),dp(10),dp(8));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(dp(2),dp(5),dp(2),dp(5));b.setLayoutParams(p);b.setOnClickListener(v->click.run());return b;}
    private void row(LinearLayout parent,Button a,Button b){LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.HORIZONTAL);for(Button v:new Button[]{a,b}){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),dp(4),dp(2),dp(4));r.addView(v,p);}parent.addView(r);}
    private Spinner spinner(String[] values){Spinner s=new Spinner(activity);ArrayAdapter<String> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,values);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(adapter);s.setBackgroundTintList(android.content.res.ColorStateList.valueOf(PerazimTheme.COLOR_PURPLE_SOFT));s.setPopupBackgroundDrawable(new android.graphics.drawable.ColorDrawable(PerazimTheme.COLOR_SURFACE_2_SOLID));return s;}
    private boolean required(EditText field){if(field.getText().toString().trim().isEmpty()){field.setError("Please enter some text");return false;}return true;}
    private int dp(int value){return (int)(value*activity.getResources().getDisplayMetrics().density+0.5f);}
    private static String encode(String value){return Uri.encode(value);}
    private static String date(long millis){return millis>0?DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new java.util.Date(millis)):"Time not set";}
    private static String id(String prefix){return prefix+"_"+UUID.randomUUID().toString().replace("-","");}
    private static void postSafe(JSONObject json,String key,Object value){try{json.put(key,value);}catch(Exception error){throw new IllegalArgumentException(error);}}
}
