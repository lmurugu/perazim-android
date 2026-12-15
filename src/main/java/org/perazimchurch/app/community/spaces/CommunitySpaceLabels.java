package org.perazimchurch.app.community.spaces;

import java.util.Locale;

/**
 * Plain-text labels for the Community tab. Pure Java, so they are unit tested.
 * These only describe what the server sent; they never decide who may do what.
 */
public final class CommunitySpaceLabels {
    private CommunitySpaceLabels() { }

    /** "Read by 12 of 40", or empty when the server sent no count. */
    public static String readBy(int readBy, int audience) {
        if (audience <= 0 || readBy < 0) return "";
        return "Read by " + Math.min(readBy, audience) + " of " + audience;
    }

    /** Badge text for an unread count: "", "1" … "99", "99+". */
    public static String unreadBadge(int unread) {
        if (unread <= 0) return "";
        return unread > 99 ? "99+" : String.valueOf(unread);
    }

    /** Role badge shown beside a space or member name. */
    public static String roleBadge(String role) {
        if (role == null) return "";
        switch (role) {
            case "bishop": return "Bishop";
            case "leader": return "Leader";
            case "hod": return "HOD";
            case "member": return "Member";
            default: return "";
        }
    }

    /** Short name for what a member is about to post. */
    public static String kindLabel(String kind) {
        if (kind == null) return "Post";
        switch (kind) {
            case "announcement": return "Announcement";
            case "event": return "Event";
            case "poll": return "Poll";
            default: return "Post";
        }
    }

    /** One letter or two for a department "update" circle. */
    public static String initials(String name) {
        if (name == null) return "?";
        String[] words = name.trim().split("\\s+");
        StringBuilder out = new StringBuilder();
        for (String word : words) {
            if (!word.isEmpty() && out.length() < 2) out.append(word.substring(0, 1).toUpperCase(Locale.ROOT));
        }
        return out.length() == 0 ? "?" : out.toString();
    }

    /** Section headers in the Spaces list, in the order Levi's design gives. */
    public static String sectionTitle(String key) {
        switch (key) {
            case "church": return "CHURCH-WIDE";
            case "leadership": return "LEADERSHIP";
            case "myDepartments": return "MY DEPARTMENTS";
            case "discover": return "DISCOVER";
            default: return "";
        }
    }

    /** Composer line for one target, e.g. "Announcements · needs the Bishop's approval". */
    public static String composerTarget(String spaceName, boolean needsApproval) {
        String name = spaceName == null ? "" : spaceName;
        return needsApproval ? name + " · needs the Bishop's approval" : name;
    }
}
