# Release notes template — Saturn Client beta

> **Saturn Client beta.** Original client foundation by **Paradox**. No guaranteed anticheat bypass is claimed;
> module changes reduce mechanical mismatches locally and need user in-game testing.

## `<version>-beta` — `<date>`

- **Minecraft:** 26.3 · **Fabric Loader:** 0.19.5 · **Java:** 25+
- **Status:** beta; see [`BETA_STATUS.md`](../BETA_STATUS.md) for checked and unchecked items.

### Changed

- `<short bullet per changed area; name the files or modules>`
- `<beta config, GUI, combat, render, or build change — keep it short>`

### Module notes

- `<module>`: `<what changed locally; say "reducing mechanical mismatches" instead of "bypass">`

### Known limitations

- No guaranteed anticheat bypass; no runtime validation unless explicitly tested by the beta tester.
- Stream Proof hides locally only; viewer-only hiding needs capture-side exclusion.
- Config backups and versioned namespaces are written under `<gameDir>/Saturn Client/`.

### Checksums

Generate with `./gradlew jarChecksums`; it prints the sums and writes `build/checksums/SHA256SUMS.txt` plus one
`<jar>.sha256` file per jar. Paste the exact lines here for every published binary **and source jar**:

```text
<sha256>  saturn-client-<version>-beta.jar
<sha256>  saturn-client-<version>-beta-sources.jar
```

### Beta test checklist for the user

- [ ] Load the jar with Java 25 and confirm the version string in the beta bug report.
- [ ] Save and load a config in this game-version namespace; check the autosave after a disconnect.
- [ ] Report bugs with the SHA-256, Java version, fresh log, and reproduction steps.
