# Security policy — Saturn Client beta

> **Beta software.** No guaranteed anticheat bypass is claimed;
> gameplay modules describe local changes that reduce mechanical mismatches.

Saturn Client is a local-only Fabric utility client for Minecraft 26.4.1. Binaries and source jars are beta builds.
This project is not a paid product, an account service, or a verified bypass tool.

## What the beta does not do

- **No login or account gate.** The client never asks for Microsoft/Mojang credentials, session tokens, or codes.
  Unlock codes for bots are optional and are checked on the player's own computer.
- **No HWID.** No hardware ID, machine fingerprint, or device identifier is collected or sent.
- **No telemetry.** There is no analytics, crash phone-home, presence relay, or remote configuration endpoint. The
  leaderboard below is the only thing that sends anything about a player by itself.
- **The leaderboard is automatic.** Every player who has caught a star or played a Gamble round is on it, and the mod has
  no switch for it. A notice on the title screen says so before the first score is sent. The client sends the account id,
  name, points, best streak, stars caught and number of Gamble rounds when the points change, signed with the player's
  Minecraft chat key. Everyone can see the name, points and best streak. Opening the leaderboard also sends the account id,
  to find the player's own place. Whoever runs the server can remove a player. The server code is in `cloudflare/leaderboard`.
- **Online configs are sent only when a player creates or shares one.** Public ones carry the player's name, a title, a
  description, tags and the whole setup: module settings, keybinds, HUD places and the theme. Of a theme the player made, the
  name and look go along, and its background picture only when the player shares that theme online too. Discord, Stream Proof,
  Friends, reconnect and macro settings stay out of public configs. Private ones are given only to the same account; whoever
  runs the server can read them. Text settings, friends, waypoints and server addresses are never sent.
  Opening the Configs page asks for the player's own online configs, signed with their Minecraft chat
  key. Loading a public config sends the account id, signed the same way, so that each account counts as one load. A
  downloaded config can only set values that Saturn offers, never starts a bot, and leaves the key that opens the menu alone.
- **Themes are sent only when a player shares one.** A shared theme is always public and carries the player's name, a title,
  colors, choices and, if it has one, the background picture, all signed with the player's Minecraft chat key. Loading or
  reporting a theme sends the account id, so that each account counts once. Looking at online themes sends no player data.
- **No system-wide admin rights.** Installation is a jar in the Minecraft `mods` folder; no service, driver, or
  elevated system permission is required or requested.
- **No auto-downloads.** The client does not fetch jars, executables, or updates from third parties. Download only
  from the project's own releases and verify the checksum.
- **No guaranteed bypass.** Modules can change local timing, input, and rendering, but no server behaviour is
  guaranteed and no anticheat outcome is verified by this project.

## Local data

All generated files stay under the game directory, primarily `<gameDir>/Saturn Client/`:

- `configs/<game version>/` — per-version config namespace.
- `configs/backups/<game version>/` — copies made before a legacy config or older schema is upgraded.
- `autosave-<game version>.json` — autosave for that Minecraft version.
- `fight-stats.json` and `bot-memory.json` — fight results for the Stats page and what the bots learned. They hold no player
  names and are never sent.
- `kit-layouts.json`, `bot-looks.json` and `themes/` — saved kit layouts, bot looks and own themes.
- `friends.json`, `cinematic/`, and theme font provenance files — local settings and assets.

Older configs in the original `Saturn Client/configs` directory remain readable for continuity. Config loading is
parse-only unless you explicitly load it; the dry-run validator (`ConfigManager.validate(...)`) reports unknown keys
without changing module state.

## Verify a beta build

```sh
./gradlew jarChecksums
```

The task prints SHA-256 sums and writes `build/checksums/SHA256SUMS.txt` plus `<jar>.sha256` files. Compare those with
the release notes before running any jar. Never send screenshots containing tokens, cookies, or personal paths.

## Reporting a problem

Use the beta bug report template. Include the Saturn beta version, Minecraft version, Java version, jar SHA-256,
fresh log from that exact build, and reproduction steps. Redact usernames, paths, and any credentials. Reports about
"verified bypasses" are out of scope; report local, reproducible behaviour instead.
