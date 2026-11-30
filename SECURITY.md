# Security policy — Saturn Client beta

> **Beta software.** Original client foundation by **Paradox**. No guaranteed anticheat bypass is claimed;
> gameplay modules describe local changes that reduce mechanical mismatches.

Saturn Client is a local-only Fabric utility client for Minecraft 26.3. Binaries and source jars are beta builds.
This project is not a paid product, an account service, or a verified bypass tool.

## What the beta does not do

- **No login or account gate.** The client never asks for Microsoft/Mojang credentials, session tokens, or codes.
- **No HWID.** No hardware ID, machine fingerprint, or device identifier is collected or sent.
- **No telemetry.** There is no analytics, crash phone-home, presence relay, or remote configuration endpoint.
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
