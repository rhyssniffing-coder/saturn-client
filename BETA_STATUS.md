# Beta status — Saturn Client

> **Saturn Client beta.** Original client foundation by **Paradox**. No guaranteed anticheat bypass is claimed;
> gameplay modules are described as reducing mechanical mismatches locally.

Snapshot: 2026-11-30 · Version line `1.1.7-beta` · Minecraft 26.3 · Java 25.

"Checked" means present and reviewed in this checkout or verified with an offline command. "Unchecked" means it
needs a real in-game beta test by the user. The assistant does not run runtime tests unless explicitly asked.

## Checked in this beta

- [x] Free, open source, GPL-3.0 combined work with the FC27/Genuise MIT notice preserved in `CREDITS.md`.
- [x] Beta banner and Paradox credit in `README.md`, `BETA_STATUS.md`, `CREDITS.md`, and `docs/MODULES.md`.
- [x] No login, no HWID, no telemetry, no admin requirement, no auto-download path (`SECURITY.md`).
- [x] Module catalogue documents local behaviour using "reducing mechanical mismatches" wording.
- [x] ClickGUI default bind is Right Shift; rebindable, with no copied client assets.
- [x] Local-only Stream Proof gates for HUD, ESP, and notifications; F3 overlay preserved; GUI stays visible.
- [x] Per-game-version config namespace with legacy read compatibility and autosave under the same namespace.
- [x] Config backups before legacy or older-schema files are upgraded.
- [x] Dry-run config validator that reports unknown keys instead of silently ignoring them.
- [x] `./gradlew jarChecksums` prints and writes SHA-256 sums for the binary and source jars.
- [x] Beta bug report template asks for SHA-256, Java version, Minecraft version, fresh log, and reproduction steps.
- [x] Release-notes template with beta label, Paradox credit, changes, limitations, and checksums.
- [x] `TESTPLAN.md` separates offline checks from the user's manual in-game checklist.
- [x] Ambience no longer closes or replaces the frame graph's render pass; the post-chain is applied at the existing fog injection point.

## Unchecked / needs user in-game testing

- [ ] Actual server or anticheat behaviour of any combat/movement module. No bypass is guaranteed.
- [ ] Tick-phase timing chains (attack swap, placement restore, jump reset) in live play.
- [ ] Viewer-only stream hiding: a local mod cannot hide from a capture viewer; use capture-side exclusion.
- [ ] Menu audio/visual toggles, theme callbacks, and GUI scale on real hardware.
- [ ] Cross-version config migration with an existing populated game directory.
- [ ] Reproducible builds across machines; the checksum task records toolchain outputs but does not guarantee byte-for-byte parity.
- [ ] Performance, FPS, and long-session stability on the tester's machine.
- [ ] Ambience stability in a real world with a fresh log (the render-pass closure crash is fixed in code but needs user verification).

## Known limitations

- Beta software; expect rough edges and report them with a fresh log.
- No guaranteed anticheat bypass and no runtime validation by the maintainer unless explicitly tested.
- No viewer-only stream hiding from inside the client.

Found something? Open a beta bug report with the jar SHA-256, Java version, fresh log, and reproduction steps.
