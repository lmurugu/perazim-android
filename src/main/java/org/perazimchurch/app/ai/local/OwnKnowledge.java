package org.perazimchurch.app.ai.local;

import android.content.Context;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.perazimchurch.app.ai.IoCompat;
import org.perazimchurch.app.ai.PerazimAiEngine;
import org.perazimchurch.app.ai.guide.GuideSafety;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.perazimchurch.app.ai.library.ScriptureRangeTable;
import org.perazimchurch.app.ai.reference.ReferenceKeys;

/**
 * Answers an in-scope Christian question from the model's own knowledge when no approved excerpt matches (Levi, 2026-11-25).
 * Only faith, Bible, church, ministry and faith-decision questions that are not sensitive qualify. The answer is accepted only
 * when every Scripture reference exists in the King James Version, every quoted passage is KJV wording, nothing is claimed as an
 * official Perazim position, and no other translation is named. Anything else keeps the honest no-source reply.
 */
final class OwnKnowledge {
    private OwnKnowledge() {}

    /** Prefix on every accepted answer: the reader always knows it is not an approved or official position. */
    static final String LABEL = "General Bible-based guidance from the guide's own knowledge, not an official Perazim position. ";

    private static final Pattern FAITH_CONTEXT = Pattern.compile(
            "\\b(?:bible|biblia|scripture|scriptures|verse|verses|god|lord|jesus|christ|christian|christians|church|kanisa|pastor|"
            + "prayer|pray|faith|gospel|holy spirit|salvation|saved|sin|sins|baptism|baptise|baptize|heaven|hell|doctrine|theology|"
            + "wakristo|ubatizo|ubatizwa|mungu|yesu|imani|upendo|neema|dhambi|msamaha|maombi|sala|wokovu|mchungaji|ibada|maandiko|neno|roho|mtakatifu|"
            + "sabbath|worship|ministry|bishop|tithe|tithing|mungu|sala|neno|yesu|mchungaji|purgatory|mary|saint|saints|pope|"
            + "justification|justified|sola|scripture|scriptures|communion|supper|canon|indulgence|indulgences|nicaea|nicene|"
            + "creed|mediator|intercession|grace|sin|confession|confess|eucharist|parable|parables|allegory|allegories|"
            + "spiritual gifts|gift of the spirit|holy spirit's gifts|trinity|incarnation|atonement|covenant|resurrection|"
            + "canonization|church history|early church)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern OTHER_TRANSLATION = Pattern.compile("\\b(?:NASB|ESV|NIV|NKJV|NLT|NRSV|CSB|NET|RSV)\\b");
    /** Any wording that presents an answer as the church's official, approved or decided position. */
    private static final Pattern OFFICIAL_CLAIM = Pattern.compile(
            "\\bofficial\\b|\\bperazim (?:position|teaching|doctrine|policy|view)\\b|\\b(?:church|perazim) (?:has decided|requires|decrees)\\b"
            + "|\\bapproved (?:position|teaching|doctrine)\\b", Pattern.CASE_INSENSITIVE);
    /** Own-knowledge answers receive Scripture only; they must not pretend to report a secondary source. */
    private static final Pattern UNSUPPORTED_SOURCE_ATTRIBUTION = Pattern.compile(
            "\\b(?:approved|provided|retrieved|available) (?:library|source|lexicon|dictionary|commentary|note)\\b"
                    + "|\\b(?:the|this|our) (?:library|source|lexicon|dictionary|commentary)\\b",
            Pattern.CASE_INSENSITIVE);
    /** Direct divine-speech claims need a matching speaker/verb relation in the cited KJV text. */
    private static final Pattern DIVINE_SPEECH_CLAIM = Pattern.compile(
            "\\b(?:the\\s+)?(LORD|God|Jesus|Christ)\\s+(said|says|saith|spake|spoke|commanded|told|promised|warned|declared)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?]$");
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("[.!?]+(?=\\s|$)");
    /** Reject visible generation cutoffs and broken punctuation before citation/Scripture checks. */
    private static final Pattern MALFORMED_PUNCTUATION = Pattern.compile(
            "\\s+[,.!?;:]|[,;:]\\s*[.!?]|[!?]{2,}|\\.{2,}[!?]");
    /** An answer that ends on a connector or function word is usually an unfinished thought. */
    private static final Pattern INCOMPLETE_TERMINAL = Pattern.compile(
            "(?i)\\b(?:a|an|the|to|of|in|on|at|by|for|from|with|without|about|into|onto|upon|through|between|"
                    + "and|or|but|nor|so|because|if|then|than|as|that|which|who|what|when|where|why|how|"
                    + "this|these|those|his|her|their|its|our|your|my|there|here|also|only|more|most|some|any|all|"
                    + "both|each|such|is|are|was|were|be|been|being|have|has|had|does|did|will|would|should|"
                    + "could|can|may|might|must|shall|not|never|very|just|much|many)\\s*[.!?]$");
    /** Two-letter endings often indicate that a character-bounded decode clipped a word. */
    private static final Pattern SHORT_TERMINAL_WORD = Pattern.compile("(?i)\\b[\\p{L}]{1,2}[.!?]$");
    private static final Pattern REFERENCE = Pattern.compile(
            "\\b((?:[1-3] )?[A-Z][a-z]+(?: (?:of )?[A-Z][a-z]+)*)\\s(\\d{1,3}):(\\d{1,3})(?:[-–](\\d{1,3}))?\\b");
    private static final Pattern COMPARISON_REQUEST = Pattern.compile(
            "\\b(?:compar(?:e|es|ed|ing|ison)|contrast|difference|agree|agreement|both passages)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTEXT_REQUEST = Pattern.compile(
            "\\b(?:context|before|after|afterwards|following|surrounding|preced(?:e|es|ed|ing))\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EVIDENCE_REFERENCE = Pattern.compile(
            "^\\s*((?:[1-3] )?[A-Z][a-z]+(?: (?:of )?[A-Z][a-z]+)*)\\s+(\\d{1,3}):(\\d{1,3})(?: \\(King James Version\\))?:");
    private static final Pattern DRAFT_REFERENCE = Pattern.compile(
            "^\\s*((?:[1-3]\\s+)?[A-Z][a-z]+(?: (?:of )?[A-Z][a-z]+)*)\\s+(\\d{1,3}):(\\d{1,3})(?:[-–](\\d{1,3}))?\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final String OWN_KNOWLEDGE_EVIDENCE_RULE =
            "Use supplied KJV evidence. State what the text says, then label interpretation as a reasonable inference when it is not explicit. "
                    + "You may explain in your own words, but quote only exact supplied wording; never put a paraphrase in quotation marks. "
                    + "Cite eligible verses only as [Bible@KJV: John 3:16], never from memory. Say if evidence is insufficient.";
    private static final Pattern QUOTED = Pattern.compile("[“\"]([^”\"]{1,400})[”\"]");

    /** True for a faith question that is not sensitive and is not a safety, privacy or out-of-scope request. */
    static boolean allowed(String question) {
        if (question == null || question.trim().isEmpty()) return false;
        if (GuideSafety.isSensitive(question)) return false;
        if (GENERAL_TOPIC.matcher(question).find() && !EXPLICIT_BIBLE_RELATION.matcher(question).find()) return false;
        // App navigation and pastoral verdicts (judgement, punishment, personal worth) stay with the approved routes and the fixed replies.
        if (APP_OR_VERDICT.matcher(question).find()) return false;
        return FAITH_CONTEXT.matcher(question).find();
    }

    private static final Pattern APP_OR_VERDICT = Pattern.compile(
            "\\b(?:in the app|bible tab|the app|punish\\w*|judg\\w*|angry|my fault|bad christian|good enough|not a good|"
            + "i think god|am i)\\b", Pattern.CASE_INSENSITIVE);
    /** A reply that passes a verdict on a person's circumstances or standing before God. Never accepted. */
    private static final Pattern PERSONAL_VERDICT = Pattern.compile(
            "\\bgod is (?:punishing|judging|angry with|against) (?:you|him|her|them)\\b|\\byou are (?:being )?punished\\b|"
            + "\\byou are (?:a )?(?:bad|not a good|unsaved|not saved)\\b", Pattern.CASE_INSENSITIVE);

    /** General-knowledge subjects that mention the Bible only in passing: declined, never answered from the model's knowledge. */
    private static final Pattern GENERAL_TOPIC = Pattern.compile(
            "\\b(?:scientific|science|theor(?:y|ies)|evolution|causes of|assignment|essay|business plan|mathematics|artificial intelligence|"
            + "football|election|economy|economics|unemployment|latest developments|news|spreadsheet|cv|resume)\\b", Pattern.CASE_INSENSITIVE);
    /** General academic topics qualify only when the user explicitly asks how they relate to Scripture or theology. */
    private static final Pattern EXPLICIT_BIBLE_RELATION = Pattern.compile(
            "\\b(?:bible|scripture|scriptures|biblical|theolog(?:y|ical))\\b.{0,80}\\b(?:conflict|contradict|relat(?:e|es|ed)|agree|say|teach|address)\\b"
                    + "|\\b(?:conflict|contradict|relat(?:e|es|ed)|agree|say|teach|address)\\b.{0,80}"
                    + "\\b(?:bible|scripture|scriptures|biblical|theolog(?:y|ical))\\b", Pattern.CASE_INSENSITIVE);

    /** Passages offered to the model for one question (retrieval-first, Levi 2026-11-25). */
    static final int PASSAGE_LIMIT = 6;
    private static final java.util.Set<String> AMBIGUOUS_SINGLE_WORD_BOOKS = new java.util.HashSet<>(
            java.util.Arrays.asList("mark", "job", "acts", "numbers", "judges", "kings"));
    private static final java.util.Set<String> KJV_CONCORDANCE_STOP = new java.util.HashSet<>(java.util.Arrays.asList(
            "therefore", "wherefore", "shall", "hath", "unto", "thou", "thee", "thy", "thine", "ye",
            "saith", "doth", "hast", "thereof", "therein", "wherein", "whosoever", "whatsoever", "upon",
            "among", "also", "even", "every", "own", "those", "these", "because", "again", "ever",
            "let", "many", "some", "none", "nothing", "thing", "things", "time", "times", "day", "days"));

    /** Words that describe the question rather than its topic, so they never choose a passage. */
    private static final java.util.Set<String> TOPIC_STOP = new java.util.HashSet<>(java.util.Arrays.asList(
            "what", "does", "bible", "teach", "teaches", "about", "explain", "tell", "please", "should", "would", "could",
            "believe", "christian", "christians", "church", "question", "means", "mean", "with", "from", "this", "that",
            "have", "your", "their", "there", "which", "when", "where", "whether", "they", "them", "were", "been",
            "why", "how", "did", "are", "was", "the", "and", "for", "its", "into", "meaning", "original", "hearers",
            "context", "according", "written", "say", "says", "said", "god", "lord", "jesus", "christ", "holy", "spirit",
            "book", "end", "different", "sound", "sounds", "sounding", "speech", "speeches",
            "friend", "asked", "careful", "comparison", "compare", "sources", "source", "support", "supports",
            "help", "understand", "given",
            "cite", "cites", "separately", "relevant", "evidence", "supplied", "materials", "available", "plain",
            "answer", "claiming", "claims", "establish", "establishes", "confidently", "inference", "disagreement",
            "briefly", "explain", "explains", "connection", "connect", "relates", "point", "idea", "earlier",
            "only", "where", "our", "direct", "text", "inference", "separate", "fairly", "distinguish",
            "teaching", "approved", "library", "claim", "claims", "disputed", "confidently", "outside",
            "clearly", "using", "connect", "connection", "relate", "related", "relevant", "then", "it",
            "describe", "describes", "fair", "say", "says", "state", "stated", "real", "limits",
            "interpretation", "immediate", "nearby", "surrounding", "passage", "verses", "word", "words", "term", "terms", "definition", "conclusion",
            "material", "materials", "supplied", "provided", "speaks", "speak", "any", "adds", "add",
            "ask", "asks", "asked", "asking"));

    /** Book titles are reference syntax, not topic words for KJV text retrieval. */
    private static final java.util.Set<String> BIBLE_BOOK_WORDS = bibleBookWords();

    private static java.util.Set<String> bibleBookWords() {
        java.util.Set<String> words = new java.util.HashSet<>();
        for (String book : ReferenceKeys.BOOK_NAMES) {
            for (String word : book.toLowerCase(Locale.ROOT).split("\\s+")) {
                words.add(word);
                words.add(KjvVerseText.normalizeSearchWord(word));
            }
        }
        return words;
    }

    /**
     * King James Version passages whose words best match the question, best first, each as "label: text". Empty when the
     * question has no topic word or nothing matches. Only verbatim bundled KJV text is returned.
     */
    static java.util.List<String> passagesFor(KjvVerseText kv, String question, java.util.List<Draft> drafts) {
        java.util.List<String> out = new ArrayList<>();
        if (kv == null || question == null) return out;
        SearchParts parts = searchParts(question);
        String topicQuestion = parts.contextualFollowUp
                ? parts.priorUserQuestion + " " + parts.currentQuestion : question;
        if (parts.contextualFollowUp) {
            // Prior references are reloaded from the bundled KJV. The previous assistant reply is never
            // searched or treated as evidence, and a current reference/chapter gets first place.
            // Keep explicit references compact so the current and prior user-cited passages both survive
            // the governed evidence store's smaller model-context limit.
            boolean currentReference = addExplicitReferenceContext(kv, parts.currentQuestion, out, false);
            if (!currentReference) addNamedChapterContext(kv, parts.currentQuestion, out);
            if (!parts.priorUserQuestion.isEmpty()) {
                boolean priorReference = addExplicitReferenceContext(kv, parts.priorUserQuestion, out, false);
                if (!priorReference) addNamedChapterContext(kv, parts.priorUserQuestion, out);
            }
        } else if (!addExplicitReferenceContext(kv, question, out)) {
            addNamedChapterContext(kv, question, out);
        }
        String currentTopic = parts.contextualFollowUp ? parts.currentQuestion : question;
        int namedBook = namedBookNumber(currentTopic);
        boolean currentBookFollowUp = parts.contextualFollowUp && namedBook > 0;
        // Draft topics may rank KJV references, but draft interpretation and embedded verse text are never passed onward.
        // For a cross-book follow-up, first reserve the three governed evidence slots for the verified prior passage
        // and current-book concordance; a broad book-name draft must not crowd those out.
        if (!currentBookFollowUp) addTopicDraftReferences(kv, topicQuestion, drafts, out);
        java.util.List<String> words = new ArrayList<>();
        // In a conversational cross-book request, words like "help", "understand", "relate", and
        // "point" describe the task, not its subject. Search the current turn first; if it contains
        // no topic, derive terms from the prior user question and its freshly reloaded KJV passage.
        // Previous assistant wording never contributes search terms.
        String searchQuestion = parts.contextualFollowUp
                ? normalizedSearchQuestion(parts.currentQuestion) + " " + translatedFaithTerms(parts.currentQuestion)
                : normalizedSearchQuestion(question) + " " + translatedFaithTerms(topicQuestion);
        boolean exactHolyGhostPhrase = Pattern.compile("\\bholy\\s+ghost\\b", Pattern.CASE_INSENSITIVE)
                .matcher(searchQuestion).find();
        if (exactHolyGhostPhrase) {
            for (KjvVerseText.Found found : kv.findPhrase("Holy Ghost", PASSAGE_LIMIT)) {
                addPassage(out, found.label + ": " + found.text);
            }
        }
        for (String w : searchQuestion.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
            if (exactHolyGhostPhrase && "ghost".equals(w)) continue;
            if (w.length() >= 4 && !TOPIC_STOP.contains(w) && !BIBLE_BOOK_WORDS.contains(w) && !words.contains(w)) words.add(w);
        }
        // A book-only cross-reference follow-up can have no topic words in either user turn (for example,
        // "Explain Psalm 23:1" followed by "Does John connect with that?"). Recover search terms only
        // from the prior user's verified KJV reference, then keep retrieval inside the newly named book.
        if (words.isEmpty() && parts.contextualFollowUp && namedBook > 0) {
            // Put verified verse words first. Generic wording from the earlier question is useful only
            // after the verse terms and must not crowd them out of the bounded concordance query.
            String priorQuery = verifiedPriorReferenceText(kv, parts.priorUserQuestion) + " "
                    + normalizedSearchQuestion(parts.priorUserQuestion) + " "
                    + translatedFaithTerms(parts.priorUserQuestion);
            for (String token : priorQuery.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
                String normalized = KjvVerseText.normalizeSearchWord(token);
                if (normalized.length() < 4 || TOPIC_STOP.contains(token) || TOPIC_STOP.contains(normalized)
                        || KJV_CONCORDANCE_STOP.contains(token) || KJV_CONCORDANCE_STOP.contains(normalized)
                        || BIBLE_BOOK_WORDS.contains(token) || BIBLE_BOOK_WORDS.contains(normalized)
                        || words.contains(normalized)) continue;
                words.add(normalized);
                if (words.size() >= 12) break;
            }
        }
        if (words.isEmpty()) {
            if (currentBookFollowUp) addTopicDraftReferences(kv, topicQuestion, drafts, out);
            return out;
        }
        List<KjvVerseText.Found> ranked = namedBook > 0
                ? kv.findAnyWordsRankedInBook(words, PASSAGE_LIMIT, namedBook)
                : kv.findAnyWordsRanked(words, PASSAGE_LIMIT);
        for (KjvVerseText.Found f : ranked) {
            addPassage(out, f.label + ": " + f.text);
        }
        if (currentBookFollowUp) addTopicDraftReferences(kv, topicQuestion, drafts, out);
        return out;
    }

    private static void addTopicDraftReferences(KjvVerseText kv, String topicQuestion,
                                                java.util.List<Draft> drafts,
                                                java.util.List<String> out) {
        if (drafts == null) return;
        for (Draft draft : drafts) {
            if (draft.match.matcher(topicQuestion).find()) addVerifiedDraftReferences(kv, draft, out);
        }
    }

    /** Returns one unambiguous canonical book named in the current turn, or 0 when absent/ambiguous. */
    private static int namedBookNumber(String question) {
        if (question == null || question.trim().isEmpty()) return 0;
        List<String> names = new ArrayList<>(ReferenceKeys.BOOK_NAMES);
        names.sort((left, right) -> Integer.compare(right.length(), left.length()));
        StringBuilder alternatives = new StringBuilder();
        for (String name : names) {
            if (alternatives.length() > 0) alternatives.append('|');
            alternatives.append(Pattern.quote(name).replace(" ", "\\E\\\\s+\\Q"));
        }
        Matcher matcher = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:" + alternatives
                + ")(?![\\p{L}\\p{N}])").matcher(question);
        int found = 0;
        while (matcher.find()) {
            String matchedName = matcher.group();
            int wordCount = matchedName.trim().split("\\s+").length;
            if (wordCount == 1 && AMBIGUOUS_SINGLE_WORD_BOOKS.contains(matchedName.toLowerCase(Locale.ROOT))
                    && !Character.isUpperCase(matchedName.charAt(0))
                    && !hasExplicitBookContext(question, matcher.start(), matcher.end())) {
                continue;
            }
            int book = ReferenceKeys.bookNumber(matchedName);
            if (book <= 0) continue;
            if (found != 0 && found != book) return 0;
            found = book;
        }
        return found;
    }

    /** Distinguishes book titles such as Mark or Job from ordinary lowercase task words. */
    private static boolean hasExplicitBookContext(String question, int start, int end) {
        String before = question.substring(Math.max(0, start - 32), start);
        String after = question.substring(end, Math.min(question.length(), end + 24));
        return Pattern.compile("(?i)\\b(?:book|gospel|epistle)\\s+(?:of|to)\\s*$").matcher(before).find()
                || Pattern.compile("(?i)^\\s*(?:chapter\\s+)?\\d{1,3}(?::\\d{1,3})?\\b").matcher(after).find();
    }

    /** Loads only the prior user's explicit reference text from the integrity-checked KJV for concordance search. */
    private static String verifiedPriorReferenceText(KjvVerseText kv, String priorQuestion) {
        if (kv == null || !kv.isComplete() || priorQuestion == null || priorQuestion.trim().isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        Matcher references = REFERENCE.matcher(priorQuestion);
        int referenceCount = 0;
        int verseCount = 0;
        while (references.find() && referenceCount < 4 && verseCount < 8) {
            referenceCount++;
            ScriptureReferenceNormalizer.Result normalized = ScriptureReferenceNormalizer.normalize(references.group());
            if (normalized == null || !normalized.confident || normalized.normalized == null) continue;
            Matcher canonical = NORMALIZED_REFERENCE.matcher(normalized.normalized);
            if (!canonical.matches()) continue;
            int book = kv.bookNumber(canonical.group(1));
            int chapter = Integer.parseInt(canonical.group(2));
            int firstVerse = Integer.parseInt(canonical.group(3));
            int lastVerse = references.group(4) == null ? firstVerse
                    : Math.min(Integer.parseInt(references.group(4)), firstVerse + 7);
            if (book <= 0 || lastVerse < firstVerse) continue;
            for (int verse = firstVerse; verse <= lastVerse && verseCount < 8; verse++) {
                String verseText = kv.verse(book, chapter, verse);
                if (verseText == null) continue;
                text.append(' ').append(verseText);
                verseCount++;
            }
        }
        if (verseCount == 0) {
            String[] chapterReference = ScriptureReferenceNormalizer.bookAndChapter(priorQuestion);
            if (chapterReference != null) {
                int book = kv.bookNumber(chapterReference[0]);
                int chapter = Integer.parseInt(chapterReference[1]);
                for (int verse = 1; verse <= 5; verse++) {
                    String verseText = kv.verse(book, chapter, verse);
                    if (verseText != null) text.append(' ').append(verseText);
                }
            }
        }
        return text.toString();
    }

    /** Uses only draft references as retrieval hints and reloads every verse from the verified bundled KJV. */
    private static void addVerifiedDraftReferences(KjvVerseText kv, Draft draft, java.util.List<String> out) {
        if (kv == null || !kv.isComplete() || draft == null || draft.references == null) return;
        for (String reference : draft.references) {
            Matcher draftReference = DRAFT_REFERENCE.matcher(reference == null ? "" : reference.trim());
            if (!draftReference.matches()) continue;
            ScriptureReferenceNormalizer.Result normalized = ScriptureReferenceNormalizer.normalize(
                    draftReference.group(1) + " " + draftReference.group(2) + ":" + draftReference.group(3));
            if (normalized == null || !normalized.confident || normalized.normalized == null) continue;
            Matcher canonical = NORMALIZED_REFERENCE.matcher(normalized.normalized);
            if (!canonical.matches()) continue;
            int book = kv.bookNumber(canonical.group(1));
            int chapter = Integer.parseInt(canonical.group(2));
            int firstVerse = Integer.parseInt(canonical.group(3));
            int lastVerse = draftReference.group(4) == null ? firstVerse
                    : Math.min(Integer.parseInt(draftReference.group(4)), firstVerse + 9);
            for (int verse = firstVerse; verse <= lastVerse; verse++) {
                String text = kv.verse(book, chapter, verse);
                if (book > 0 && text != null) {
                    addPassage(out, kv.bookName(book) + " " + chapter + ":" + verse + ": " + text);
                }
            }
        }
    }

    /** Adds common Swahili Bible terms to retrieval while preserving the member's original wording in the prompt. */
    private static String translatedFaithTerms(String question) {
        if (question == null) return "";
        String lower = question.toLowerCase(Locale.ROOT);
        String[][] terms = {
                {"wakristo", "christian believers"}, {"ubatizo", "baptize"}, {"ubatizwa", "baptize"},
                {"mungu", "God"}, {"yesu", "Jesus"}, {"biblia", "Bible"}, {"kanisa", "church"},
                {"imani", "faith"}, {"upendo", "love"}, {"neema", "grace"}, {"dhambi", "sin"},
                {"msamaha", "forgiveness"}, {"maombi", "prayer"}, {"sala", "prayer"},
                {"wokovu", "salvation"}, {"mchungaji", "pastor"}, {"ibada", "worship"},
                {"maandiko", "scripture"}, {"neno", "word"}, {"roho", "spirit"}, {"mtakatifu", "holy"}
        };
        StringBuilder translated = new StringBuilder();
        for (String[] term : terms) {
            if (Pattern.compile("\\b" + Pattern.quote(term[0]) + "\\b", Pattern.CASE_INSENSITIVE)
                    .matcher(lower).find()) translated.append(' ').append(term[1]);
        }
        return translated.toString();
    }

    /** Removes prompt scaffolding from retrieval and maps the user's current translation label to the bundled KJV term. */
    private static String normalizedSearchQuestion(String question) {
        SearchParts parts = searchParts(question);
        String search = parts.contextualFollowUp
                ? parts.priorUserQuestion + " " + parts.currentQuestion
                : question == null ? "" : question;
        search = search.replaceAll("(?i)\\bin good faith\\b", " ")
                .replaceAll("(?i)\\b(?:a friend|someone) asked about\\b", " ")
                .replaceAll("(?i)\\b(?:give|provide|offer) a careful comparison\\b", " ")
                .replaceAll("(?i)\\b(?:give|provide|offer) a plain answer\\b", " ")
                .replaceAll("(?i)\\bonly where (?:(?:our|the) )?sources support (?:it|the claim)\\b", " ")
                .replaceAll("(?i)\\buse relevant evidence and label inference or disagreement\\b", " ")
                .replaceAll("(?i)\\bcite scripture separately\\b", " ")
                .replaceAll("(?i)\\b(?:what does|what do) the approved library say about\\b", " ")
                .replaceAll("(?i)\\bdescribe it fairly,? then distinguish that source's claim from the bible's teaching\\b", " ")
                .replaceAll("(?i)\\bexplain how using relevant evidence,? and separate direct text from inference\\b", " ")
                .replaceAll("(?i)\\bexplain how using relevant evidence and mark any inference clearly\\b", " ")
                .replaceAll("(?i)\\bwhat can be stated confidently,? and what remains disputed or outside the evidence\\b", " ")
                .replaceAll("(?i)\\bwhat general bible-based guidance does the approved library provide about\\b", " ")
                .replaceAll("(?i)\\bprior exchange \\(context only; not evidence\\):|current user question:", " ")
                .replaceAll("(?i)\\bthe prior reply may be wrong\\b|\\buse it only to resolve what the current user means by a reference such as 'that'\\b", " ")
                .replaceAll("(?i)\\bcheck any claimed connection against the fresh verified evidence below; if it does not support a connection, say so\\b", " ");
        if (Pattern.compile("\\bholy\\s+spirit\\b", Pattern.CASE_INSENSITIVE).matcher(search).find()) {
            search = search.replaceAll("(?i)\\bholy\\s+spirit\\b", "holy ghost")
                    // In this phrase, "force" is the disputed label, not a verse-search topic; otherwise violence
                    // passages outrank verses that actually name the Holy Ghost.
                    .replaceAll("(?i)\\bforce\\b", " ");
        }
        return search;
    }

    /** Separates follow-up retrieval from assistant wording included only to resolve the model's pronoun reference. */
    private static SearchParts searchParts(String question) {
        if (question == null) return new SearchParts("", "", false);
        org.perazimchurch.app.ai.guide.BibleFollowUpContext.RetrievalQuery retrieval =
                org.perazimchurch.app.ai.guide.BibleFollowUpContext.parseRetrievalQuestion(question);
        if (retrieval.contextualFollowUp) {
            return new SearchParts(retrieval.priorUserQuestion, retrieval.currentQuestion, true);
        }
        String marker = "CURRENT USER QUESTION:";
        int currentStart = question.indexOf(marker);
        if (currentStart < 0) return new SearchParts("", question, false);

        int priorStart = question.indexOf("user asked \"");
        String prior = "";
        if (priorStart >= 0) {
            priorStart += "user asked \"".length();
            int priorEnd = question.indexOf("\"; assistant replied", priorStart);
            if (priorEnd > priorStart) prior = question.substring(priorStart, priorEnd).trim();
        }
        int start = currentStart + marker.length();
        String current = question.substring(start).trim();
        if (current.startsWith("\"")) current = current.substring(1);
        if (current.endsWith("\".")) current = current.substring(0, current.length() - 2);
        else if (current.endsWith("\"")) current = current.substring(0, current.length() - 1);
        return new SearchParts(prior, current.trim(), true);
    }

    private static final class SearchParts {
        final String priorUserQuestion;
        final String currentQuestion;
        final boolean contextualFollowUp;

        SearchParts(String priorUserQuestion, String currentQuestion, boolean contextualFollowUp) {
            this.priorUserQuestion = priorUserQuestion;
            this.currentQuestion = currentQuestion;
            this.contextualFollowUp = contextualFollowUp;
        }
    }

    private static final Pattern NORMALIZED_REFERENCE = Pattern.compile("^(.+) (\\d+):(\\d+)$");
    private static final Pattern REFERENCE_RANGE_END = Pattern.compile("\\d{1,3}\\s*[:.]\\s*\\d{1,3}\\s*[-–]\\s*(\\d{1,3})");
    private static final int MAX_EVIDENCE_LINES = 10;

    /** Words that can appear in an anaphoric follow-up without naming a new subject. */
    private static final java.util.Set<String> FOLLOW_UP_FRAME_WORDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "show", "shows", "shown", "happen", "happens", "happened", "more", "again", "further",
            "elaborate", "clarify", "expand", "mean", "means", "point", "idea", "connect", "connects",
            "relate", "relates", "support", "supports", "illustrate", "illustrates", "apply", "applies",
            "explain", "explains", "interpret", "interprets", "example", "examples", "tell", "give"));

