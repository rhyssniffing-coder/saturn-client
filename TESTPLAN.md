# Saturn Client beta — test plan

> **Saturn Client beta.** Original client foundation by **Paradox**. No guaranteed anticheat bypass is
> claimed; combat and movement changes are described as reducing mechanical mismatches locally.
> The maintainer does not run runtime/game tests unless explicitly asked. The user tests and reports bugs.

Applies to version line `1.1.7-beta` (Minecraft 26.3, Java 25).

## Offline checks (maintainer, no game launch)

1. `./gradlew clean build "-Pversion=1.1.7-beta" --no-daemon` — clean compile and jar assembly.
2. `./gradlew jarChecksums "-Pversion=1.1.7-beta" --no-daemon` — record SHA-256 for both jars.
3. Inspect `fabric.mod.json` inside the binary jar: version is `1.1.7-beta`; description is
   `Saturn Client beta - original foundation by Paradox`.
4. Confirm `SECURITY.md` states no login/HWID/telemetry/admin requirement, and `CREDITS.md` keeps
   GPL-3.0 plus the FC27/Genuise MIT notice.
5. Confirm `BETA_STATUS.md`, `docs/MODULES.md`, and the issue template use beta wording and credit Paradox.
6. Search tracked sources for embedded webhook URLs: only the GitHub Actions secret reference is allowed.
7. Confirm `docs/BETA-SUGGESTIONS-LOCAL.md` is local-only (listed in `.git/info/exclude`).

## Manual in-game checklist (user)

Run only the beta jar that matches the published SHA-256, on a throwaway world/server, and keep a fresh log.

- **Startup/menu:** ClickGUI opens with Right Shift; beta badge and Paradox credit visible; theme, reduce motion,
  GUI scale, search filters, `new` filter, and "what it writes" detail pane work; safe defaults restores the
  Genuise-style layout.
- **Stream Proof:** F3 vanilla debug overlay stays visible; ClickGUI stays visible; HUD/ESP/hide-notification
  gates are local only. Viewer-only hiding is capture-side and is not claimed by the client.
- **Config:** profiles stay separated by game version; unknown keys are reported by dry-run validation;
  upgrading an older config leaves a timestamped backup; safe defaults can be restored from the GUI.
- **Combat (one module at a time, default off):** Stun Cob FOV accepts `0-360`; bed macro anti-suicide guard;
  Stun Slam; BlockHit; clicker/burst timing; combat lab shows action, tick phase, target, slot and restore state.
- **Movement/world:** scaffold techniques; fly/long-jump default off and local-only; waypoints import/export;
  minimap north indicator/chunk memory/fog of war; crosshair editor; ESP presets and friend/enemy colours.
- **Ambience:** enable it in a real world and confirm no "Can't use a closed render pass" crash; keep a fresh
  log if any rendering artifact appears. The post-chain now runs at the fog injection point without closing
  or replacing the frame graph's render pass.
- **Audio:** rain noise is removed from the menu only; visual rain, in-game rain, thunder, engine, door and
  footstep audio are unchanged.
- **Loader:** `SaturnLoader.exe` About tab shows/copies SHA-256, `Verify files` passes with the local manifest,
  `Dry run` validates without injecting, `Cancel` leaves no stuck state, and legacy `GenuiseLoader` target still works.

## Honest limits

- No guaranteed anticheat bypass; server behaviour is not validated by the maintainer.
- Presence relay/outfit sharing is opt-in, local-only by default; no login, token, HWID or telemetry.
- Custom skybox folder creation is present; rendering hooks are best-effort and need user verification.
- No runtime testing by the assistant unless explicitly requested.

Found a problem? Open a beta bug report with the jar SHA-256, Java version, Minecraft version, a fresh log from
this build, and reproduction steps.
