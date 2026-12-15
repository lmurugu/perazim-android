# Perazim change records

Every product change needs a short Markdown record in this directory, in the same pull request. The **Perazim change record** check verifies the affected edition is recorded; both editions are required for shared Android code or build configuration. A record is not a release approval or proof of completed testing.

Use a lowercase descriptive filename such as `daily-listen-seeking.md`:

```markdown
# Daily Listen seeking
Editions: Main, Guest
Change: Use five-second skip buttons and clamp seeking within the audio episode.
Verification: Android UI playback checks pending; run both tap directions and both themes on the exact candidate.
```

Update that record when the exact Android build, screenshots, smoke tests, or deployment state changes. Keep the broader [change log](../APP_CHANGELOG.md) current at verified milestones; the [operating model](../PERAZIM_OPERATING_MODEL.md) defines the handoff. Do not commit test PINs, member data, private signing material, restricted content, or connection credentials.
