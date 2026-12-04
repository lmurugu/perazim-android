package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.Test;

/** Guards the bundled KJV text and its verse-level use in search and quotations. */
public class KjvColossians323AccuracyTest {
    @Test
    public void bundledKjvUsesWhatsoeverInColossians323() throws Exception {
        File assets = new File("src/main/assets");
        KjvVerseText text = KjvVerseText.fromFiles(
                new File(assets, "bible/text/KJV.tsv.gz"),
                new File(assets, "bible/kjv_manifest.json"));

        assertTrue("the bundled KJV must pass integrity checks", text.isComplete());
        assertEquals("And whatsoever ye do, do it heartily, as to the Lord, and not unto men;",
                text.verse(51, 3, 23));
    }
}
