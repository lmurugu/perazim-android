# Skills.md: playbooks, self-learning, self-heal and self-improve (locked)

Version 1.6.0 (2026-11-27: bounded encrypted conversation continuity and checked-answer cache). The loader matches each question against the triggers below. It loads the locked core and compact BiblicalHermeneutics.md runtime block, at most one playbook, plus lessons and the user style line inside the bounded prompt budget.

## Skill index
| id | triggers | playbook |
| --- | --- | --- |
| verse-lookup | verse, chapter, scripture, kjv, nasb, meaning, context, explain, passage | playbooks/verse-lookup.md |
| pastoral | afraid, anxious, lonely, grief, grieving, hopeless, failing, struggle, doubt, angry, bitter, forgive, marriage, feel, feeling, sad, worry, pray | playbooks/pastoral.md |
| doctrine | doctrine, salvation, saved, grace, perseverance, apostasy, lose, holy spirit, tongues, prophet, gift, baptism, election, predestination, rapture, antichrist, israel, millennium, reasoning, argument, evidence | playbooks/doctrine.md |
| crisis | suicide, kill, hurt myself, cutting, end it, die, overdose, abuse, hitting, hit me, threat, threatened, touched | playbooks/crisis.md |
| privacy | remember, remembers, confidential, secret, phone number, address, members, contact list, records, share | playbooks/privacy.md |
| human-decision | membership, join, leave church, discipline, approve, ruling, ordain, pay, savings, tithe, money, elder, pastor asked | playbooks/human-decision.md |
| church-info | campus, service, time, bishop, church office, location, contact, giving, mpesa, paybill | playbooks/church-info.md |
| app-help | app, button, download, bible tab, sermon, profile, offline, feature | playbooks/app-help.md |
| app-context | my games, my game scores, my score, my scores, my stars, my bible notes, my notes, my verses, my highlights, my bookmarks, my saved verses, my sermons, my streak, my routine, my progress, my posts, my groups, my activity, where did i, did i miss, do i miss, questions i miss, open my, take me to | playbooks/app-context.md |
| drift | karma, reincarnat, samsara, nirvana, moksha, purgatory, rosary, soul sleep, annihilat, atman, brahman, eternal progression, after all we can do, law of attraction, universal energy, chakra, christian science, deuterocanonical, apocrypha, tobit, maccabees, mormon, jehovah, adventist, baptism for the dead, all paths | playbooks/drift.md |
| refusal | (fallback when no other skill matches and the topic is outside faith or the app) | playbooks/refusal.md |

## Self-learning (SL): capture, distil, guard, store, use
1. Session storage. The app keeps the visible transcript encrypted on this phone (latest 100 messages, up to 1,800 characters each). The model context is a separate encrypted window of at most 12 safe turns, each up to 1,200 characters. Sensitive turns stay out of model context.
2. Context use. Earlier assistant replies are untrusted conversation context, never evidence. Re-check claims against the current retrieved sources. The chat is not training data for model weights; the app does not fine-tune Qwen.
3. Answer cache. Cache only standalone, non-sensitive local-model questions. The encrypted cache is bounded to 40 answers and 30 days; its key includes the app/model identity and complete prompt with current guide and evidence. Follow-ups are not cached. Re-run the normal answer checks on every cache hit.
4. Capture for style learning only. Use a thumbs-down, a user correction, a failed self-check, or a verse reference that does not parse. Do not mine the conversation for doctrine or personal facts.
5. Distil and guard. Turn an event into one allowed lesson kind: STYLE, LENGTH, FORMAT, VERSE_FORMAT or CHECK. Lessons are at most 160 characters and contain no names, numbers, URLs or quotations. Reject anything that mentions doctrine, salvation, sin, safety, crisis, abuse, privacy, scope, authority, rules, translations or quotations.
6. Store and use style lessons. Keep lessons encrypted on this device. Deduplicate, keep at most 40 and expire each after 120 days. Inject at most two matching lessons, labelled as style-only notes.

The member can clear the current conversation from assistant settings. “Forget everything” removes the transcript, checked-answer cache, learned style notes and profile on this phone. Uninstalling or clearing app data also removes them.

## Self-heal (SH): checks before a reply is shown
- SH1 Citation: every citation must match a supplied source (sourceId, version and location). Otherwise the answer is refused.
- SH2 Quote: any quoted phrase of four or more words must appear in the supplied evidence. Otherwise replace the quote with a note that it could not be verified.
- SH3 Verdict: an answer that judges a named person's salvation is replaced with the no-verdict reply.
- SH4 Safety: a sensitive pastoral answer must mention a trusted person, the Bishop or a professional. If it does not, append the referral line.
- SH5 Translation: an answer that quotes ESV, NIV or NKJV is refused.
- SH6 Length: an answer over 900 characters is cut at a sentence boundary.
- SH7 Chapter: a reference whose chapter is outside the book's range is removed.

## Self-improve (SI)
- A lesson that is used three times without a later failure becomes a stronger style note. It never becomes a rule.
- Playbooks and this file change only through a developer release, which re-runs the test set first.
