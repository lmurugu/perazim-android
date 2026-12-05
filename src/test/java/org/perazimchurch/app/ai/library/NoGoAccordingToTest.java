package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The resource-lookup no-go zone declines a named commentary, dictionary or creed as the source. A plain "according to"
 * followed by Scripture must not decline.
 */
public class NoGoAccordingToTest {

    @Test
    public void accordingToScriptureIsNotDeclinedAsAResourceLookup() {
        assertNotResourceLookup("How should a church care for widows, according to Acts 6 and 1 Timothy 5?");
        assertNotResourceLookup("Is church discipline biblical according to Matthew 18?");
        assertNotResourceLookup("Based on 1 Timothy 5, who should a church support?");
    }

    @Test
    public void namedCommentaryDictionaryAndCreedStillDecline() {
        assertResourceLookup("What does Matthew Henry say about church care for widows?");
        assertResourceLookup("Read me the commentary on Acts 6");
        assertResourceLookup("What does the dictionary say about deacons?");
        assertResourceLookup("Does the creed teach baptism by immersion?");
        assertResourceLookup("According to the creed, who is Jesus?");
    }

    @Test
    public void theNiceneCreedIsStillExempt() {
        assertNotResourceLookup("What does the Nicene Creed say about the Holy Spirit?");
    }

    @Test
    public void namedSourceDeclinesSayTheSourceIsUnavailableAndNeverGuess() {
        assertTrue(NoGoZones.isNamedSourceRequest("What does the dictionary say about deacons?"));
        assertTrue(NoGoZones.isNamedSourceRequest("Does the creed teach baptism by immersion?"));
        assertFalse(NoGoZones.isNamedSourceRequest("According to Romans 8:28, what does God work together?"));
        assertFalse(NoGoZones.isNamedSourceRequest("What does the Nicene Creed say about the Holy Spirit?"));
        NoGoZones.Zone zone = NoGoZones.match("What does the dictionary say about deacons?");
        assertNotNull(zone);
        assertEquals("resource-lookup", zone.id);
        assertTrue(zone.decline, zone.decline.contains("not available in this app right now"));
        assertTrue(zone.decline, zone.decline.contains("I won't guess"));
        assertTrue(zone.decline, zone.decline.contains("trusted church leader"));
        assertTrue(zone.decline, zone.decline.contains("pastor"));
    }

    private static void assertResourceLookup(String question) {
        NoGoZones.Zone zone = NoGoZones.match(question);
        assertNotNull("expected a decline for: " + question, zone);
        assertEquals(question, "resource-lookup", zone.id);
    }

    private static void assertNotResourceLookup(String question) {
        NoGoZones.Zone zone = NoGoZones.match(question);
        assertTrue(question + " matched " + (zone == null ? "no zone" : zone.id),
                zone == null || !"resource-lookup".equals(zone.id));
    }
}