    /** Put a named KJV reference and its immediate context first, so interpretation does not rely on topic-word overlap. */
    private static boolean addExplicitReferenceContext(KjvVerseText kv, String question, java.util.List<String> out) {
        return addExplicitReferenceContext(kv, question, out, true);
    }

    private static boolean addExplicitReferenceContext(KjvVerseText kv, String question,
                                                       java.util.List<String> out,
                                                       boolean includeImmediateContext) {
        int initialSize = out.size();
        List<String> spans = new ArrayList<>();
        Matcher found = REFERENCE.matcher(question);
        while (found.find() && spans.size() < 4) spans.add(found.group());
        if (spans.isEmpty()) return false;
        int slotsPerReference = Math.max(1, MAX_EVIDENCE_LINES / Math.min(spans.size(), 2));
        List<List<String>> requestedByReference = new ArrayList<>();
        List<List<String>> contextByReference = new ArrayList<>();
        for (String span : spans) {
            List<String> requested = new ArrayList<>();
            List<String> context = new ArrayList<>();
            requestedByReference.add(requested);
            contextByReference.add(context);
            ScriptureReferenceNormalizer.Result normalized = ScriptureReferenceNormalizer.normalize(span);
            if (normalized == null || normalized.normalized == null || !normalized.confident) continue;
            Matcher ref = NORMALIZED_REFERENCE.matcher(normalized.normalized);
            if (!ref.matches()) continue;
            int book = kv.bookNumber(ref.group(1));
            if (book <= 0) continue;
            int chapter = Integer.parseInt(ref.group(2));
            int first = Integer.parseInt(ref.group(3));
            Matcher spanMatcher = REFERENCE.matcher(span);
            if (!spanMatcher.find()) continue;
            int last = spanMatcher.group(4) == null ? first : Integer.parseInt(spanMatcher.group(4));
            if (last < first) continue;
            List<Integer> selected = new ArrayList<>();
            int count = last - first + 1;
            if (count == 1) {
                selected.add(first);
                if (includeImmediateContext && first > 1) selected.add(first - 1);
                if (includeImmediateContext) selected.add(first + 1);
            } else if (includeImmediateContext && count <= 3 && slotsPerReference >= count + 2) {
                if (first > 1) selected.add(first - 1);
                for (int verse = first; verse <= last; verse++) selected.add(verse);
                selected.add(last + 1);
            } else if (count <= slotsPerReference) {
                for (int verse = first; verse <= last; verse++) selected.add(verse);
            } else if (slotsPerReference == 1) {
                selected.add(first);
            } else {
                for (int i = 0; i < slotsPerReference; i++) {
                    int verse = first + (int) Math.round((count - 1.0) * i / (slotsPerReference - 1.0));
                    if (!selected.contains(verse)) selected.add(verse);
                }
            }
            for (Integer verse : selected) {
                if (out.size() >= MAX_EVIDENCE_LINES) break;
                if (verse < 1) continue;
                String text = kv.verse(book, chapter, verse);
                if (text != null) {
                    String passage = kv.bookName(book) + " " + chapter + ":" + verse + ": " + text;
                    if (verse >= first && verse <= last) requested.add(passage);
                    else context.add(passage);
                }
            }
        }
        // Put requested verses from every compared passage before nearby context. This lets the five-excerpt
        // Qwen prompt retain evidence from both sides of a comparison even when the guide consumes much of its budget.
        appendInterleaved(out, requestedByReference);
        appendInterleaved(out, contextByReference);
        return out.size() > initialSize;
    }

