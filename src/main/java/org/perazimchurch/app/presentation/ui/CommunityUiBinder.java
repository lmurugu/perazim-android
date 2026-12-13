package org.perazimchurch.app.presentation.ui;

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
import java.text.DateFormat;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Calendar;
import java.util.UUID;

/**
 * Community tab: Feed, Spaces and Messages, backed by the church API.
 * Cache and drafts never imply delivery. Every permission is decided by the server.
 */
public final class CommunityUiBinder {
    private final Activity activity;
    private final Runnable openPrayer;
    private final LinearLayout content;
    private final LinearLayout feed;
    private final TextView status;
    private final LinearLayout feedSection, spacesSection, messagesSection, messagesHolder, pinnedHolder, circlesHolder;
    private final TextView[] segments = new TextView[3];
    private TextView compose;
    private int currentSection = 0;
    private String churchRole = "member";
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
        feedSection = column(); spacesSection = column(); messagesSection = column(); messagesHolder = column(); pinnedHolder = column();
        circlesHolder = new LinearLayout(activity); circlesHolder.setOrientation(LinearLayout.HORIZONTAL);
        status.setTextColor(CommunityPalette.MUTED);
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
    public View bind() {
        content.setPadding(dp(16), dp(20), dp(16), dp(96));
        content.addView(text("Community", 26));
        TextView subtitle = text("Faith grows when we share life together.", 14);
        subtitle.setTextColor(CommunityPalette.MUTED);
        content.addView(subtitle);
        content.addView(segmentedControl());

        // Feed: pinned Bishop broadcast, department circles, member posts.
        feedSection.addView(pinnedHolder);
        HorizontalScrollView circlesScroll = new HorizontalScrollView(activity);
        circlesScroll.setHorizontalScrollBarEnabled(false);
        circlesScroll.addView(circlesHolder);
        feedSection.addView(circlesScroll);
        Spinner filters = spinner(new String[]{"All posts", "Testimonies and general", "Prayer requests", "Praise", "Events"});
        filters.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> p, View v, int n, long id) {
                String next = new String[]{"ALL", "GENERAL", "PRAYER", "PRAISE", "EVENT"}[n];
                if (!next.equals(filter)) { filter = next; refreshFeed(); }
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        feedSection.addView(filters); feedSection.addView(status); feedSection.addView(feed);
        feedSection.addView(sectionLabel("MORE"));
        row(feedSection, quietButton("Prayer wall", openPrayer), quietButton("Bible games", () ->
                org.perazimchurch.app.presentation.ui.games.GamesHubDialog.show(activity)));
        row(feedSection, quietButton("Classes", this::showClasses), quietButton("Notifications", this::showNotifications));
        row(feedSection, quietButton("Saved drafts", this::showDrafts), quietButton("Daily challenge", this::showChallenge));
        row(feedSection, quietButton("My profile", this::editProfile), quietButton("PC connection", this::showConnection));

        // Spaces and Messages are filled when opened.
        messagesSection.addView(messagesHolder);
        content.addView(feedSection); content.addView(spacesSection); content.addView(messagesSection);

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(CommunityPalette.BACKGROUND);
        root.addView(scroll(content), new FrameLayout.LayoutParams(-1, -1));
        compose = new TextView(activity);
        compose.setText("+");
        compose.setTextSize(30);
        compose.setTextColor(Color.WHITE);
        compose.setGravity(Gravity.CENTER);
        compose.setIncludeFontPadding(false);
        compose.setBackground(CommunityPalette.circle(CommunityPalette.ORANGE, 0, 0));
        compose.setElevation(dp(6));
        compose.setContentDescription("Compose");
        compose.setOnClickListener(v -> showComposeChooser());
        FrameLayout.LayoutParams fab = new FrameLayout.LayoutParams(dp(58), dp(58), Gravity.BOTTOM | Gravity.END);
        fab.setMargins(0, 0, dp(20), dp(20));
        root.addView(compose, fab);
        showSection(SECTION_FEED);
        return root;
    }

