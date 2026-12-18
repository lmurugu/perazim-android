# Custom Bible dialogs: replace the legacy raw window
On the integrated source there was one raw unthemed Bible reader custom Dialog entry, reused by eight visible destinations: translation, verse, highlight picker, interlinear, Strong’s entry, books, chapters, and comparison. Patch moves them into the existing Perazim Bible bottom sheet, non-inverted fonts and matte surfaces, with standard plain close/back and no duplicate dismiss affordance. Book/translation chosen state remains orange with readable ink. Listening/search sheets also receive the shared close glyph and replaced actionable footer blocks (e.g. Save Note and filter choices). Require both in-app themes and verify navigation, no actual note writes or changes to translations on the owner account unless authorized. Other custom native classes and WebView overlays remain on the source audit index.

Scoped Android Java compile passed. Device proof and assembly follow; no app-wide claim.
- Follow-up from actual Light screenshot 16 on df63f578: plan length Days and 7 inherited white-on-white native text. Explicit theme-aware adapter rows, background and tint in patch 02; preserve values and units, validate both menu states readably before claiming.

Assembled exact source and passed 12 search/speech checks before any device proof.
