# Guest startup: bounded page cache experiment

The exact installed Guest 89 took 101.712 seconds to complete its existing protected database check on the tablet. The startup code performs a full SQLCipher integrity check plus a schema-version check in a read-only connection. Do not treat early access to Home, quick checks, a result cached between launches, or plaintext fallback as equivalents.

Fedora test: SQLCipher 4.16.0, a new encrypted copy of the bundled public Bible from the exact Guest APK, no end-user database. Three trials per cache size, order alternated, full integrity and schema validation on every trial. The default reported -2000 KiB. Run readings and a separately verified wrong-key rejection are kept alongside the experiment. This is not a tablet speed result.

Patch 20 is an isolated trial only, not applied to the actively built candidate. It sets at most the 16 MiB suggested connection-local cache on existing startup checks, except low-RAM devices. The fresh import, integrity check, schema check, read-only flag, no-fallback behavior, and key handling remain unchanged. The extra cache is released when the verification handle closes. This is a RAM/CPU tradeoff, not a change to stored data.

Before promoting it, run equal cold-start samples with and without the hint in a disposable Android instance; observe elapsed verification, peak RAM, wrong-key refusal, no bypass on integrity failure, and final protected database readiness. Then get physical timings and memory proof before considering it a fix. Do not reinstall existing device packages just to gather fixture data.

One complete host timing series gave default 3.528 s median, 8 MiB 3.621 s, 16 MiB 3.019 s and 32 MiB 2.968 s. The 16 MiB hint was selected as a tentative compromise (~14% faster on this host fixture for an additional 14 MiB suggested budget; Android impact unproven). Wrong-key rejection was independently confirmed on a separate encrypted public-seed fixture. Experiment source compiled against Android SDK 36 and the existing SQLCipher API; no APK or live settings changed.
