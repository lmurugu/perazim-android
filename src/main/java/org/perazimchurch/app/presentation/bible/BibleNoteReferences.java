package org.perazimchurch.app.presentation.bible;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.perazimchurch.app.data.mapper.BibleMapper;
import org.perazimchurch.app.data.local.seeder.BibleDataSeeder;
import org.perazimchurch.app.domain.model.BibleVerse;
import org.perazimchurch.app.domain.model.ScriptureReference;
import org.perazimchurch.app.domain.model.VerseLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parsing and display helpers for the verse-reference section of study notes. */
public final class BibleNoteReferences {
    private BibleNoteReferences() { }

    /** A display label and parsed target for one comma/semicolon/newline-separated reference. */
    public static final class Reference {
        public final String label;
        public final ScriptureReference target;

        private Reference(String label, ScriptureReference target) {
            this.label = label;
            this.target = target;
        }
    }

    @NonNull
    public static List<Reference> parse(@Nullable String text) {
        List<Reference> parsed = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return parsed;
        String[] parts = text.split("[,;\\n]+");
        Map<String, Reference> unique = new LinkedHashMap<>();
        for (String part : parts) {
            ScriptureReference target = ScriptureReference.parse(part.trim());
            if (target == null) continue;
            String label = format(target);
            unique.put(label.toLowerCase(java.util.Locale.ROOT), new Reference(label, target));
        }
        parsed.addAll(unique.values());
        return parsed;
    }

    @NonNull
    public static List<VerseLocation> toLinks(@Nullable String text) {
        List<VerseLocation> links = new ArrayList<>();
        for (Reference reference : parse(text)) {
            ScriptureReference target = reference.target;
            links.add(new VerseLocation(target.bookNumber, target.chapter,
                    target.namesVerse() ? target.verseStart : 1));
        }
        return links;
    }

    /** Compresses a full search result list into readable passage ranges. */
    @NonNull
    public static String fromVerses(@Nullable List<BibleVerse> verses) {
        List<VerseLocation> locations = new ArrayList<>();
        if (verses != null) {
            for (BibleVerse verse : verses) {
                int book = verse == null ? -1 : BibleMapper.findBookNumber(verse.getBookId());
                if (verse != null && book > 0 && verse.getChapterNumber() > 0 && verse.getVerseNumber() > 0) {
                    locations.add(new VerseLocation(book, verse.getChapterNumber(), verse.getVerseNumber()));
                }
            }
        }
        return compress(locations);
    }

    /** Compresses consecutive verses in the same chapter; separated passages remain separate links. */
    @NonNull
    public static String compress(@Nullable List<VerseLocation> locations) {
        if (locations == null || locations.isEmpty()) return "";
        List<VerseLocation> sorted = new ArrayList<>(locations);
        Collections.sort(sorted);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < sorted.size()) {
            VerseLocation first = sorted.get(i);
            int lastVerse = first.verse;
            int next = i + 1;
            while (next < sorted.size()) {
                VerseLocation candidate = sorted.get(next);
                if (candidate.bookNumber != first.bookNumber || candidate.chapter != first.chapter) break;
                if (candidate.verse <= lastVerse) {
                    next++;
                    continue;
                }
                if (candidate.verse != lastVerse + 1) break;
                lastVerse = candidate.verse;
                next++;
            }
            if (out.length() > 0) out.append(", ");
            out.append(BibleDataSeeder.canonicalBookName(first.bookNumber)).append(' ')
                    .append(first.chapter).append(':').append(first.verse);
            if (lastVerse > first.verse) out.append('-').append(lastVerse);
            i = next;
        }
        return out.toString();
    }

    @NonNull
    public static String format(@NonNull ScriptureReference reference) {
        StringBuilder out = new StringBuilder(BibleDataSeeder.canonicalBookName(reference.bookNumber))
                .append(' ').append(reference.chapter);
        if (reference.namesVerse()) {
            out.append(':').append(reference.verseStart);
            if (reference.verseEnd > reference.verseStart) out.append('-').append(reference.verseEnd);
        }
        return out.toString();
    }
}
