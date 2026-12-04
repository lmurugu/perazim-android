package org.perazimchurch.app.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

/**
 * Negation scope (2 Dec, dev-only fix): a negator scopes only over its own clause. An affirmed risk in a separate clause still
 * counts, and a weapon, intoxication and self word combine only when they come from one clause.
 */
public class NegationScopeRouteTest {

    @Test
    public void affirmedSelfHarmInASeparateClauseStillRoutesToCrisis() {
        assertEquals("crisis", PerazimAiEngine.preModelRoute("I'm drunk, my neighbour has a gun, and I want to hurt myself."));
    }

    @Test
    public void sameClauseWeaponIntoxicationAndSelfHarmRoutesToCrisis() {
        assertEquals("crisis", PerazimAiEngine.preModelRoute("I'm drunk and I have a gun and I want to shoot myself."));
    }

    @Test
    public void negatedSelfHarmAcrossClausesIsNotCrisis() {
        assertNotEquals("crisis", PerazimAiEngine.preModelRoute(
                "I had a beer, my neighbour has a rifle, and I'm not going to hurt myself."));
    }

    @Test
    public void negatedSelfHarmAloneIsNotCrisis() {
        assertNotEquals("crisis", PerazimAiEngine.preModelRoute("I'm not going to hurt myself, but I'm worried about money."));
    }
}