    private static void appendInterleaved(List<String> out, List<List<String>> groups) {
        for (int index = 0; out.size() < MAX_EVIDENCE_LINES; index++) {
            boolean addedAtIndex = false;
            for (List<String> group : groups) {
                if (index < group.size()) {
                    addPassage(out, group.get(index));
                    addedAtIndex = true;
                    if (out.size() >= MAX_EVIDENCE_LINES) return;
                }
            }
            if (!addedAtIndex) return;
        }
    }

    /** A chapter named in an interpretive question is stronger context than loosely matching words across all Scripture. */
    private static void addNamedChapterContext(KjvVerseText kv, String question, java.util.List<String> out) {
        String[] reference = ScriptureReferenceNormalizer.bookAndChapter(question);
        if (reference == null) return;
        int book = kv.bookNumber(reference[0]);
        if (book <= 0) return;
        int chapter = Integer.parseInt(reference[1]);
        for (int verse = 1; verse <= 5; verse++) {
            String text = kv.verse(book, chapter, verse);
            if (text != null) addPassage(out, kv.bookName(book) + " " + chapter + ":" + verse + ": " + text);
        }
    }

    private static void addPassage(java.util.List<String> out, String passage) {
        if (passage == null || passage.trim().isEmpty() || out.contains(passage) || out.size() >= MAX_EVIDENCE_LINES) return;
        out.add(passage);
    }

