package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.GZIPInputStream;
import org.junit.Test;

public class KjvVerseTextIntegrityTest {
    private static final File ASSETS = new File("src/main/assets");

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(ASSETS, path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void bundledIndexContainsTheCompleteVerifiedKjv() throws Exception {
        KjvVerseText text = KjvVerseText.fromFiles(
                new File(ASSETS, "bible/text/KJV.tsv.gz"),
                new File(ASSETS, "bible/kjv_manifest.json"));

        assertTrue("full corpus must pass integrity checks", text.isComplete());
        assertEquals(66, text.bookNumber("Revelation"));
        assertEquals("In the beginning God created the heaven and the earth.", text.verse(1, 1, 1));
        assertNotNull(text.verse(66, 22, 21));
        assertNull(text.verse(67, 1, 1));
    }

    @Test
    public void strictLoaderRejectsACompleteLookingManifestWithTruncatedVerseData() throws Exception {
        byte[] manifest = read("bible/kjv_manifest.json").getBytes(StandardCharsets.UTF_8);
        byte[] index = read("ai/library/scripture/kjv-verse-counts.json").getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream firstRows = new ByteArrayOutputStream();
        try (InputStream in = new GZIPInputStream(new FileInputStream(new File(ASSETS, "bible/text/KJV.tsv.gz")))) {
            for (int i = 0; i < 20; i++) {
                int value = in.read();
                while (value >= 0 && value != '\n') {
                    firstRows.write(value);
                    value = in.read();
                }
                if (value == '\n') firstRows.write(value);
            }
        }
        boolean rejected = false;
        try {
            KjvVerseText.fromTsv(new ByteArrayInputStream(firstRows.toByteArray()),
                    new String(manifest, StandardCharsets.UTF_8), new String(index, StandardCharsets.UTF_8));
        } catch (IOException expected) {
            rejected = true;
        }
        assertTrue("partial data must not be marked as a complete Bible", rejected);
    }

    @Test
    public void strictLoaderRejectsTextThatDiffersFromTheIndexedBible() throws Exception {
        byte[] manifest = read("bible/kjv_manifest.json").getBytes(StandardCharsets.UTF_8);
        byte[] index = read("ai/library/scripture/kjv-verse-counts.json").getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        try (InputStream in = new GZIPInputStream(new FileInputStream(new File(ASSETS, "bible/text/KJV.tsv.gz")))) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) >= 0) content.write(buffer, 0, count);
        }
        byte[] bytes = content.toByteArray();
        byte[] original = "In the beginning God created".getBytes(StandardCharsets.UTF_8);
        byte[] replacement = "In the beginning God wrought".getBytes(StandardCharsets.UTF_8);
        int offset = indexOf(bytes, original);
        assertTrue("mutation fixture should locate Genesis 1:1", offset >= 0);
        System.arraycopy(replacement, 0, bytes, offset, replacement.length);

        boolean rejected = false;
        try {
            KjvVerseText.fromTsv(new ByteArrayInputStream(bytes), new String(manifest, StandardCharsets.UTF_8),
                    new String(index, StandardCharsets.UTF_8));
        } catch (IOException expected) {
            rejected = true;
        }
        assertTrue("same-length text edits must fail the indexed content hash", rejected);
    }

    private static int indexOf(byte[] bytes, byte[] target) {
        outer: for (int i = 0; i <= bytes.length - target.length; i++) {
            for (int j = 0; j < target.length; j++) if (bytes[i + j] != target[j]) continue outer;
            return i;
        }
        return -1;
    }
}
