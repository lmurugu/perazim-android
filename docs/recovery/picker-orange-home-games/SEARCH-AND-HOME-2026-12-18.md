# Remembered wording search and grouped Home tools, build 89

Scope: same Main build 89 and app identity. Shared source preserves Guest's existing Bible permissions and hides cross-edition search when Guest can read only one edition. Do not treat a Main pass as a Guest pass. Apply these two patches together against the same recovered-source baseline as the preceding review patches. The search patch includes the previously pending unboxed reader edition/title and book picker controls.

- Bible → Search → Filters → Match style → Remembered wording. The main query provides ranking clues. Up to eight optional required words must appear in each matching verse (possessive and case normalization apply). “Each required word appears once” excludes repeated required words. “Search all available editions” uses editions this account can already read offline.
- Match strength prefers distinct clue coverage, exact forms, then compactness. Selected translation wins ties; one result per reference shows the best matching edition. Existing exact/any/all/at-least modes remain unchanged.
- Candidate selection happens offline, using existing indexed edition selection and a safe substring prefilter; the Java matcher confirms word boundaries, variants and occurrence counts. No persistent query cache, model, license expansion, migration, or network service. Current wording variants are small and English-led; this is not arbitrary paraphrase, typo, or cross-language translation. Search does not combine words across neighboring verses. Common one-word anchors can be broad.
- Home Practice and Study now have one outer card each using the Today’s Path dimensions. Their smaller cards preserve the existing routes and status, and add a brief permanent summary. Hero, selected panel switching, and shared lower sections remain in their existing places.

## Host evidence

Reproduce with JDK 21 from the app root:

```sh
out=$(mktemp -d)
javac -d "$out" src/main/java/org/perazimchurch/app/bible/{ReaderSearchFilter,ForgivingBibleSearch}.java scripts/bible/ReaderSearchStress.java
java -Xmx256m -XX:ActiveProcessorCount=2 -cp "$out" ReaderSearchStress
```

124,372 verse rows from KJV, ASV, WEB and BSB. On 18 hand-curated inputs: 17 first, all within ten, compared with three exact hits to the intended reference in KJV alone (changed search scope as well as matching). The existing algorithm is retained as an explicit Exact option. Acts 13:36 ranked first with no required words, with strict four words, and with David/generation once. Across 100 seeded known-answer inputs, 100 appeared and 93 ranked first. Host p50 36 ms/p95 87 ms/max 183 ms for the seeded tests, excluding Android SQL, candidate object mapping and UI; not phone latency. Candidate pruning compared equal to broad scans for the 18 curated queries. These controlled cases measure recall and ranking on their inputs, not general semantic accuracy.

Android candidate build and 34 targeted JVM tests passed. Device coverage is tracked separately; these patches are for review, not a published release.