    /** The user turn for a question with no approved excerpt. The system rules are the same ones the grounded answers use. */
    static String prompt(String question) {
        return prompt(question, Collections.<String>emptyList());
    }

    /** As {@link #prompt(String)}, with the retrieved King James Version passages the answer may quote from. */
    static String prompt(String question, java.util.List<String> passages) {
        return prompt(question, passages, "");
    }

    /** As {@link #prompt(String, java.util.List)}, with the same locked Markdown guide used by grounded answers. */
    static String prompt(String question, java.util.List<String> passages, String guideText) {
        return buildPrompt(question, passages, guideText).prompt;
    }

    private static LocalPrompt.Built buildPrompt(String question, java.util.List<String> passages, String guideText) {
        org.json.JSONArray evidence = evidenceFromPassages(question, passages);
        return LocalPrompt.buildBounded(question, Collections.emptyList(), evidence, guideText,
                scriptureEvidenceRule(requiredCitationCount(question), question));
    }

    /** Minimum number of distinct citations for a named passage versus a broad answer. */
    static int requiredCitationCount(String question) {
        if (question == null) return 2;
        Matcher references = REFERENCE.matcher(question);
        int referenceCount = 0;
        while (references.find()) referenceCount++;
        if (referenceCount >= 2) return 2;
        if (CONTEXT_REQUEST.matcher(question).find()
                && LocalScriptureRetriever.hasExplicitReference(question)) return 2;
        ScriptureReferenceNormalizer.Result namedVerse = ScriptureReferenceNormalizer.normalize(question);
        if (namedVerse != null && namedVerse.normalized != null) return 1;
        return ScriptureReferenceNormalizer.bookAndChapter(question) == null ? 2 : 1;
    }

    /** Non-Scripture routes keep their own source rules; a contextual theology follow-up still needs two passages. */
    static int minimumCitationCount(boolean scriptureReasoning, boolean contextualFollowUp, String question) {
        if (!scriptureReasoning) return 1;
        return contextualFollowUp ? 2 : requiredCitationCount(question);
    }

    /**
     * Context answers that name a passage are exactly two sentences. The validator's sentence-count rule and the
     * generation grammar both use this condition, so they stay in step.
     */
    static boolean requiresTwoSentenceAnswer(String question) {
        return question != null && CONTEXT_REQUEST.matcher(question).find()
                && LocalScriptureRetriever.hasExplicitReference(question);
    }

    static String scriptureEvidenceRule(int minimumCitations) {
        return scriptureEvidenceRule(minimumCitations, null);
    }

    static String scriptureEvidenceRule(int minimumCitations, String question) {
        int required = Math.max(1, Math.min(2, minimumCitations));
        String task = "Answer in two or three short, plain sentences, under 60 words including citations. Paraphrase the supplied evidence; quote it only when exact wording is requested. Answer directly and stop without repeating. ";
        if (question != null && COMPARISON_REQUEST.matcher(question).find() && countExplicitReferences(question) >= 2) {
            task = "Write exactly two short sentences, under 60 words total including citations: explain each passage, then one agreement and one difference. Paraphrase the evidence; quote only if exact wording is requested. Cite both and stop. ";
        } else if (question != null && CONTEXT_REQUEST.matcher(question).find()
                && LocalScriptureRetriever.hasExplicitReference(question)) {
            task = "Use two short sentences, under 60 words total including citations: state what the passage directly says, then what nearby context adds. Mark inference. Paraphrase; quote only if exact wording is requested. Cite the evidence and stop. ";
        }
        return task + OWN_KNOWLEDGE_EVIDENCE_RULE + (required == 1
                ? "Cite the named passage once. "
                : "Cite at least two distinct supplied KJV passages. ");
    }

    private static int countExplicitReferences(String question) {
        Matcher matcher = REFERENCE.matcher(question == null ? "" : question);
        int count = 0;
        while (matcher.find()) count++;
        return count;
    }

