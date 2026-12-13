package org.perazimchurch.app.community.spaces;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CommunitySpaceLabelsTest {
    @Test public void readByShowsConfirmedReadsOutOfAudience() {
        assertEquals("Read by 12 of 40", CommunitySpaceLabels.readBy(12, 40));
        assertEquals("Read by 40 of 40", CommunitySpaceLabels.readBy(55, 40));
        assertEquals("", CommunitySpaceLabels.readBy(3, 0));
    }

    @Test public void unreadBadgeCapsAtNinetyNine() {
        assertEquals("", CommunitySpaceLabels.unreadBadge(0));
        assertEquals("7", CommunitySpaceLabels.unreadBadge(7));
        assertEquals("99+", CommunitySpaceLabels.unreadBadge(140));
    }

    @Test public void roleBadgesIgnoreUnknownRoles() {
        assertEquals("HOD", CommunitySpaceLabels.roleBadge("hod"));
        assertEquals("Bishop", CommunitySpaceLabels.roleBadge("bishop"));
        assertEquals("", CommunitySpaceLabels.roleBadge("ADMIN"));
        assertEquals("", CommunitySpaceLabels.roleBadge(null));
    }

    @Test public void initialsForDepartmentCircles() {
        assertEquals("SS", CommunitySpaceLabels.initials("Sunday School"));
        assertEquals("C", CommunitySpaceLabels.initials("Choir"));
        assertEquals("?", CommunitySpaceLabels.initials("  "));
    }

    @Test public void sectionsAndComposerTargets() {
        assertEquals("MY DEPARTMENTS", CommunitySpaceLabels.sectionTitle("myDepartments"));
        assertEquals("Announcements · needs the Bishop's approval", CommunitySpaceLabels.composerTarget("Announcements", true));
        assertEquals("Choir", CommunitySpaceLabels.composerTarget("Choir", false));
        assertEquals("Event", CommunitySpaceLabels.kindLabel("event"));
    }
}