    private static final int SECTION_FEED = 0, SECTION_SPACES = 1, SECTION_MESSAGES = 2;
    private LinearLayout segmentedControl() {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bar.setBackground(CommunityPalette.rounded(CommunityPalette.PURPLE_TINT, dp(22), 0, 0));
        String[] labels = {"Feed", "Spaces", "Messages"};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView tab = new TextView(activity);
            tab.setText(labels[i]);
            tab.setTextSize(15);
            tab.setGravity(Gravity.CENTER);
            tab.setMinHeight(dp(44));
            tab.setTypeface(Typeface.DEFAULT_BOLD);
            tab.setOnClickListener(v -> showSection(index));
            segments[i] = tab;
            bar.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(8), 0, dp(12));
        bar.setLayoutParams(params);
        return bar;
    }
    private void showSection(int section) {
        currentSection = section;
        for (int i = 0; i < segments.length; i++) {
            boolean active = i == section;
            segments[i].setTextColor(active ? Color.WHITE : CommunityPalette.PURPLE);
            segments[i].setBackground(active ? CommunityPalette.rounded(CommunityPalette.PURPLE, dp(20), 0, 0) : null);
            segments[i].setSelected(active);
        }
        feedSection.setVisibility(section == SECTION_FEED ? View.VISIBLE : View.GONE);
        spacesSection.setVisibility(section == SECTION_SPACES ? View.VISIBLE : View.GONE);
        messagesSection.setVisibility(section == SECTION_MESSAGES ? View.VISIBLE : View.GONE);
        if (compose != null) compose.setVisibility(section == SECTION_FEED ? View.VISIBLE : View.GONE);
        refresh();
    }
    public void refresh() {
        if (!sameScope()) { resetScope(); feed.removeAllViews(); pinnedHolder.removeAllViews(); circlesHolder.removeAllViews(); }
        if (currentSection == SECTION_SPACES) loadSpaces();
        else if (currentSection == SECTION_MESSAGES) renderMessages();
        else { refreshFeed(); loadPinned(); loadSpaces(); }
    }
    private void refreshFeed() {
        String key = "feed_" + filter;
        renderPosts(feed, store.cached(key).optJSONArray("posts"), null);
        status.setText("Refreshing… Saved drafts remain on this phone until sent.");
        get("api/community/posts?limit=30&type=" + filter, response -> {
            store.cache(key, response); renderPosts(feed, response.optJSONArray("posts"), null);
            status.setText(session().isGuest() ? "Public posts · Sign in from Profile to join in" : "Connected · " + store.drafts().length() + " saved drafts");
        }, (code, message) -> status.setText(error(code, message) + "\nShowing saved posts."));
    }
    private void renderPosts(LinearLayout target, JSONArray posts, String groupId) {
        target.removeAllViews();
        if (posts == null || posts.length() == 0) { target.addView(text("No discussions here yet. Share a thought, prayer, or praise.", 15)); return; }
        for (int i = 0; i < posts.length(); i++) {
            JSONObject post = posts.optJSONObject(i); if (post == null) continue;
            LinearLayout card = card(target);
            card.addView(text((post.optBoolean("is_pinned") ? "Pinned · " : "") + post.optString("type", "GENERAL") + " · " + post.optString("author_name") + "\n" + date(post.optLong("created_at")), 12));
            card.addView(text(post.optString("title"), 19));
            card.addView(text(post.optString("content"), 16));
            if (!post.optString("media_url").isEmpty()) addPhoto(card, post.optString("media_url"));
            if (post.optBoolean("is_answered")) card.addView(text("Prayer answered", 14));
            if ("EVENT".equals(post.optString("type"))) card.addView(text(date(post.optLong("event_date")) + "\n" + post.optString("event_location"), 14));
            row(card, button((post.optBoolean("user_has_amened") ? "Amen ✓ " : "Amen ") + post.optInt("amen_count"), () -> {
                if (!signedIn()) return;
                post("api/community/posts/" + encode(post.optString("id")) + "/amen", new JSONObject(), r -> {
                    postSafe(post, "amen_count", r.optInt("amenCount")); postSafe(post, "user_has_amened", true);
                    renderPosts(target, posts, groupId);
                }, this::showError);
            }), button("Comments · " + post.optInt("comment_count"), () -> showPost(post, groupId)));
        }
    }
    private void showPost(JSONObject post, String groupId) {
        LinearLayout body = column();
        body.addView(text(post.optString("title"), 21)); body.addView(text(post.optString("content"), 16));
        if (!post.optString("media_url").isEmpty()) addPhoto(body,post.optString("media_url"));
        if (owner.equals(post.optString("author_id"))) {
            row(body, button("Edit", () -> editPost(post)), button("Delete", () -> new AlertDialog.Builder(activity)
                    .setTitle("Delete this post?").setMessage("Comments and reactions will also be removed.")
                    .setNegativeButton("Keep", null).setPositiveButton("Delete", (d,w) -> request("DELETE", "api/community/posts/" + encode(post.optString("id")), null,
                            r -> { toast("Post deleted"); refresh(); }, this::showError)).show()));
            if ("PRAYER".equals(post.optString("type")) && !post.optBoolean("is_answered")) body.addView(button("Mark prayer answered", () -> {
                JSONObject value = new JSONObject(); postSafe(value, "isAnswered", true);
                request("PUT", "api/community/posts/" + encode(post.optString("id")), value, r -> { toast("Prayer marked answered"); refresh(); }, this::showError);
            }));
        }
        if ("EVENT".equals(post.optString("type"))) {
            body.addView(text("When: " + date(post.optLong("event_date")) + "\nWhere: " + post.optString("event_location"), 15));
            row(body, button("I'm attending", () -> rsvp(post, "ATTENDING")), button("Can't attend", () -> rsvp(post, "DECLINED")));
        }
        LinearLayout comments = column(); body.addView(comments);
        EditText input = input("Write a thoughtful comment", true); body.addView(input);
        Button send = button("Send comment", () -> {
            if (!signedIn() || !required(input)) return;
            JSONObject value = new JSONObject(); postSafe(value, "id", id("comm")); postSafe(value, "content", input.getText().toString().trim());
            saveAndSend("api/community/posts/" + encode(post.optString("id")) + "/comments", value, "Comment: " + post.optString("title"), r -> {
                input.setText(""); loadComments(comments, post.optString("id")); refresh();
            });
        }); body.addView(send);
        panel("Discussion", body); loadComments(comments, post.optString("id"));
    }
    private void loadComments(LinearLayout target, String postId) {
        target.removeAllViews(); target.addView(text("Loading comments…", 14));
        get("api/community/posts/" + encode(postId) + "/comments", r -> {
            target.removeAllViews(); JSONArray rows = r.optJSONArray("comments");
            if (rows == null || rows.length() == 0) target.addView(text("Start the conversation.", 14));
            if (rows != null) for (int i=0;i<rows.length();i++) { JSONObject c=rows.optJSONObject(i); if(c!=null) {
                LinearLayout card=card(target);card.addView(text(c.optString("author_name") + " · " + date(c.optLong("created_at")),12));card.addView(text(c.optString("content"),16));
            }}
        }, (c,m)->{target.removeAllViews();target.addView(text(error(c,m),14));});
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
            circlesHolder.removeAllViews(); spacesSection.removeAllViews();
            spacesSection.addView(text("Sign in from Profile to see church announcements and your departments.", 15));
            return;
        }
        JSONObject cached = store.cached("spaces_list");
        if (cached.length() > 0) renderSpaces(cached);
        get("api/community/spaces", r -> { store.cache("spaces_list", r); renderSpaces(r); }, (code, message) -> {
            if (code == 401 || code == 403) { store.cache("spaces_list", new JSONObject()); renderSpaces(new JSONObject()); }
            else if (currentSection == SECTION_SPACES) toast(error(code, message) + (cached.length() > 0 ? " · Showing saved list" : ""));
        });
    }
    private void renderSpaces(JSONObject response) {
        churchRole = response.optString("churchRole", "member");
        JSONObject sections = response.optJSONObject("sections");
        renderCircles(sections == null ? null : sections.optJSONArray("myDepartments"));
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
            circle.setGravity(Gravity.CENTER); circle.setTextColor(CommunityPalette.PURPLE);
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
        chip.setText(value); chip.setTextSize(12); chip.setTextColor(CommunityPalette.PURPLE); chip.setTypeface(Typeface.DEFAULT_BOLD);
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
                    tabs[j].setTextColor(j == index ? CommunityPalette.PURPLE : CommunityPalette.MUTED);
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
            row(header, mute, quietButton("Leave department", () -> new AlertDialog.Builder(activity)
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
        meta.setTextColor(high ? CommunityPalette.PURPLE : CommunityPalette.MUTED);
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
            card.addView(quietButton("Remove", () -> new AlertDialog.Builder(activity).setTitle("Remove this post?")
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
                new AlertDialog.Builder(activity).setTitle("Remove this message?").setNegativeButton("Keep", null)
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
            info.setTextColor(CommunityPalette.PURPLE); body.addView(info);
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

    // Messages: groups and one-to-one chats, plus a QR scan to connect with a member.
    private void renderMessages() {
        messagesHolder.removeAllViews();
        if (session().isGuest()) { messagesHolder.addView(text("Sign in from Profile to message members and join groups.", 15)); return; }
        row(messagesHolder, button("Scan QR to connect", () -> QrConnectionDialog.show(activity)), quietButton("+ New message", () ->
                chooseMember(m -> showConversation(m.optString("id"), m.optString("name")))));
        messagesHolder.addView(sectionLabel("GROUPS"));
        LinearLayout groups = column(); messagesHolder.addView(groups);
        messagesHolder.addView(quietButton("+ Create a group", this::createGroup));
        messagesHolder.addView(sectionLabel("CHATS"));
        LinearLayout chats = column(); messagesHolder.addView(chats);
        getCached("groups", "api/community/groups", r -> {
            groups.removeAllViews(); JSONArray rows = r.optJSONArray("groups");
            if (rows == null || rows.length() == 0) groups.addView(text("No groups yet.", 15));
            if (rows != null) for (int i = 0; i < rows.length(); i++) {
                JSONObject g = rows.optJSONObject(i); if (g == null) continue;
                LinearLayout card = card(groups); card.addView(text(g.optString("name"), 17));
                TextView count = text(g.optInt("member_count") + " members", 13); count.setTextColor(CommunityPalette.MUTED); card.addView(count);
                card.setOnClickListener(v -> showGroup(g)); card.setContentDescription("Open group " + g.optString("name"));
            }
        });
        getCached("conversations", "api/community/conversations", r -> {
            chats.removeAllViews(); JSONArray rows = r.optJSONArray("conversations");
            if (rows == null || rows.length() == 0) chats.addView(text("No conversations yet.", 15));
            if (rows != null) for (int i = 0; i < rows.length(); i++) {
                JSONObject c = rows.optJSONObject(i); if (c == null) continue;
                LinearLayout card = card(chats);
                LinearLayout head = new LinearLayout(activity); head.setGravity(Gravity.CENTER_VERTICAL);
                head.addView(text(c.optString("partner_name"), 17), new LinearLayout.LayoutParams(0, -2, 1));
                String unread = CommunitySpaceLabels.unreadBadge(c.optInt("unread_count"));
                if (!unread.isEmpty()) head.addView(badge(unread));
                card.addView(head);
                TextView last = text(c.optString("last_message_content"), 14); last.setTextColor(CommunityPalette.MUTED); last.setMaxLines(2); card.addView(last);
                card.setOnClickListener(v -> showConversation(c.optString("partner_id"), c.optString("partner_name")));
                card.setContentDescription("Open chat with " + c.optString("partner_name"));
            }
        });
    }

    public void showGroups() {
        if(!signedIn())return;LinearLayout body=column();body.addView(text("Private spaces for study, fellowship, and ministry. The owner adds members.",14));
        body.addView(button("+ Create a group",this::createGroup));LinearLayout list=column();body.addView(list);panel("My groups",body);
        getCached("groups","api/community/groups",r->{list.removeAllViews();JSONArray rows=r.optJSONArray("groups");
            if(rows==null||rows.length()==0)list.addView(text("No groups yet. Create one, or ask a group owner to add you.",15));
            if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject g=rows.optJSONObject(i);if(g!=null){LinearLayout card=card(list);card.addView(text(g.optString("name"),19));card.addView(text(g.optString("description"),14));card.addView(button("Open · "+g.optInt("member_count")+" members",()->showGroup(g)));}}
        });
    }
    private void createGroup() {
        LinearLayout body=column();EditText name=input("Group name",false),description=input("What is this group for?",true);body.addView(name);body.addView(description);
        AlertDialog dialog=panel("Create a private group",body);body.addView(button("Create group",()->{
            if(!required(name))return;JSONObject data=new JSONObject();postSafe(data,"id",id("group"));postSafe(data,"name",name.getText().toString().trim());postSafe(data,"description",description.getText().toString().trim());
            post("api/community/groups",data,r->{dialog.dismiss();showGroup(r.optJSONObject("group"));},this::showError);
        }));
    }
    private void showGroup(JSONObject group) {
        if(group==null)return;String groupId=group.optString("id");LinearLayout body=column();body.addView(text(group.optString("description"),16));
        row(body,button("Members",()->showMembers(group)),button("Schedule class",()->scheduleClass(group)));
        LinearLayout list=column();Runnable load=()->getCached("group_"+groupId,"api/community/posts?groupId="+encode(groupId),r->renderPosts(list,r.optJSONArray("posts"),groupId));
        row(body,button("+ Group post",()->composePost(groupId,load)),button("Refresh",load));body.addView(list);panel(group.optString("name"),body);load.run();
    }
    private void showMembers(JSONObject group) {
        String groupId=group.optString("id");LinearLayout body=column();boolean isOwner=owner.equals(group.optString("created_by"));
        if(isOwner)body.addView(button("Add a member",()->chooseMember(member->{JSONObject data=new JSONObject();postSafe(data,"userId",member.optString("id"));post("api/community/groups/"+encode(groupId)+"/members",data,r->toast("Member added"),this::showError);})));
        LinearLayout list=column();body.addView(list);panel("Group members",body);
        get("api/community/groups/"+encode(groupId)+"/members",r->{list.removeAllViews();JSONArray rows=r.optJSONArray("members");if(rows!=null)for(int i=0;i<rows.length();i++){
            JSONObject m=rows.optJSONObject(i);if(m==null)continue;LinearLayout card=card(list);
            LinearLayout memberHead=new LinearLayout(activity);memberHead.setGravity(Gravity.CENTER_VERTICAL);
            ImageView avatar=memberAvatar(m.optString("avatar_url"),m.optString("user_id"));
            memberHead.addView(avatar,new LinearLayout.LayoutParams(dp(44),dp(44)));
            TextView memberName=text(m.optString("name")+" · "+m.optString("role"),16);memberHead.addView(memberName,new LinearLayout.LayoutParams(0,-2,1));
            card.addView(memberHead);
            if(!this.owner.equals(m.optString("user_id")))card.addView(button("Message",()->showConversation(m.optString("user_id"),m.optString("name"))));
            if(isOwner&&!group.optString("created_by").equals(m.optString("user_id")))card.addView(button("Remove from group",()->new AlertDialog.Builder(activity).setTitle("Remove "+m.optString("name")+"?").setNegativeButton("Keep",null).setPositiveButton("Remove",(d,w)->request("DELETE","api/community/groups/"+encode(groupId)+"/members/"+encode(m.optString("user_id")),null,x->toast("Member removed; reopen roster to refresh"),this::showError)).show()));
        }},this::showError);
    }
    public void showClasses() {
        if(!signedIn())return;LinearLayout body=column();body.addView(text("Schedule teaching inside a group you own. Members see their group's classes here.",14));
        body.addView(button("Choose a group to schedule",this::showGroups));LinearLayout list=column();body.addView(list);panel("Classes",body);
        getCached("classes","api/community/classes",r->{list.removeAllViews();JSONArray rows=r.optJSONArray("classes");
            if(rows==null||rows.length()==0)list.addView(text("No classes scheduled yet.",16));
            if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject c=rows.optJSONObject(i);if(c==null)continue;LinearLayout card=card(list);
                card.addView(text((c.optBoolean("is_cancelled")?"Cancelled · ":"")+c.optString("title"),20));card.addView(text(c.optString("group_name")+" · "+c.optString("teacher_name")+"\n"+date(c.optLong("starts_at"))+" · "+c.optInt("duration_minutes")+" minutes",14));card.addView(text(c.optString("description"),16));
                if(!c.optBoolean("is_cancelled"))card.addView(button("Join video classroom", () -> org.perazimchurch.app.ClassroomCallActivity.open(activity,c.optString("id"),c.optString("title"))));
                if(owner.equals(c.optString("created_by"))&&!c.optBoolean("is_cancelled"))card.addView(button("Cancel class",()->new AlertDialog.Builder(activity).setTitle("Cancel this class?").setNegativeButton("Keep",null).setPositiveButton("Cancel class",(d,w)->request("DELETE","api/community/classes/"+encode(c.optString("id")),null,x->toast("Class cancelled; reopen Classes to refresh"),this::showError)).show()));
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
            row(card,button("Retry sending",()->saveAndSend(draft.optString("endpoint"),value,draft.optString("label"),r->{toast("Sent successfully");refresh();card.setVisibility(View.GONE);})),button("Delete draft",()->new AlertDialog.Builder(activity).setTitle("Delete saved draft?").setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->{store.removeDraft(value.optString("id"));card.setVisibility(View.GONE);}).show()));}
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
            new AlertDialog.Builder(activity).setTitle("Switch to this server?").setMessage("You will be signed out. Existing local data and drafts are preserved for their original account and server. Sign in again from Profile; accounts belong to each server. Local HTTP is only for your trusted Wi-Fi pilot.").setNegativeButton("Keep current server",null).setPositiveButton("Switch and sign out",(d,w)->{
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
        android.widget.ImageView view=new android.widget.ImageView(activity);view.setAdjustViewBounds(true);view.setMaxHeight(dp(280));view.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);view.setContentDescription("Community photo");target.addView(view,new LinearLayout.LayoutParams(-1,dp(220)));
        String expectedOwner=owner,expectedServer=server,token=session().getAuthToken();
        images.execute(()->{java.net.HttpURLConnection connection=null;try{
            java.net.URL photoUrl=new java.net.URL(expectedServer+url);if(!ApiClient.allowsProtectedTransport(photoUrl))return;
            connection=(java.net.HttpURLConnection)photoUrl.openConnection();connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(10000);connection.setReadTimeout(10000);
            if(token!=null&&!token.isEmpty())connection.setRequestProperty("Authorization","Bearer "+token);
            if(connection.getResponseCode()!=200)return;
            android.graphics.Bitmap bitmap;try(java.io.InputStream in=connection.getInputStream()){bitmap=android.graphics.BitmapFactory.decodeStream(in);}
            activity.runOnUiThread(()->{if(expectedOwner.equals(owner)&&expectedServer.equals(server)&&sameScope()&&!activity.isFinishing())view.setImageBitmap(bitmap);});
        }catch(Exception ignored){}finally{if(connection!=null)connection.disconnect();}});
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
        if(code==403)return message!=null&&!message.trim().isEmpty()?message:"You don't have access to this space.";
        if(code<=0)return "The PC server could not be reached.";
        return message==null||message.trim().isEmpty()?"Request failed ("+code+")":message;
    }
    private void showError(int code,String message){alert("Couldn't complete the request",error(code,message));}
    private void alert(String title,String message){new AlertDialog.Builder(activity).setTitle(title).setMessage(message).setPositiveButton("OK",null).show();}
    private void toast(String message){Toast.makeText(activity,message,Toast.LENGTH_LONG).show();}
    private void chooseDate(long[] target,Button button){Calendar c=Calendar.getInstance();c.setTimeInMillis(target[0]);new DatePickerDialog(activity,(picker,y,m,d)->{
        c.set(y,m,d);new TimePickerDialog(activity,(time,h,min)->{c.set(Calendar.HOUR_OF_DAY,h);c.set(Calendar.MINUTE,min);c.set(Calendar.SECOND,0);target[0]=c.getTimeInMillis();button.setText("Starts: "+date(target[0]));},c.get(Calendar.HOUR_OF_DAY),c.get(Calendar.MINUTE),true).show();
    },c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH)).show();}
    private AlertDialog panel(String title,LinearLayout body){body.setPadding(dp(16),dp(12),dp(16),dp(24));AlertDialog d=new AlertDialog.Builder(activity).setTitle(title).setView(scroll(body)).setNegativeButton("Close",null).create();d.show();if(d.getWindow()!=null){d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(CommunityPalette.BACKGROUND));d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,(int)(activity.getResources().getDisplayMetrics().heightPixels*0.90));d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}return d;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(activity);l.setOrientation(LinearLayout.VERTICAL);l.setBackgroundColor(Color.TRANSPARENT);return l;}
    private ScrollView scroll(LinearLayout body){ScrollView s=new ScrollView(activity);s.setFillViewport(true);s.setBackgroundColor(CommunityPalette.BACKGROUND);s.addView(body);return s;}
    private LinearLayout card(LinearLayout parent){LinearLayout c=column();c.setPadding(dp(14),dp(12),dp(14),dp(12));c.setBackground(CommunityPalette.rounded(CommunityPalette.CARD,dp(18),CommunityPalette.STROKE,dp(1)));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(8),0,dp(8));parent.addView(c,p);return c;}
    private TextView text(String value,int size){TextView t=new TextView(activity);t.setText(value);t.setTextSize(size);t.setTextColor(CommunityPalette.TEXT);t.setPadding(0,dp(5),0,dp(7));t.setLineSpacing(dp(2),1.1f);if(size>=19)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    private EditText input(String hint,boolean multiline){EditText e=new EditText(activity);e.setHint(hint);e.setTextColor(CommunityPalette.TEXT);e.setHintTextColor(CommunityPalette.MUTED);e.setTextSize(16);e.setPadding(dp(10),dp(10),dp(10),dp(10));e.setBackground(CommunityPalette.rounded(CommunityPalette.CARD,dp(14),CommunityPalette.STROKE,dp(1)));e.setInputType(InputType.TYPE_CLASS_TEXT|(multiline?InputType.TYPE_TEXT_FLAG_MULTI_LINE:InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));if(multiline){e.setMinLines(3);e.setGravity(Gravity.TOP);}LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(6),0,dp(6));e.setLayoutParams(p);return e;}
    private Button button(String title,Runnable click){Button b=new Button(activity);b.setText(title);b.setAllCaps(false);b.setTextSize(14);b.setMinHeight(dp(44));b.setMinimumWidth(0);b.setTextColor(Color.WHITE);b.setBackground(CommunityPalette.rounded(CommunityPalette.ORANGE,dp(20),0,0));b.setPadding(dp(10),dp(8),dp(10),dp(8));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(dp(2),dp(5),dp(2),dp(5));b.setLayoutParams(p);b.setOnClickListener(v->click.run());return b;}
    private Button quietButton(String title,Runnable click){Button b=button(title,click);b.setTextColor(CommunityPalette.PURPLE);b.setBackground(CommunityPalette.rounded(CommunityPalette.PURPLE_TINT,dp(20),0,0));return b;}
    private void row(LinearLayout parent,Button a,Button b){LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.HORIZONTAL);for(Button v:new Button[]{a,b}){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),dp(4),dp(2),dp(4));r.addView(v,p);}parent.addView(r);}
    private Spinner spinner(String[] values){Spinner s=new Spinner(activity);ArrayAdapter<String> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,values);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(adapter);s.setBackgroundTintList(android.content.res.ColorStateList.valueOf(CommunityPalette.PURPLE));s.setPopupBackgroundDrawable(new android.graphics.drawable.ColorDrawable(CommunityPalette.CARD));return s;}
    private boolean required(EditText field){if(field.getText().toString().trim().isEmpty()){field.setError("Please enter some text");return false;}return true;}
    private int dp(int value){return (int)(value*activity.getResources().getDisplayMetrics().density+0.5f);}
    private static String encode(String value){return Uri.encode(value);}
    private static String date(long millis){return millis>0?DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new java.util.Date(millis)):"Time not set";}
    private static String id(String prefix){return prefix+"_"+UUID.randomUUID().toString().replace("-","");}
    private static void postSafe(JSONObject json,String key,Object value){try{json.put(key,value);}catch(Exception error){throw new IllegalArgumentException(error);}}
}