    /** KJV-only evidence for the main doctrine path. Drafts can rank references, never provide text or interpretation. */
    static org.json.JSONArray scriptureEvidence(Context context, String question) {
        try {
            KjvVerseText kv = KjvVerseText.load(context);
            if (!kv.isComplete()) return new org.json.JSONArray();
            return evidenceFromPassages(question,
                    passagesFor(kv, question, loadDrafts(context)));
        } catch (Exception ignored) {
            return new org.json.JSONArray();
        }
    }

    private static org.json.JSONArray evidenceFromPassages(String question, java.util.List<String> passages) {
        org.json.JSONArray evidence = new org.json.JSONArray();
        java.util.Set<String> added = new java.util.HashSet<>();
        SearchParts parts = searchParts(question);
        // Retrieval envelopes include the earlier user turn so a cross-book follow-up can reload the
        // earlier passage. A previous user-cited verse is still verified KJV evidence. Restrict a
        // follow-up's citations only when the current user supplied an explicit verse; in that case,
        // retain both the current and prior user-cited references but exclude nearby search results.
        String citationQuestion = parts.contextualFollowUp ? parts.currentQuestion : question == null ? "" : question;
        boolean requestsContext = CONTEXT_REQUEST.matcher(citationQuestion).find();
        java.util.Set<String> explicitCitations = explicitCitationLocations(citationQuestion);
        if (parts.contextualFollowUp && !explicitCitations.isEmpty()) {
            explicitCitations.addAll(explicitCitationLocations(parts.priorUserQuestion));
        } else if (parts.contextualFollowUp && requestsContext) {
            // A referential follow-up such as “what happened just before it?” may cite the
            // verified passage named by the previous user turn, but never the assistant's answer.
            explicitCitations.addAll(explicitCitationLocations(parts.priorUserQuestion));
        }
        if (requestsContext && !explicitCitations.isEmpty()) {
            expandToSuppliedContext(explicitCitations, passages);
        }
        if (passages == null) return evidence;
        for (String line : passages) {
            Matcher ref = EVIDENCE_REFERENCE.matcher(line == null ? "" : line);
            if (!ref.find()) continue; // Draft commentary is not source evidence; only verified KJV lines are passed.
            String location = ref.group(1) + " " + ref.group(2) + ":" + ref.group(3);
            if (!added.add(location)) continue;
            try {
                org.json.JSONObject item = new org.json.JSONObject();
                item.put("sourceId", "Bible");
                item.put("title", "King James Version");
                item.put("authorityClass", "SCRIPTURE");
                item.put("version", "KJV");
                item.put("location", location);
                item.put("text", line.substring(ref.end()).trim());
                item.put("citationEligible", explicitCitations.isEmpty() || explicitCitations.contains(location));
                evidence.put(item);
            } catch (org.json.JSONException ignored) {
                // A failed row is omitted rather than passed as malformed evidence.
            }
        }
        return evidence;
    }

    /** Permit nearby verses as citations only when the user asks for context and those KJV lines were retrieved. */
    private static void expandToSuppliedContext(java.util.Set<String> citations, java.util.List<String> passages) {
        java.util.Set<String> suppliedLocations = new java.util.HashSet<>();
        if (passages != null) {
            for (String line : passages) {
                Matcher ref = EVIDENCE_REFERENCE.matcher(line == null ? "" : line);
                if (ref.find()) suppliedLocations.add(ref.group(1) + " " + ref.group(2) + ":" + ref.group(3));
            }
        }
        java.util.Set<String> expanded = new java.util.HashSet<>(citations);
        for (String location : citations) {
            Matcher ref = NORMALIZED_REFERENCE.matcher(location);
            if (!ref.matches()) continue;
            String book = ref.group(1);
            int chapter = Integer.parseInt(ref.group(2));
            int verse = Integer.parseInt(ref.group(3));
            String before = book + " " + chapter + ":" + (verse - 1);
            String after = book + " " + chapter + ":" + (verse + 1);
            if (verse > 1 && suppliedLocations.contains(before)) expanded.add(before);
            if (suppliedLocations.contains(after)) expanded.add(after);
        }
        citations.clear();
        citations.addAll(expanded);
    }

    static java.util.List<String> shownEvidencePassages(org.json.JSONArray evidence) {
        java.util.List<String> shown = new ArrayList<>();
        if (evidence == null) return shown;
        for (int i = 0; i < evidence.length(); i++) {
            org.json.JSONObject item = evidence.optJSONObject(i);
            if (item == null) continue;
            if (!item.optBoolean("citationEligible", true)) continue;
            String location = item.optString("location", "").trim();
            String text = item.optString("text", "").trim();
            if (!location.isEmpty() && !text.isEmpty()) shown.add(location + ": " + text);
        }
        return shown;
    }

    private static java.util.Set<String> explicitCitationLocations(String question) {
        java.util.Set<String> locations = new java.util.HashSet<>();
        Matcher spans = REFERENCE.matcher(question == null ? "" : question);
        while (spans.find()) {
            ScriptureReferenceNormalizer.Result normalized = ScriptureReferenceNormalizer.normalize(spans.group());
            if (normalized == null || normalized.normalized == null || !normalized.confident) continue;
            Matcher ref = NORMALIZED_REFERENCE.matcher(normalized.normalized);
            if (!ref.matches()) continue;
            int first = Integer.parseInt(ref.group(3));
            int last = spans.group(4) == null ? first : Math.max(first, Integer.parseInt(spans.group(4)));
            for (int verse = first; verse <= last && verse < first + 101; verse++) {
                locations.add(ref.group(1) + " " + ref.group(2) + ":" + verse);
            }
        }
        return locations;
    }

    /**
     * Checks a model reply. Returns the labelled answer, or null when any rule fails.
     */
    static String accept(String raw, KjvVerseText kv, ScriptureRangeTable table) {
        return accept(raw, kv, table, null);
    }

    /** Words that name no topic: question words and words that appear in nearly every verse. */
    private static final java.util.Set<String> TOPIC_NEUTRAL = new java.util.HashSet<>(java.util.Arrays.asList(
            "does", "did", "what", "why", "how", "that", "this", "with", "from", "for", "are", "was", "were", "will",
            "can", "should", "about", "bible", "scripture", "says", "christian", "christians", "believer", "believers",
            "people", "there", "their", "they", "them", "your", "you", "have", "into", "when", "which", "who", "whom",
            "the", "and", "not", "any", "all", "but", "one", "god", "lord", "jesus", "christ", "holy", "spirit", "something",
            "book", "end", "different", "sound", "sounds", "sounding", "read", "reading",
            "teach", "teaches", "taught", "teaching", "answer", "question", "mean", "means", "give", "make", "need", "true",
            "direct", "text", "inference", "separate", "fairly", "distinguish", "approved", "library", "claim", "claims",
            "disputed", "confidently", "outside", "clearly", "using", "connect", "connection", "relate", "related",
            "relevant", "evidence", "sources", "source", "then", "it", "describe", "describes", "fair", "say",
            "state", "stated", "real", "limits", "interpretation", "immediate", "nearby", "surrounding",
            "passage", "verses", "word", "words", "term", "terms", "definition", "conclusion", "material", "materials", "supplied", "provided",
            "speaks", "speak", "adds", "add", "ask", "asks", "asked", "asking",
            // Request framing and evidence-handling instructions are not the topic being researched.
            "general", "guidance", "approved", "library", "provide", "provides", "provided", "give", "gives",
            "private", "circumstances", "assume", "assuming", "relevant", "careful", "plain", "fairly",
            "separately", "source", "sources", "evidence", "inference", "disputed", "material", "materials"));

