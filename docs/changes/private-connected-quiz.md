# Private connected Bible Quiz pilot
Editions: Main and a future connected Guest after ordinary member sign-in. Standalone offline Guest and solo games are unchanged.
Change: Use the approved Roblox-inspired Games structure (resume first, featured cards, optional search/category). Add an invitation-based two-player Bible Quiz pilot after transport and authorization pass; no public matchmaking, open chat, or shared leaderboard changes.
Verification: Architecture/source audit only unless a separate tested domain patch is attached. Full pilot requires two synthetic devices and gate evidence listed below. This is not a live release.

## First useful version
A signed-in, eligible member chooses Bible Quiz, taps Play together, invites one eligible contact, and sees an explicit waiting/declined/expired state. The other member accepts from an in-app invitation. Both receive the same server-selected questions, numbered from a stable quiz version, on either same or different Wi-Fi. The server validates one answer per person per question, handles reconnect and duplicates without adding points again, and reveals the match outcome only as specified. Display plain-language reconnect/wait states. Solo quiz, saved games, and the rest of the hub remain offline. Do not put a non-working multiplayer button in the current APK.

## Start with what Perazim has
Verified the current Fedora backend declares Express and PostgreSQL and already has authenticated games routes and token checks. The inspected backend does not declare Socket.IO; do not present real-time rooms or recovery as installed. Start with private HTTPS invitations and versioned room snapshots polled only while open. PostgreSQL holds participants, membership status, choice submissions, server deadlines, and match results. Mutations are transactional and idempotent per participant/question/request identity; re-read authoritative state after reconnect. Use an isolated pilot service/database and synthetic questions initially. Real-time notifications can follow after the snapshot path is proven; push is only a signal to fetch state, not a source of truth or an authorization grant.

## Membership and privacy
- Initially test two explicitly opted-in adult pilot participants. The public leaderboard's existing adult-only policy remains untouched. No public rooms, global player search, exposed membership list, open chat, match publicity or raw notifications. A private invitation must name an authorized/eligible recipient; possession of an ID or link never grants access.
- Verify authentication/eligibility at invitation create/read/accept, every room read/write, result read, reconnect and notification deep link. Deny unrelated accounts without revealing that the match exists. Rate-limit and expire invites. Never return answer keys before the reveal phase or accept scores from the phone.
- Signed-out connected Guest must sign in to play online but can play solo. Do not add Internet to the existing standalone Guest. AI remains excluded from the future connected Guest. Community's optional fingerprint/PIN lock is scoped to Community and is not a substitute for server authorization.
- Read actual source before wiring transport; preserve site API protections, keep personal information out of logs, use generic invite reminders only if allowed, and specify short retention and admin disable controls before real members.

## Required test gates
1. A creates, B accepts, both see identical questions and correct scores. A double-tap or retry after connection loss must not score twice. Reopening restores match and deadline. Result does not expose another person's answer or score before its allowed stage.
2. Outsider C, signed-out, expired/revoked session, duplicate/late/malformed answers, cross-account replay, invite expiry/decline, and account switching are denied or safely handled. Reopen on different networks using synthetic devices only.
3. Dark/light screenshots of the accepted and disconnected states and end-to-end receipts from both devices, with solo play still functioning without network. No touch to the reserved tablet until owner hands it back.
4. Review and opt-in pilot rollout before enabling a backend route or publishing an update. No public release or build number change in this draft.

References: [Roblox player joining](https://en.help.roblox.com/hc/en-us/articles/203314220-How-to-follow-or-join-another-player-in-experiences), [Roblox invitation-only servers](https://en.help.roblox.com/hc/en-us/articles/205345050-Private-VIP-Servers-FAQ), [Socket.IO delivery guarantees if adopted later](https://socket.io/docs/v4/delivery-guarantees/).

## Expanded pilot: the same quiz with app bots or connected players
- Offline: no sign-in or network, one local player versus labeled app bots. Online: invite-only rooms support up to ten total seats, including up to ten humans; optionally fill empty seats with bots. Each human explicitly joins. A bot is a game opponent, not the AI Assistant, and never impersonates a member.
- The same versioned question set and scoring rules drive both modes in the prototype. Ten automated tests passed, including refusal of seat eleven, invitation consent, labels, replay/idempotency, no early answer disclosure and all eight browser score combinations matching the fixture's offline engine.
- Ran the local browser fixture through all three questions with the visible final score You 3 / App bot 2, then used Play again and observed the first question reset. This is a one-player/one-bot browser test, not evidence of Android or connected network matches. No public site was created.
- Transactional persistence, durable timers, authenticated API, Android lobby/reconnect UX and two-device tests remain. Do not expose the demo answers to online clients; the offline fixture is not an online runtime package.

### Disposable PostgreSQL verification
Verified two independent database clients submit a concurrent duplicate and persist exactly one receipt. After stopping and restarting a temporary PostgreSQL cluster and creating a fresh adapter, the same open round reconstructed, outsider and synthetic membership revocation were denied and scoring advanced once. Cluster had no TCP listener, used a private temporary Unix socket and synthetic account/DB, and was removed. This supersedes the earlier draft-only database verification status. Real membership transactions, live service routes, cross-device Android and public deployment are still open.