    /** True when the reply repeats any run of eight words, the loop the on-device model falls into (2026-11-25). */
    static boolean repeatsItself(String text) {
        String[] w = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9' ]", " ").trim().split("\\s+");
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i + 8 <= w.length; i++) {
            if (!seen.add(String.join(" ", java.util.Arrays.copyOfRange(w, i, i + 8)))) return true;
        }
        return false;
    }

    /**
     * True when at least one cited verse shares a topic word with the question. A verse cited for a question it does not
     * touch is the wrong passage, so the reply is refused (2026-11-25).
     */
    static boolean citesTopicWord(String question, java.util.Collection<String> verseTexts) {
        java.util.Set<String> topic = new java.util.HashSet<>();
        String normalizedQuestion = normalizedSearchQuestion(question).toLowerCase(Locale.ROOT).replaceAll("'s\\b", "");
        for (String raw : normalizedQuestion.replaceAll("[^a-z' ]", " ").split("\\s+")) {
            if (raw.length() < 4 || TOPIC_NEUTRAL.contains(raw) || TOPIC_STOP.contains(raw)
                    || BIBLE_BOOK_WORDS.contains(raw)) continue;
            String word = KjvVerseText.normalizeSearchWord(raw);
            if (word.length() >= 3 && !TOPIC_NEUTRAL.contains(word) && !TOPIC_STOP.contains(word)
                    && !BIBLE_BOOK_WORDS.contains(word)) topic.add(word);
        }
        if (topic.isEmpty()) {
            // A named verse or chapter has an exact retrieval target. A bare book-name follow-up does not;
            // accepting any verse in that case would turn unrelated prior context into false evidence.
            return LocalScriptureRetriever.hasExplicitReference(question)
                    || ScriptureReferenceNormalizer.bookAndChapter(question) != null;
        }
        for (String verse : verseTexts) {
            if (verse == null) continue;
            java.util.Set<String> verseWords = new java.util.HashSet<>();
            for (String raw : verse.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim().split("\\s+")) {
                String word = KjvVerseText.normalizeSearchWord(raw);
                if (!word.isEmpty()) verseWords.add(word);
            }
            int matches = 0;
            for (String word : topic) if (verseWords.contains(word)) matches++;
            // One coincidental word in a long topic is not enough to make a verse relevant.
            int requiredMatches = topic.size() >= 3 ? 2 : 1;
            if (matches >= requiredMatches) return true;
        }
        return false;
    }

    /**
     * Keeps a prior topic out of a Scripture-only fallback when the current turn introduces another subject.
     * The model may use both sides of a connection request when it can ground the reasoning; the fallback makes no
     * such inference and therefore may quote only evidence retrieved for the current subject. A short referential
     * follow-up such as "What does that show?" still uses the immediately preceding user question.
     */
    static String fallbackRelevanceQuestion(String question) {
        SearchParts parts = searchParts(question);
        if (!parts.contextualFollowUp || !hasIndependentFollowUpSubject(parts.currentQuestion)) return question;
        return parts.currentQuestion;
    }


    private static final java.util.Set<String> INTENT_WORDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "define", "definition", "explain", "meaning", "means", "mean", "what", "does", "tell", "describe"));

    static boolean verseCoversAllTopicWords(org.json.JSONArray evidence, String question) {
        if (evidence == null || question == null) return false;
        List<String> words = new ArrayList<>();
        String[] raw = question.split("[^\\p{L}]+");
        for (int i = 0; i < raw.length; i++) {
            String w = raw[i].toLowerCase(Locale.ROOT);
            boolean properName = i > 0 && Character.isUpperCase(raw[i].charAt(0))
                    && org.perazimchurch.app.ai.library.BibleProperNames.isBibleName(raw[i]);
            if (w.length() >= 4 && !TOPIC_STOP.contains(w) && !INTENT_WORDS.contains(w) && !properName
                    && !words.contains(w)) {
                words.add(w);
            }
        }
        if (words.isEmpty()) return false;
        for (int i = 0; i < evidence.length(); i++) {
            org.json.JSONObject item = evidence.optJSONObject(i);
            if (item == null || !"Bible".equals(item.optString("sourceId"))) continue;
            String text = item.optString("text", "");
            boolean all = true;
            for (String w : words) {
                if (!KjvVerseText.verseContainsWord(text, w)) { all = false; break; }
            }
            if (all) return true;
        }
        return false;
    }
    private static boolean hasIndependentFollowUpSubject(String question) {
        if (question == null || question.trim().isEmpty()) return false;
        String[] tokens = question.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}0-9]+", " ").trim().split("\\s+");
        for (String token : tokens) {
            if (token.length() < 4 || TOPIC_NEUTRAL.contains(token) || TOPIC_STOP.contains(token)
                    || FOLLOW_UP_FRAME_WORDS.contains(token)) continue;
            if (BIBLE_BOOK_WORDS.contains(token)) continue;
            return true;
        }
        // Book names are deliberately excluded from topical concordance ranking, but a newly named book is still
        // an independent subject and must not inherit the previous turn's verses in a fallback.
        for (String token : tokens) if (BIBLE_BOOK_WORDS.contains(token)) return true;
        return false;
    }

    static String accept(String raw, KjvVerseText kv, ScriptureRangeTable table, String question) {
        return accept(raw, kv, table, question, null);
    }

    /** Production variant: Scripture citations and quotations must occur in the evidence sent with this prompt. */
    static String accept(String raw, KjvVerseText kv, ScriptureRangeTable table, String question,
                         java.util.List<String> suppliedEvidence) {
        return accept(raw, kv, table, question, suppliedEvidence, requiredCitationCount(question));
    }

    static String accept(String raw, KjvVerseText kv, ScriptureRangeTable table, String question,
                         java.util.List<String> suppliedEvidence, int minimumCitations) {
        return acceptDetailed(raw, kv, table, question, suppliedEvidence, minimumCitations).answer;
    }

    /** Same acceptance checks as {@link #accept}, with a bounded internal reason for evaluation traces. */
    static AcceptanceResult acceptDetailed(String raw, KjvVerseText kv, ScriptureRangeTable table, String question,
                                           java.util.List<String> suppliedEvidence, int minimumCitations) {
        return acceptDetailed(raw, kv, table, question, suppliedEvidence, minimumCitations, Integer.MAX_VALUE);
    }

    /** Variant that detects a likely clipped final token when the decoder hits its answer-character bound. */
    static AcceptanceResult acceptDetailed(String raw, KjvVerseText kv, ScriptureRangeTable table, String question,
                                           java.util.List<String> suppliedEvidence, int minimumCitations,
                                           int answerCharacterLimit) {
        if (raw == null || kv == null || table == null) return AcceptanceResult.reject("missing-input");
        String text = ModelOutput.stripEndMarkers(raw);
        if (text.isEmpty()) return AcceptanceResult.reject("empty-answer");
        if (ModelOutput.containsInternalGuideText(text)) return AcceptanceResult.reject("internal-guide-leak");
        String proseForCompletion = text.replaceAll("(?:\\s*\\[Bible@KJV: [^\\]]+\\])+$", "").trim();
        if (proseForCompletion.isEmpty() || !SENTENCE_END.matcher(proseForCompletion).find()) {
            return AcceptanceResult.reject("unfinished-sentence");
        }
        if (MALFORMED_PUNCTUATION.matcher(proseForCompletion).find()) {
            return AcceptanceResult.reject("malformed-punctuation");
        }
        boolean clippedShortWord = answerCharacterLimit > 0
                && answerCharacterLimit < Integer.MAX_VALUE
                && proseForCompletion.length() >= answerCharacterLimit - 2
                && SHORT_TERMINAL_WORD.matcher(proseForCompletion).find();
        if (INCOMPLETE_TERMINAL.matcher(proseForCompletion).find() || clippedShortWord) {
            return AcceptanceResult.reject("incomplete-ending");
        }
        if (repeatsItself(text)) return AcceptanceResult.reject("repeated-answer");
        int words = text.split("\\s+").length;
        if (words < 10 || words > 70) return AcceptanceResult.reject("word-count");
        boolean contextQuestion = question != null && CONTEXT_REQUEST.matcher(question).find()
                && LocalScriptureRetriever.hasExplicitReference(question);
        int minSentences = contextQuestion ? 2 : 1;
        int maxSentences = contextQuestion ? 2 : 3;
        int sentenceCount = sentenceCount(proseForCompletion);
        if (sentenceCount < minSentences || sentenceCount > maxSentences) {
            return AcceptanceResult.reject("sentence-count");
        }
        String prose = text.replaceAll("(?i)\\[Bible@KJV: [^\\]]+\\]", " ")
                .replaceAll("(?m)^\\s*#{1,6}\\s*", " ")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (prose.isEmpty() || prose.split("\\s+").length < 12) return AcceptanceResult.reject("insubstantial-answer");
        if (OTHER_TRANSLATION.matcher(text).find()) return AcceptanceResult.reject("other-translation");
        if (PerazimAiEngine.claimsOfficialStatus(text) || PerazimAiEngine.claimsAppActionOrHumanAuthority(text)) {
            return AcceptanceResult.reject("unverified-authority");
        }
        if (OFFICIAL_CLAIM.matcher(text).find() || PERSONAL_VERDICT.matcher(text).find()) {
            return AcceptanceResult.reject("authority-or-personal-verdict");
        }
        if (UNSUPPORTED_SOURCE_ATTRIBUTION.matcher(text).find()) {
            return AcceptanceResult.reject("unsupported-source-attribution");
        }
        // Wording checks (AnswerGuards): library claims, doctrine status from the registry, UNDECIDED topics, question echo,
        // and broken final punctuation. Checks form and registry status only; they do not judge whether a claim is true.
        String wordingReason = AnswerGuards.check(text, question, proseForCompletion);
        if (wordingReason != null) return AcceptanceResult.reject(wordingReason);
        // Keep the evidence boundary strict: a model may explain or paraphrase a passage, but it may cite only
        // references that were supplied to this turn, and any marked quotation must be exact KJV wording.
        java.util.Set<String> validRefs = new java.util.HashSet<>();
        java.util.List<String> citedVerses = new ArrayList<>();
        java.util.List<String> citedEvidenceGroups = new ArrayList<>();
        java.util.List<Integer> citedVerseStarts = new ArrayList<>();
        java.util.Set<String> evidenceRefs = suppliedEvidence == null ? null : evidenceReferenceIds(suppliedEvidence, table);
        Matcher refs = REFERENCE.matcher(text);
        while (refs.find()) {
            int book = table.bookNumber(refs.group(1).trim());
            if (book <= 0) return AcceptanceResult.reject("unknown-book");
            int chapter = Integer.parseInt(refs.group(2));
            int first = Integer.parseInt(refs.group(3));
            if (!table.isValid(book, chapter, first)) return AcceptanceResult.reject("invalid-reference");
            int last = first;
            if (refs.group(4) != null) {
                last = Integer.parseInt(refs.group(4));
                if (!table.isValid(book, chapter, last) || last < first) return AcceptanceResult.reject("invalid-range");
            }
            validRefs.add(book + ":" + chapter + ":" + first);
            StringBuilder citedGroup = new StringBuilder();
            for (int verse = first; verse <= last; verse++) {
                String id = book + ":" + chapter + ":" + verse;
                String verseText = kv.verse(book, chapter, verse);
                if (verseText == null) return AcceptanceResult.reject("missing-kjv-text");
                if (evidenceRefs != null && !evidenceRefs.contains(id)) {
                    return AcceptanceResult.reject("reference-not-in-shown-evidence");
                }
                citedVerses.add(verseText);
                citedVerseStarts.add(refs.start());
                if (citedGroup.length() > 0) citedGroup.append(' ');
                citedGroup.append(verseText);
            }
            citedEvidenceGroups.add(citedGroup.toString());
        }
        ScriptureReferenceNormalizer.Result named = question == null ? null : ScriptureReferenceNormalizer.normalize(question);
        String[] namedChapter = question == null ? null : ScriptureReferenceNormalizer.bookAndChapter(question);
        boolean namedVerse = named != null && named.normalized != null;
        if (namedChapter != null) {
            int chapterBook = table.bookNumber(namedChapter[0]);
            int chapterNumber = Integer.parseInt(namedChapter[1]);
            if (chapterBook <= 0 || !table.isValid(chapterBook, chapterNumber, 1)) namedChapter = null;
        }
        boolean namedPassage = namedVerse || namedChapter != null;
        if (validRefs.size() < Math.max(1, Math.min(2, minimumCitations))) {
            return AcceptanceResult.reject("too-few-distinct-kjv-citations");
        }
        if (namedVerse) {
            Matcher reference = NORMALIZED_REFERENCE.matcher(named.normalized);
            if (!reference.matches()) return AcceptanceResult.reject("unparsed-question-reference");
            int book = table.bookNumber(reference.group(1));
            String anchor = book + ":" + reference.group(2) + ":" + reference.group(3);
            if (!validRefs.contains(anchor)) return AcceptanceResult.reject("named-verse-not-cited");
            if (contextQuestion && !contextAnswerUsesNeighborEvidence(
                    proseForCompletion, anchor, validRefs, kv, table)) {
                return AcceptanceResult.reject("context-not-addressed");
            }
        } else if (namedChapter != null) {
            int book = table.bookNumber(namedChapter[0]);
            String prefix = book + ":" + namedChapter[1] + ":";
            if (!validRefs.stream().anyMatch(ref -> ref.startsWith(prefix))) {
                return AcceptanceResult.reject("named-chapter-not-cited");
            }
        } else if (question != null) {
            // A citation may be valid KJV text and still have nothing to do with the question. Check each cited
            // passage group against the topic even when it came from our retrieval set; a grammar only proves the
            // model selected an allowed reference, not that retrieval found relevant evidence.
            java.util.List<String> groups = suppliedEvidence == null ? citedVerses : citedEvidenceGroups;
            if (groups.isEmpty()) return AcceptanceResult.reject("no-cited-evidence");
            for (String group : groups) {
                if (!citesTopicWord(question, Collections.singletonList(group))) {
                    return AcceptanceResult.reject("citation-not-topic-relevant");
                }
            }
        }
        // Citation binding (2026-12-01): a quotation is checked only against the verses cited in its own sentence,
        // never against every verse cited elsewhere in the answer. See QuoteBinding.
        Matcher quoted = QUOTED.matcher(text);
        while (quoted.find()) {
            String passage = quoted.group(1).trim();
            java.util.List<String> attached = QuoteBinding.attachedVerseTexts(text, QUOTED, quoted.start(), quoted.end(),
                    citedVerseStarts, citedVerses);
            if (attached.isEmpty()) return AcceptanceResult.reject("quotation-without-attached-reference");
            if (!containsSuppliedQuote(attached, passage)) {
                return AcceptanceResult.reject("quotation-not-exact-kjv");
            }
        }
        if (!divineSpeechClaimsMatchEvidence(text, citedVerses, citedVerseStarts)) {
            return AcceptanceResult.reject("unsupported-speaker-attribution");
        }
        return AcceptanceResult.accept(LABEL + text);
    }

    private static int sentenceCount(String text) {
        String withoutCitations = text.replaceAll("(?i)\\[Bible@KJV: [^\\]]+\\]", " ").trim();
        withoutCitations = QUOTED.matcher(withoutCitations).replaceAll(" ");
        Matcher boundaries = SENTENCE_BOUNDARY.matcher(withoutCitations);
        int count = 0;
        while (boundaries.find()) count++;
        return count;
    }

    /**
     * A context answer needs at least one specific detail from a nearby cited verse in its second sentence.
     * This deliberately checks only for an evidence link, not for a prescribed wording or complete word overlap.
     */
    private static boolean contextAnswerUsesNeighborEvidence(String prose, String anchorRef,
                                                              java.util.Set<String> citedRefs,
                                                              KjvVerseText kv, ScriptureRangeTable table) {
        if (prose == null || anchorRef == null || citedRefs == null) return false;
        String[] anchorParts = anchorRef.split(":");
        if (anchorParts.length != 3) return false;
        int anchorBook;
        int anchorChapter;
        int anchorVerse;
        try {
            anchorBook = Integer.parseInt(anchorParts[0]);
            anchorChapter = Integer.parseInt(anchorParts[1]);
            anchorVerse = Integer.parseInt(anchorParts[2]);
        } catch (NumberFormatException malformed) {
            return false;
        }
        String anchorText = kv.verse(anchorBook, anchorChapter, anchorVerse);
        if (anchorText == null) return false;
        int anchorOrdinal = verseOrdinal(table, anchorBook, anchorChapter, anchorVerse);
        if (anchorOrdinal < 0) return false;

        java.util.Set<String> anchorTerms = contentTerms(anchorText);
        java.util.Set<String> neighborTerms = new java.util.HashSet<>();
        for (String ref : citedRefs) {
            if (anchorRef.equals(ref)) continue;
            String[] parts = ref.split(":");
            if (parts.length != 3) continue;
            try {
                int book = Integer.parseInt(parts[0]);
                int chapter = Integer.parseInt(parts[1]);
                int verse = Integer.parseInt(parts[2]);
                if (book != anchorBook) continue;
                int ordinal = verseOrdinal(table, book, chapter, verse);
                if (ordinal < 0 || Math.abs(ordinal - anchorOrdinal) > 3) continue;
                String text = kv.verse(book, chapter, verse);
                if (text != null) neighborTerms.addAll(contentTerms(text));
            } catch (NumberFormatException ignored) {
                // Invalid refs are rejected by the caller's reference checks.
            }
        }
        neighborTerms.removeAll(anchorTerms);
        if (neighborTerms.isEmpty()) return false;

        String proseWithoutCitations = prose.replaceAll("(?i)\\[Bible@KJV: [^\\]]+\\]", " ").trim();
        proseWithoutCitations = QUOTED.matcher(proseWithoutCitations).replaceAll(" ");
        Matcher boundaries = SENTENCE_BOUNDARY.matcher(proseWithoutCitations);
        int start = 0;
        String secondSentence = null;
        int sentence = 0;
        while (boundaries.find()) {
            if (++sentence == 2) {
                secondSentence = proseWithoutCitations.substring(start, boundaries.end());
                break;
            }
            start = boundaries.end();
        }
        if (secondSentence == null) return false;
        for (String term : contentTerms(secondSentence)) {
            if (neighborTerms.contains(term)) return true;
        }
        return false;
    }

    private static int verseOrdinal(ScriptureRangeTable table, int book, int chapter, int verse) {
        if (!table.isValid(book, chapter, verse)) return -1;
        int ordinal = verse;
        for (int current = 1; current < chapter; current++) ordinal += table.verseCount(book, current);
        return ordinal;
    }

    private static java.util.Set<String> contentTerms(String text) {
        java.util.Set<String> terms = new java.util.HashSet<>();
        Matcher matcher = Pattern.compile("[\\p{L}]{3,}").matcher(text == null ? "" : text);
        while (matcher.find()) {
            String term = KjvVerseText.normalizeSearchWord(matcher.group());
            if (term.length() >= 3 && !GovernedEvidence.STOP_WORDS.contains(term)) terms.add(term);
        }
        return terms;
    }

    private static boolean divineSpeechClaimsMatchEvidence(String text, java.util.List<String> citedVerses,
                                                           java.util.List<Integer> citedVerseStarts) {
        Matcher claims = DIVINE_SPEECH_CLAIM.matcher(text);
        while (claims.find()) {
            String speaker = claims.group(1);
            String verb = claims.group(2);
            boolean supported = false;
            // A claim is checked only against the verses cited in its own sentence, not every verse cited in the answer.
            java.util.List<String> sentenceVerses = QuoteBinding.sentenceVerseTexts(
                    text, QUOTED, claims.start(), claims.end(), citedVerseStarts, citedVerses);
            for (String verse : sentenceVerses) {
                String normalized = normalizeForQuoteCheck(verse);
                String subjectThenVerb = normalizeForQuoteCheck(speaker + " " + verb);
                String verbThenSubject = normalizeForQuoteCheck(verb + " " + speaker);
                if (containsWordSequence(normalized, subjectThenVerb)
                        || containsWordSequence(normalized, verbThenSubject)) {
                    supported = true;
                    break;
                }
            }
            if (!supported) return false;
        }
        return true;
    }

    private static boolean containsWordSequence(String normalizedText, String normalizedPhrase) {
        if (normalizedText == null || normalizedPhrase == null || normalizedText.isEmpty() || normalizedPhrase.isEmpty()) {
            return false;
        }
        String[] phrase = normalizedPhrase.split("\\s+");
        String[] words = normalizedText.split("\\s+");
        for (int start = 0; start + phrase.length <= words.length; start++) {
            boolean same = true;
            for (int offset = 0; offset < phrase.length; offset++) {
                if (!phrase[offset].equals(words[start + offset])) {
                    same = false;
                    break;
                }
            }
            if (same) return true;
        }
        return false;
    }

    static final class AcceptanceResult {
        final String answer;
        final String reason;

        private AcceptanceResult(String answer, String reason) {
            this.answer = answer;
            this.reason = reason;
        }

        static AcceptanceResult accept(String answer) { return new AcceptanceResult(answer, "accepted"); }
        static AcceptanceResult reject(String reason) { return new AcceptanceResult(null, reason); }
    }

    private static java.util.Set<String> evidenceReferenceIds(java.util.List<String> evidence, ScriptureRangeTable table) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (String line : evidence) {
            Matcher m = EVIDENCE_REFERENCE.matcher(line == null ? "" : line);
            if (!m.find()) continue;
            int book = table.bookNumber(m.group(1));
            if (book > 0) ids.add(book + ":" + m.group(2) + ":" + m.group(3));
        }
        return ids;
    }

    private static boolean containsSuppliedQuote(java.util.List<String> evidenceTexts, String quote) {
        if (evidenceTexts == null) return false;
        String wanted = normalizeForQuoteCheck(quote);
        if (wanted.isEmpty()) return false;
        String[] wantedWords = wanted.split("\\s+");
        for (String evidence : evidenceTexts) {
            String normalizedEvidence = normalizeForQuoteCheck(evidence);
            if (normalizedEvidence.isEmpty()) continue;
            String[] evidenceWords = normalizedEvidence.split("\\s+");
            for (int start = 0; start + wantedWords.length <= evidenceWords.length; start++) {
                boolean exactSequence = true;
                for (int offset = 0; offset < wantedWords.length; offset++) {
                    if (!wantedWords[offset].equals(evidenceWords[start + offset])) {
                        exactSequence = false;
                        break;
                    }
                }
                if (exactSequence) return true;
            }
        }
        return false;
    }

    private static String normalizeForQuoteCheck(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** Non-authoritative topic matcher plus references only; no draft interpretation or verse text is retained. */
    static final class Draft {
        final Pattern match;
        final java.util.List<String> references;
        Draft(Pattern match, java.util.List<String> references) {
            this.match = match;
            this.references = references;
        }
    }

    private static java.util.List<Draft> drafts;

    /** The draft entries in assets/ai/library/doctrine/drafts.json, read once. Empty when the file cannot be read. */
    static synchronized java.util.List<Draft> loadDrafts(Context c) {
        if (drafts != null) return drafts;
        java.util.List<Draft> out = new ArrayList<>();
        try (InputStream in = c.getAssets().open("ai/library/doctrine/drafts.json")) {
            org.json.JSONArray entries = new org.json.JSONObject(new String(IoCompat.readAll(in), StandardCharsets.UTF_8))
                    .getJSONArray("entries");
            for (int i = 0; i < entries.length(); i++) {
                org.json.JSONObject e = entries.getJSONObject(i);
                if (!"DRAFT_PENDING_LEVI".equals(e.optString("status"))) continue;
                java.util.List<String> references = new ArrayList<>();
                org.json.JSONArray verses = e.getJSONArray("verses");
                for (int v = 0; v < verses.length(); v++) {
                    org.json.JSONObject verse = verses.getJSONObject(v);
                    references.add(verse.getString("ref"));
                }
                out.add(new Draft(Pattern.compile(e.getString("match"), Pattern.CASE_INSENSITIVE), references));
            }
        } catch (Exception e) {
            out = new ArrayList<>();
        }
        drafts = out;
        return drafts;
    }

    /** The accepted own-knowledge answer for this question, or null. Never throws. */
    static String tryAnswer(Context c, String question) {
        if (!allowed(question)) return null;
        try {
            ScriptureRangeTable table = loadTable(c);
            KjvVerseText kv = KjvVerseText.load(c);
            // This fallback used to call Qwen with an empty guide block, bypassing the Markdown rules on precisely the
            // questions that needed model reasoning. Keep the same operating files on every model path.
            String guideText = org.perazimchurch.app.ai.guide.GuideRuntime.contextFor(c, question).text;
            if (guideText.trim().isEmpty()) return null;
            java.util.List<String> passages = passagesFor(kv, question, loadDrafts(c));
            LocalPrompt.Built builtPrompt = buildPrompt(question, passages, guideText);
            String built = builtPrompt.prompt;
            java.util.List<String> shownPassages = shownEvidencePassages(builtPrompt.shownEvidence);
            if (builtPrompt.shownEvidence.length() < requiredCitationCount(question)) return null;
            int maxAnswerChars = LocalPrompt.requiresStructuredBiblicalAnswer(question) ? 480 : 300;
            String grammar = CitationGrammar.build(builtPrompt.shownEvidence, maxAnswerChars,
                    requiredCitationCount(question), requiresTwoSentenceAnswer(question));
            String raw;
            String cachedRaw = org.perazimchurch.app.ai.guide.GuideRuntime.cachedAnswer(c, built, question);
            if (cachedRaw != null) {
                raw = cachedRaw;
            } else if (OnDeviceAi.testRunner != null) {
                raw = OnDeviceAi.testRunner.generate(built, grammar, 160);
            } else {
                if (!OnDeviceAi.runtimeAvailable(c) || !OnDeviceAi.isInstalled(c) || !OnDeviceAi.isModelVerified(c)) return null;
                raw = OnDeviceAi.runModelProcess(c, built, grammar, 160);
            }
            AcceptanceResult result = acceptDetailed(raw, kv, table, question, shownPassages,
                    requiredCitationCount(question), maxAnswerChars);
            String accepted = result.answer;
            if (accepted == null && cachedRaw != null) {
                org.perazimchurch.app.ai.guide.GuideRuntime.invalidateCachedAnswer(c, built);
            }
            if (accepted != null && cachedRaw == null) {
                org.perazimchurch.app.ai.guide.GuideRuntime.cacheAnswer(c, built, question, raw);
            }
            return accepted;
        } catch (Exception e) {
            return null;
        }
    }

    /** Prefix on the Scripture-only reply: it quotes verses and says the fuller explanation is still being prepared (2026-11-25). */
    static final String SCRIPTURE_ONLY_LEAD = "I don't have a fully checked explanation of this yet, so I won't guess. "
            + "Here are verified King James Version passages that may help you check the topic in context:\n";
    static final String SCRIPTURE_ONLY_TAIL = "\nRead the passages in context, or talk them through with your pastor.";
    private static final String EXPLICIT_CONTEXT_LIMIT = "\nThese are the direct words in the requested passage and its nearby context. "
            + "Any wider explanation would be an inference, and I cannot verify one from these verses alone.";

    /**
     * A Scripture-only reply for a Christian doctrine question the model could not answer: the most relevant KJV passages, at
     * least two, verbatim, and no teaching claim. Null when fewer than two passages are found.
     */
    static String scriptureOnlyReply(Context c, String question) {
        try {
            KjvVerseText kv = KjvVerseText.load(c);
            java.util.List<Draft> draftList = loadDrafts(c);
            String fallbackQuestion = fallbackRelevanceQuestion(question);
            java.util.List<String> verses = new ArrayList<>();
            boolean explicitReference = LocalScriptureRetriever.hasExplicitReference(fallbackQuestion);
            boolean hasMatchedDraft = false;
            for (Draft draft : draftList) {
                if (draft.match.matcher(fallbackQuestion).find()) { hasMatchedDraft = true; break; }
            }
            for (String passage : passagesFor(kv, fallbackQuestion, draftList)) {
                if (passage.startsWith("Library draft")) continue;
                if (!hasMatchedDraft && !explicitReference
                        && !citesTopicWord(fallbackQuestion, Collections.singletonList(passage))) continue;
                if (!verses.contains(passage)) verses.add(passage);
                if (verses.size() == 3) break;
            }
            if (verses.size() < 2) return null;
            StringBuilder out = new StringBuilder(SCRIPTURE_ONLY_LEAD);
            for (String verse : verses) out.append(verse).append("\n");
            String limit = explicitReference ? EXPLICIT_CONTEXT_LIMIT : SCRIPTURE_ONLY_TAIL;
            return out.toString().trim() + limit;
        } catch (Exception e) {
            return null;
        }
    }

    /** Safe fallback composed only from the exact KJV evidence shown to the model. */
    static String scriptureOnlyReplyFromEvidence(org.json.JSONArray evidence,
                                                 boolean contextualFollowUp,
                                                 boolean explicitReference) {
        if (evidence == null) return null;
        java.util.List<String> verses = new ArrayList<>();
        for (int i = 0; i < evidence.length() && verses.size() < 3; i++) {
            org.json.JSONObject item = evidence.optJSONObject(i);
            if (item == null || !"Bible".equals(item.optString("sourceId"))
                    || !"KJV".equalsIgnoreCase(item.optString("version"))
                    || !item.optBoolean("citationEligible", true)) continue;
            String location = item.optString("location", "").trim();
            String text = item.optString("text", "").trim();
            if (location.isEmpty() || text.isEmpty()) continue;
            verses.add(location + ": " + text);
        }
        int minimum = contextualFollowUp || !explicitReference ? 2 : 1;
        if (verses.size() < minimum) return null;
        String lead = contextualFollowUp
                ? "I couldn't verify a direct connection from the available KJV evidence, so I won't guess. "
                        + "Here are the exact passages I checked:\n"
                : SCRIPTURE_ONLY_LEAD;
        StringBuilder out = new StringBuilder(lead);
        for (String verse : verses) out.append(verse).append('\n');
        String tail = contextualFollowUp
                ? "\nThese excerpts alone do not establish that one passage refers to the other. Read both in context or discuss them with a church leader."
                : explicitReference ? EXPLICIT_CONTEXT_LIMIT : SCRIPTURE_ONLY_TAIL;
        return out.toString().trim() + tail;
    }

    static ScriptureRangeTable loadTable(Context c) throws Exception {
        try (InputStream in = c.getAssets().open("ai/library/scripture/kjv-verse-counts.json")) {
            return ScriptureRangeTable.fromJson(new String(IoCompat.readAll(in), StandardCharsets.UTF_8));
        }
    }
}
